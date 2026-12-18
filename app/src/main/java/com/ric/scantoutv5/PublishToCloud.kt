package com.ric.scantoutv5

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File

/**
 * Partage système d'un groupe — le même lot que l'export local.
 *
 * Ce fichier ne contient que le câblage Android ; toutes les décisions (liste, MIME, action,
 * URI, poids, chemin de dossiers) sont dans [PublishShare] et vérifiées en JVM.
 *
 * Principe : l'app ne vise JAMAIS une app en particulier. Elle prépare des copies dans
 * `filesDir/publish/` et ouvre le sélecteur système « Envoyer vers… ». C'est la seule voie qui
 * remplit un dossier chez un fournisseur cloud sans secret (le SAF mesure ne permet pas d'y
 * écrire) — l'export local, lui, écrit directement dans le dossier choisi.
 *
 * Un lot ne mélange jamais deux groupes : chaque fichier porte son groupe et son chemin de
 * dossiers, ce qui permet d'afficher « ce qui part » puis « ce qui est parti ».
 *
 * Rien n'est supprimé, renommé ni déplacé : les captures et groupes restent strictement en place,
 * le partage n'ajoute que des copies.
 */
object PublishToCloud {

    /**
     * Lot préparé : les segments de dossiers visés, le nom du groupe et les fichiers RÉELLEMENT
     * présents, chacun portant son groupe.
     */
    data class Plan(
        val folder: List<String>?,
        val groupName: String?,
        val items: List<PublishItem>,
        /** Captures demandées dont aucun fichier n'a pu être copié (absentes, illisibles). */
        val missing: Int = 0,
    )

    /** Références pures de l'arbre des groupes — même modèle que `PublishShare.breadcrumb`. */
    internal fun refs(groups: List<CaptureGroup>): List<GroupRef> =
        groups.map { GroupRef(it.id, it.name, it.parentId) }

    /**
     * Prépare le lot d'UN groupe — les mêmes contenus que l'export local : chaque capture en
     * original (`scans/`) et en compressé (`scans_opt/`, suffixe `_c`), le `.txt` du texte OCR de
     * chaque capture, le HTML de synthèse du groupe et la fiche PDF du groupe.
     *
     * @return le lot ; `items` vide = rien à envoyer (aucune capture).
     */
    fun prepare(context: Context, groupId: String): Plan = runCatching {
        val dir = File(context.filesDir, PublishShare.DIR).apply { mkdirs() }
        // Le staging ne contient QUE le lot courant : on efface les copies du lot précédent.
        // Ce sont des copies générées par l'app dans son propre dossier (jamais les captures) ;
        // sans ça, un ancien lot (PDF compris) s'accumule et fausse les comptes affichés.
        runCatching { dir.listFiles()?.forEach { it.delete() } }
        val staged = mutableListOf<PublishItem>()

        val groups = GroupsStore.list(context)
        val breadcrumb = PublishShare.breadcrumb(refs(groups), groupId)
        val folder = PublishShare.segments(breadcrumb)
        val groupName = breadcrumb.lastOrNull()
        val pages = groups.firstOrNull { it.id == groupId }?.pages.orEmpty()

        val copies = PublishShare.stageCaptures(
            pages,
            CapturesStore.scansDir(context),
            CapturesStore.optDir(context),
            dir,
        )
        staged += PublishShare.plan(copies, groupId, groupName, folder)

        // Un .txt par capture : le texte OCR, même nom que l'image. Une capture sans OCR
        // n'écrit rien — pas de fichier vide qui laisserait croire à un texte absent côté cible.
        val texts = OcrSelectionStore.allTexts(context)
        for (page in pages) {
            val txt = texts[page]?.trim()
            if (txt.isNullOrEmpty()) continue
            val stem = page.substringBeforeLast('.', page)
            val out = File(dir, PublishShare.flatName("$stem.txt"))
            runCatching { out.writeText(txt, Charsets.UTF_8) }
            staged += PublishShare.plan(listOf(out), groupId, groupName, folder)
        }

        // Le HTML de synthèse du groupe : celui du partage de groupe, réutilisé tel quel.
        val originals = pages.map { File(CapturesStore.scansDir(context), it) }
        val html = buildShareHtml(context, originals, groupName ?: "groupe")
        if (html != null) {
            val out = File(dir, PublishShare.flatName(html.name))
            if (runCatching { html.copyTo(out, overwrite = true) }.isSuccess) {
                staged += PublishShare.plan(listOf(out), groupId, groupName, folder)
            }
        }

        // La fiche PDF du groupe, exactement celle que l'export local écrit dans son dossier.
        ExportOneDrive.fichePdfForGroup(context, groupId)?.let { fiche ->
            val name = PublishShare.fileName(fiche.path.split('/'))
            val out = File(dir, PublishShare.flatName(name))
            runCatching { out.writeBytes(fiche.bytes) }
            staged += PublishShare.plan(listOf(out), groupId, groupName, folder)
        }

        Plan(folder, groupName, staged)
    }.getOrElse { Plan(null, null, emptyList()) }

