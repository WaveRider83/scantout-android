package com.ric.scantoutv5

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File

/**
 * C14/C15 — publication vers OneDrive par partage système.
 *
 * Ce fichier ne contient que le câblage Android ; toutes les décisions (liste, MIME, action,
 * URI, poids, chemin de dossiers, découpage par groupe) sont dans [PublishShare] et vérifiées en
 * JVM.
 *
 * Principe : l'app ne vise JAMAIS une app en particulier. Elle prépare des copies dans
 * `filesDir/publish/` et ouvre le sélecteur système « Envoyer vers… » — si OneDrive est installé
 * il y figure, et c'est LUI qui choisit le dossier de destination (il retient le dernier utilisé).
 * Aucune API Android ne permet de créer un dossier OneDrive (mesuré, C13) : les niveaux du chemin
 * `<racine>/<parent>/<groupe>` se créent dans l'écran de destination de OneDrive (« Nouveau
 * dossier »), avec les noms que la fiche de groupe affiche.
 *
 * C15 — un lot ne mélange jamais deux groupes : chaque fichier porte son groupe et son chemin de
 * dossiers, ce qui permet d'afficher « ce qui part » puis « ce qui est parti » PAR GROUPE.
 *
 * Rien n'est supprimé, renommé ni déplacé : les captures, groupes et fichiers de base restent
 * strictement en place, la publication n'ajoute que des copies. Aucun chemin n'est enregistré en
 * préférence : il est calculé et affiché (règle R2 — c'est Ric qui choisit chez OneDrive).
 */
object PublishToCloud {

    /**
     * Lot préparé : le périmètre choisi, les segments de dossiers visés (`null` = envoi à plat) et
     * les fichiers RÉELLEMENT présents, chacun portant son groupe.
     */
    data class Plan(
        val scope: PublishScopeKind,
        val folder: List<String>?,
        val groupName: String?,
        val items: List<PublishItem>,
    ) {
        /** Découpage par groupe, dans l'ordre de préparation (jamais un mélange). */
        val batches: List<GroupBatch> get() = PublishShare.splitByGroup(items)
    }

    /** Fichiers de base locaux : JSON de base (toujours) et classeur .xlsx s'il en existe une copie. */
    private fun baseFiles(filesDir: File): List<File> =
        filesDir.listFiles { f ->
            f.isFile && ((f.name.startsWith("base_") && f.name.endsWith(".json")) ||
                f.name.endsWith(".xlsx", ignoreCase = true))
        }?.sortedBy { it.name }.orEmpty()

    /** Références pures de l'arbre des groupes — même modèle que `PublishShare.breadcrumb`. */
    internal fun refs(groups: List<CaptureGroup>): List<GroupRef> =
        groups.map { GroupRef(it.id, it.name, it.parentId) }

    /**
     * Prépare le lot.
     *
     *  - [PublishScopeKind.GROUPE_COURANT] : les IMAGES du seul groupe visé — chaque capture en
     *    original (`scans/`) et en compressé (`scans_opt/`, suffixe `_c`), copiées à plat dans le
     *    staging pour UN seul geste de sélection dans OneDrive. Pas de PDF (commodité locale), pas
     *    de fichier de base : un dossier de groupe ne contient pas la base locale.
     *  - [PublishScopeKind.TOUS_LES_GROUPES] : sauvegarde complète — toutes les fiches PDF (une par
     *    groupe, préfixées du nom du groupe) + les fichiers de base, à plat.
     *
     * @return le lot ; `items` vide = rien à publier (aucune capture validée).
     */
    fun prepare(context: Context, scope: PublishScopeKind, activeGroupId: String?): Plan = runCatching {
        val dir = File(context.filesDir, PublishShare.DIR).apply { mkdirs() }
        // Le staging ne contient QUE le lot courant : on efface les copies du lot précédent.
        // Ce sont des copies générées par l'app dans son propre dossier (jamais les captures) ;
        // sans ça, un ancien lot (PDF compris) s'accumule et fausse les comptes affichés.
        runCatching { dir.listFiles()?.forEach { it.delete() } }
        val staged = mutableListOf<PublishItem>()

        if (scope == PublishScopeKind.GROUPE_COURANT) {
            val groups = GroupsStore.list(context)
            val breadcrumb = PublishShare.breadcrumb(refs(groups), activeGroupId)
            val folder = PublishShare.segments(breadcrumb)
            val groupName = breadcrumb.lastOrNull()
            val pages = groups.firstOrNull { it.id == activeGroupId }?.pages.orEmpty()
            // Un lot = les pages de CE groupe, jamais celles d'un autre : le découpage est fait
            // par le groupe lui-même, pas après coup sur une liste globale.
            val copies = PublishShare.stageCaptures(
                pages,
                CapturesStore.scansDir(context),
                CapturesStore.optDir(context),
                dir,
            )
            staged += PublishShare.plan(copies, activeGroupId, groupName, folder)

            // Un .txt par capture : le texte OCR, même nom que l'image. Une capture sans OCR
            // n'écrit rien — pas de fichier vide qui laisserait croire à un texte absent côté drive.
            for (page in pages) {
                val txt = runCatching { OcrSelectionStore.textOf(context, page) }.getOrNull()?.trim()
                if (txt.isNullOrEmpty()) continue
                val stem = page.substringBeforeLast('.', page)
                val out = File(dir, PublishShare.flatName("$stem.txt"))
                runCatching { out.writeText(txt, Charsets.UTF_8) }
                staged += PublishShare.plan(listOf(out), activeGroupId, groupName, folder)
            }

            // Le HTML de synthèse du groupe : celui du partage de groupe, réutilisé tel quel.
            val originals = pages.map { File(CapturesStore.scansDir(context), it) }
            val html = buildShareHtml(context, originals, groupName ?: "groupe")
            if (html != null) {
                val out = File(dir, PublishShare.flatName(html.name))
                if (runCatching { html.copyTo(out, overwrite = true) }.isSuccess) {
                    staged += PublishShare.plan(listOf(out), activeGroupId, groupName, folder)
                }
            }
            Plan(scope, folder, groupName, staged)
        } else {
            for (fiche in ExportOneDrive.fichePdfs(context)) {
                val segments = fiche.path.split('/')
                val folder = PublishShare.segments(segments)
                val name = PublishShare.fileName(segments)
                val out = File(dir, PublishShare.flatName(name))
                out.writeBytes(fiche.bytes)
                staged += PublishShare.plan(listOf(out), fiche.groupId, segments.lastOrNull(), folder)
            }
            for (src in baseFiles(context.filesDir)) {
                val out = File(dir, PublishShare.flatName(src.name))
                src.copyTo(out, overwrite = true)
                staged += PublishShare.plan(listOf(out))
            }
            // Lot à plat : pas de dossier unique (sauvegarde complète), mais chaque fiche porte
            // déjà le nom de son groupe — donc pas de mélange ambigu côté OneDrive.
            Plan(scope, folder = null, groupName = null, items = staged)
        }
    }.getOrElse { Plan(scope, null, null, emptyList()) }

    /**
     * Intent de partage : `ACTION_SEND` pour un seul fichier, `ACTION_SEND_MULTIPLE` au-delà,
     * type réel du lot (commun, sinon le générique tous-types), URI `FileProvider` en lecture seule.
     *
     * `ClipData` porte les mêmes URI : sans lui, les cibles qui lisent le presse-papiers de
     * partage (dont l'app OneDrive selon la version) ne reçoivent pas le droit de lecture.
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