    /**
     * Prépare le lot du format de partage « Fichiers du groupe » : les images des captures
     * demandées selon [set] (compressées par défaut — `scans_opt/`, suffixe `_c`), le `.txt` du
     * texte OCR de chaque capture, le HTML de synthèse, puis **tout fichier déjà rangé dans le
     * groupe** (documents générés, pièces jointes) s'il y en a.
     *
     * **Pas de fiche PDF** — dans le menu de partage, c'est le format « PDF » qui la porte.
     *
     * `files` est la sélection réelle (ordre affiché à l'écran) ; le groupe ne sert qu'au nom du
     * HTML et au chemin annoncé. Une capture sans OCR n'écrit pas de `.txt` vide.
     */
    fun prepareFiles(
        context: Context,
        groupId: String,
        files: List<File>,
        baseName: String,
        set: ImageSet = ImageSet.SHARE_DEFAULT,
    ): Plan = runCatching {
        val dir = File(context.filesDir, PublishShare.DIR).apply { mkdirs() }
        // Le staging ne contient QUE le lot courant (copies générées par l'app, jamais les captures).
        runCatching { dir.listFiles()?.forEach { it.delete() } }
        val staged = mutableListOf<PublishItem>()

        val groups = GroupsStore.list(context)
        val breadcrumb = PublishShare.breadcrumb(refs(groups), groupId)
        val folder = PublishShare.segments(breadcrumb)
        val groupName = breadcrumb.lastOrNull()

        val pages = files.map { it.name }
        // Date de prise de chaque capture : sert de préfixe au nom déposé, pour garder le tri
        // chronologique même quand le stockage cible réécrit les dates de fichier (OneDrive).
        val dates = pages.associateWith { PublishShare.isoDate(CapturesStore.exifTime(File(CapturesStore.scansDir(context), it))) }
            .mapNotNull { (k, v) -> v?.let { k to it } }
            .toMap()
        val copies = PublishShare.stageSet(
            pages,
            CapturesStore.scansDir(context),
            CapturesStore.optDir(context),
            dir,
            set,
            dates,
        )
        staged += PublishShare.plan(copies, groupId, groupName, folder)
        // Une capture demandée qui n'a donné aucun fichier n'est pas passée sous silence.
        val missing = pages.count { page ->
            copies.none {
                it.name == PublishShare.datedName(page, dates[page]) ||
                    it.name == PublishShare.datedName(PublishShare.compressedName(page), dates[page])
            }
        }

        val texts = OcrSelectionStore.allTexts(context)
        for (page in pages) {
            val txt = texts[page]?.trim()
            if (txt.isNullOrEmpty()) continue
            val stem = page.substringBeforeLast('.', page)
            // Le .txt suit la date de sa capture : dans l'archive, image et texte restent voisins.
            val out = File(dir, PublishShare.datedName("$stem.txt", dates[page]))
            if (runCatching { out.writeText(txt, Charsets.UTF_8) }.isSuccess) {
                staged += PublishShare.plan(listOf(out), groupId, groupName, folder)
            }
        }

        val html = buildShareHtml(
            context,
            files,
            baseName.ifBlank { groupName ?: "groupe" },
            qualityMaxDim = Settings.pdfQualityMaxDim(context),
            images = set,
        )
        if (html != null) {
            val out = File(dir, PublishShare.flatName(html.name))
            if (runCatching { html.copyTo(out, overwrite = true) }.isSuccess) {
                staged += PublishShare.plan(listOf(out), groupId, groupName, folder)
            }
        }

        // Les autres fichiers rangés dans le groupe (documents générés, pièces jointes) : ils
        // partent tels quels, sans transformation. Un lot n'est jamais amputé en silence.
        for (extra in groupExtras(context, groupId)) {
            val out = File(dir, PublishShare.flatName(extra.name))
            if (runCatching { extra.copyTo(out, overwrite = true) }.isSuccess) {
                staged += PublishShare.plan(listOf(out), groupId, groupName, folder)
            }
        }

        Plan(folder, groupName, staged, missing)
    }.getOrElse { Plan(null, null, emptyList()) }

    /** Archive prête à envoyer : fichier, poids, nombre d'entrées, renommages, captures manquantes. */
    data class ZipPlan(
        val archive: File?,
        val bytes: Long,
        val entries: Int,
        val renamed: Int,
        val missing: Int,
        val groupName: String?,
    )

    /**
     * Prépare le format « ZIP » : le lot complet du groupe (« Fichiers du groupe », jeu d'images
     * respecté) réuni dans **une seule archive**, chaque pièce sous les dossiers de son groupe.
     *
     * C'est la voie du partage vers un stockage cloud : une archive conserve l'arborescence là où
     * un envoi de N fichiers l'aplatit.
     */
    fun prepareZip(
        context: Context,
        groupId: String,
        files: List<File>,
        baseName: String,
        set: ImageSet = ImageSet.SHARE_DEFAULT,
    ): ZipPlan {
        val lot = prepareFiles(context, groupId, files, baseName, set)
        if (lot.items.isEmpty()) return ZipPlan(null, 0, 0, 0, lot.missing, lot.groupName)
        val table = PublishShare.zipEntries(lot.items)
        val name = PublishShare.flatName((baseName.ifBlank { lot.groupName ?: "groupe" }) + ".zip")
        val out = File(File(context.filesDir, PublishShare.DIR), name)
        val bytes = PublishShare.writeZip(table.entries, out)
            ?: return ZipPlan(null, 0, 0, table.renamed, lot.missing, lot.groupName)
        return ZipPlan(out, bytes, table.entries.size, table.renamed, lot.missing, lot.groupName)
    }

    /**
     * Fichiers « autres » d'un groupe : tout ce qui est rangé sous `filesDir/group_docs/<id>/`.
     * Ce dossier n'existe que si l'app y a déposé quelque chose (documents générés, pièces
     * jointes) ; absent = liste vide, jamais d'erreur.
     */
    internal fun groupExtras(context: Context, groupId: String): List<File> {
        val dir = File(File(context.filesDir, GROUP_DOCS_DIR), groupId)
        return collectExtras(dir)
    }

    /** Énumération pure et triée (chemin relatif) : testable sans Android. */
    internal fun collectExtras(dir: File): List<File> =
        if (!dir.isDirectory) emptyList()
        else dir.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(dir).path }.toList()

    internal const val GROUP_DOCS_DIR = "group_docs"

    /**
     * Intent de partage : `ACTION_SEND` pour un seul fichier, `ACTION_SEND_MULTIPLE` au-delà,
     * type réel du lot (commun, sinon le générique tous-types), URI `FileProvider` en lecture seule.
     *
     * `ClipData` porte les mêmes URI : sans lui, les cibles qui lisent le presse-papiers de
     * partage ne reçoivent pas le droit de lecture.
     */
    fun buildIntent(context: Context, items: List<PublishItem>): Intent {
        require(items.isNotEmpty()) { "aucun fichier à envoyer" }
        val uris = items.map { Uri.parse(PublishShare.contentUri(it)) }
        return Intent(PublishShare.actionFor(items.size)).apply {
            type = PublishShare.typeFor(items)
            if (items.size == 1) {
                putExtra(Intent.EXTRA_STREAM, uris.first())
            } else {
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            clipData = ClipData.newUri(context.contentResolver, PublishShare.DIR, uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Ouvre le sélecteur système. @return false si aucune activité n'a pu être lancée. */
    fun send(context: Context, items: List<PublishItem>): Boolean = runCatching {
        val intent = Intent.createChooser(buildIntent(context, items), PublishShare.CHOOSER_TITLE)
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
