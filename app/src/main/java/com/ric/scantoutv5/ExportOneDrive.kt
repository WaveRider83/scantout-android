package com.ric.scantoutv5

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.ric.scantoutv5.receipt.NotesCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Export local — la synchro interne de Scantout vers le dossier choisi par Ric (SAF,
 * `Settings.publishTargetUri`).
 *
 * Un groupe exporté = un dossier. Sous le dossier choisi — et dans LUI, sans sous-dossier
 * « Scantout » intermédiaire (décision Ric 18/12) — l'export reproduit l'arborescence des groupes
 * (`<Groupe>/<Sous-groupe>/…`) et y dépose pour chaque groupe : les images originales (`scans/`),
 * leurs versions compressées `_c` (`scans_opt/`), le `.txt` du texte OCR de chaque capture, le HTML
 * de synthèse du groupe et sa fiche PDF.
 *
 * Rien n'est supprimé : un fichier de même nom est remplacé (c'est la mise à jour), tout le reste
 * du dossier est laissé intact — aucune propagation de suppression, jamais.
 */
object ExportOneDrive {

    /**
     * Dispatcher UNIQUE des copies de l'export, borné à [COPY_PARALLELISM] écritures simultanées.
     *
     * Pourquoi borné plutôt que `Dispatchers.IO` brut : chaque copie décode/relit un fichier et
     * écrit chez un `DocumentsProvider` (chiffrement, MediaProvider…) ; lancer 800 copies d'un
     * coup ne gagne rien et fait exploser la mémoire (plusieurs JPEG décodés simultanément).
     * Quatre volets suffisent à saturer le stockage d'un téléphone et restent sous la mémoire
     * d'un appareil modeste. Le scope reste celui de [ExportManager] : aucun scope local n'est
     * créé ici, donc rien ne fuit et quitter un écran n'arrête pas l'export.
     */
    internal const val COPY_PARALLELISM: Int = 4
    private val copyDispatcher = Dispatchers.IO.limitedParallelism(COPY_PARALLELISM)

    sealed class Result {
        /** Aucun dossier configuré (ou permission perdue) : il faut (re)lancer le picker. */
        object NeedFolder : Result()
        /** Arrêt demandé : compte honnête de ce qui a déjà été écrit / sauté. */
        data class Cancelled(
            val filesCopied: Int = 0,
            val unchanged: Int = 0,
            val failed: Int = 0,
            val groups: Int = 0,
            val dating: ExportDating.Dating = ExportDating.Dating(),
        ) : Result()
        data class Ok(
            val filesCopied: Int,
            val groups: Int,
            val validated: Int,
            val originalsFallback: Int = 0,
            val unchanged: Int = 0,
            val failed: Int = 0,
            val dating: ExportDating.Dating = ExportDating.Dating(),
        ) : Result()
        data class Error(val message: String) : Result()
    }

    // ---------- Dossier ----------

    /**
     * Dossier cible de l'export : la MÊME résolution que l'écran « Export local »
     * (`Settings.publishTargetUri`), qui fait gagner `publish_folder_uri` et ne retombe sur
     * l'ancienne clé `onedrive_tree_uri` que pour les installations existantes.
     */
    fun configuredTree(context: Context): Uri? =
        Settings.publishTargetUri(context)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    /**
     * Prend le droit persistant puis enregistre le dossier comme cible d'export
     * (clé neuve + miroir legacy via [Settings.setPublishTarget]).
     *
     * @return true si le droit est réellement persisté. Un droit MORT n'est jamais enregistré :
     * en cas d'échec l'ancien dossier reste la cible et l'appelant doit le signaler.
     */
    fun persistTreePermission(context: Context, uri: Uri): Boolean {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        if (!hasPersistedWrite(context, uri.toString())) return false
        Settings.setPublishTarget(context, uri.toString())
        return true
    }

    private fun targetRoot(context: Context): DocumentFile? {
        val treeUri = configuredTree(context) ?: return null
        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return null
        if (!root.isDirectory || !root.canWrite()) return null
        return root
    }

    /**
     * Datage actif pour CETTE cible et CETTE installation (spec Ric 18/12) : `MANAGE_EXTERNAL_STORAGE`
     * accordé **et** dossier cible traduisible en chemin réel. Jamais une exception : en cas de
     * doute on répond « non accordé », donc l'export se fait comme avant.
     *
     * C'est aussi ce que lit l'écran « Export local » pour expliquer l'état à Ric.
     */
    internal fun datingMode(context: Context): ExportDating.Mode = runCatching {
        val granted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
        ExportDating.mode(granted, ExportDating.treeUriToPath(configuredTree(context)?.toString()))
    }.getOrDefault(ExportDating.Mode.NO_PERMISSION)

    // ---------- Export ----------

    /**
     * Arbre des groupes (DFS depuis la racine), dans l'ordre de création — **tous** les groupes,
     * y compris ceux sans capture (un groupe = un dossier, même vide).
     */
    private fun planGroups(context: Context): List<ExportGroupPlan> = planExportTree(GroupsStore.list(context))

    /** Une capture « validée » = son OCR a produit du texte : seule à entrer dans la fiche PDF. */
    private fun validatedPages(pages: List<String>, texts: Map<String, String>): List<String> =
        pages.filter { !texts[it].isNullOrBlank() }

    /** Archive prête à envoyer : fichier, poids, entrées, dossiers, renommages de doublons. */
    data class ZipLot(
        val archive: File?,
        val bytes: Long,
        val entries: Int,
        val groups: Int,
        val renamed: Int,
        /** Rapports WOFR rattachés dont le PDF source était injoignable (dossier perdu / supprimé). */
        val woManquants: Int = 0,
    )

    /**
     * Poids du partage, mesuré avant de le lancer : uniquement les pièces qui partent **telles
     * quelles** — images (selon le jeu choisi) et textes OCR. Les pièces générées (synthèse HTML,
     * fiche PDF) ne sont pas comptées : elles n'existent pas encore, et une taille devinée serait
     * un mensonge sur un envoi qui peut peser 110 Mo.
     */
    data class LotSize(
        val groupes: Int,
        val dossiers: Int,
        val images: Int,
        val imagesBytes: Long,
        val textes: Int,
        val textesBytes: Long,
    ) {
        val octets: Long get() = imagesBytes + textesBytes
    }

    /** Poids du lot d'une sélection de groupes (chacun avec ses sous-groupes) pour [set]. */
    suspend fun lotSize(context: Context, groupIds: Collection<String>, set: ImageSet): LotSize =
        withContext(Dispatchers.IO) {
            val plans = plansRelatifs(planGroups(context), groupIds)
            val texts = OcrSelectionStore.allTexts(context)
            val originals = CapturesStore.scansDir(context)
            val optDir = CapturesStore.optDir(context)
            var images = 0
            var imagesBytes = 0L
            var textes = 0
            var textesBytes = 0L
            for (plan in plans) for (page in plan.pages) {
                if (set.hasOriginals) File(originals, page).takeIf { it.isFile }?.let {
                    images += 1
                    imagesBytes += it.length()
                }
                if (set.hasCompressed) File(optDir, page).takeIf { it.isFile }?.let {
                    images += 1
                    imagesBytes += it.length()
                }
                texts[page]?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    textes += 1
                    textesBytes += it.toByteArray(Charsets.UTF_8).size.toLong()
                }
            }
            // Les dossiers du lot, y compris les feuilles vides : c'est ce que l'archive déclare.
            val dirs = plans.flatMap { p ->
                val segs = p.crumbs.filter { it.isNotBlank() }
                segs.indices.map { i -> segs.take(i + 1).joinToString("/") }
            }.distinct()
            LotSize(plans.size, dirs.size, images, imagesBytes, textes, textesBytes)
        }

    /** Poids d'une sélection de captures (formats Image / PDF / Texte / HTML). */
    suspend fun selectionSize(context: Context, files: List<File>, set: ImageSet): LotSize =
        withContext(Dispatchers.IO) {
            val texts = OcrSelectionStore.allTexts(context)
            val optDir = CapturesStore.optDir(context)
            var images = 0
            var imagesBytes = 0L
            var textes = 0
            var textesBytes = 0L
            for (f in files) {
                if (set.hasOriginals && f.isFile && f.canRead()) {
                    images += 1
                    imagesBytes += f.length()
                }
                if (set.hasCompressed) File(optDir, f.name).takeIf { it.isFile }?.let {
                    images += 1
                    imagesBytes += it.length()
                }
                texts[f.name]?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    textes += 1
                    textesBytes += it.toByteArray(Charsets.UTF_8).size.toLong()
                }
            }
            LotSize(0, 0, images, imagesBytes, textes, textesBytes)
        }

    /**
     * « Partager en ZIP » : le lot d'un groupe mis en archive, **sans les ancêtres** du groupe
     * choisi — les parents n'ont pas été demandés.
     *
     *  - un seul groupe coché : son contenu est **directement à la racine** de l'archive (ses
     *    sous-dossiers gardent leur nom), l'archive portant déjà le nom du groupe ;
     *  - plusieurs groupes cochés : un dossier à leur nom, sinon les contenus se mélangeraient ;
     *  - pour chaque groupe : les images selon [set] (`flatName`, `_c` à côté de son original),
     *    le `.txt` OCR de chaque capture, le HTML de synthèse et la fiche PDF du groupe ;
     *  - noms **non datés** : la date de prise est portée par le fichier, pas par son nom
     *    (contrairement à l'export OneDrive, où elle est le seul repère qui survit).
     *
     * Rien n'est lu depuis `filesDir/publish` : les pièces générées vont dans un dossier de travail
     * du cache, purgé à chaque appel. Sert au partage `ACTION_SEND` en `application/zip`.
     */
    suspend fun buildGroupZip(
        context: Context,
        groupIds: Collection<String>,
        baseName: String,
        set: ImageSet = Settings.exportImageSet(context),
        onProgress: ((done: Int, total: Int, etape: String) -> Unit)? = null,
    ): ZipLot = withContext(Dispatchers.IO) {
        // Portée = la sélection, pas sa racine : l'utilisateur qui ne coche que le sous-groupe « B » n'expédie
        // pas la racine « A » en entier. Chaque groupe coche emmène ses sous-groupes, comme la synchro.
        val plans = plansRelatifs(planGroups(context), groupIds)
        if (plans.isEmpty()) return@withContext ZipLot(null, 0, 0, 0, 0)
        val texts = OcrSelectionStore.allTexts(context)
        val originals = CapturesStore.scansDir(context)
        val optDir = CapturesStore.optDir(context)
        // Avancement : une étape par image à joindre, trois par groupe (synthèse HTML, fiche PDF,
        // rapport WOFR rattaché).
        val totalEtapes = plans.sumOf { it.pages.size } + plans.size * 3
        var etape = 0
        fun tick(libelle: String) {
            etape += 1
            onProgress?.invoke(etape, totalEtapes, libelle)
        }
        val work = File(context.cacheDir, "zip_stage").apply {
            deleteRecursively()
            mkdirs()
        }
        val items = ArrayList<PublishItem>(plans.sumOf { it.pages.size } * 2 + plans.size * 3)
        var woManquants = 0
        for (plan in plans) {
            val crumbs = plan.crumbs.filter { it.isNotBlank() }
            val validated = validatedPages(plan.pages, texts)
            if (plan.isEmpty) continue
            for (page in plan.pages) {
                tick("images · ${plan.name}")
                val original = File(originals, page)
                if (set.hasOriginals && original.isFile && original.canRead()) {
                    items += PublishItem(original, PublishShare.flatName(page), "image/jpeg", plan.id, plan.name, crumbs)
                }
                if (set.hasCompressed) {
                    val opt = File(optDir, page)
                    if (opt.isFile && opt.canRead()) {
                        items += PublishItem(
                            opt, PublishShare.flatName(PublishShare.compressedName(page)),
                            "image/jpeg", plan.id, plan.name, crumbs,
                        )
                    }
                }
                val txt = texts[page]?.trim()
                if (!txt.isNullOrEmpty()) {
                    val stem = page.substringBeforeLast('.', page)
                    val f = File(work, "${plan.id}_$stem.txt")
                    if (runCatching { f.writeText(txt, Charsets.UTF_8) }.isSuccess) {
                        items += PublishItem(f, "$stem.txt", "text/plain", plan.id, plan.name, crumbs)
                    }
                }
            }
            // Synthèse HTML du groupe (toujours réécrite : elle porte « Généré le … »).
            tick("synthèse · ${plan.name}")
            buildShareHtml(context, plan.pages.map { File(originals, it) }, plan.name)?.let { html ->
                if (html.isFile) {
                    items += PublishItem(html, html.name ?: "${plan.name}.html", "text/html", plan.id, plan.name, crumbs)
                }
            }
            // Fiche PDF du groupe : captures validées uniquement (sans OCR, pas de fiche).
            if (validated.isNotEmpty()) {
                tick("fiche PDF · ${plan.name}")
                val bytes = buildFichePdf(
                    context,
                    listOf(
                        GroupExport(
                            plan.crumbs.joinToString("/"),
                            validated.map { File(originals, it) },
                            plan.notes,
                            plan.id,
                        ),
                    ),
                )
                if (bytes != null) {
                    val f = File(work, "${plan.id}.pdf")
                    if (runCatching { f.writeBytes(bytes) }.isSuccess) {
                        val name = PublishShare.fileName(plan.nomArchive())
                        items += PublishItem(f, name, "application/pdf", plan.id, plan.name, crumbs)
                    }
                }
            }
            // Rapport WOFR rattaché au groupe (SN + date, liaison persistée) : le PDF source est
            // relu et copié dans le dossier de travail pour entrer dans l'archive. Source
            // injoignable = PDF manquant signalé au bilan, l'archive n'est pas bloquée.
            tick("rapport WOFR · ${plan.name}")
            val wo = runCatching { WoStore.rapportDuGroupe(context, plan.id) }.getOrNull()
            if (wo != null) {
                val nomWo = WoStore.nomPdf(wo)
                val staged = File(work, "${plan.id}_$nomWo")
                if (WoStore.copierPdf(context, wo, staged) && staged.length() > 0) {
                    items += PublishItem(staged, nomWo, "application/pdf", plan.id, plan.name, crumbs)
                } else {
                    woManquants++
                }
            }
        }
        if (items.isEmpty()) {
            work.deleteRecursively()
            return@withContext ZipLot(null, 0, 0, plans.size, 0, woManquants)
        }
        val table = PublishShare.zipEntries(items)
        val name = PublishShare.flatName((baseName.ifBlank { plans.first().name }) + ".zip")
        val out = File(File(context.filesDir, PublishShare.DIR), name)
        // Un dossier par groupe, feuilles vides comprises — comme la synchro locale. Les préfixes
        // (ancêtres hors sous-arbre) sont créés aussi, sinon une entrée pointerait vers un dossier
        // que l'archive ne déclare pas.
        val dirs = plans.flatMap { p ->
            val segs = p.crumbs.filter { it.isNotBlank() }
            segs.indices.map { i -> segs.take(i + 1).joinToString("/") }
        }.distinct()
        val bytes = PublishShare.writeZip(table.entries, out, dirs)
            ?: return@withContext ZipLot(null, 0, 0, plans.size, table.renamed, woManquants)
        work.deleteRecursively()
        ZipLot(out, bytes, table.entries.size, plans.size, table.renamed, woManquants)
    }

    /**
     * « Synchroniser ce groupe » : un appui, un dossier de groupe.
     *
     * Écrit sous le dossier choisi l'arborescence exacte du groupe (tous ses ancêtres, comme
     * l'Explorateur) et y dépose : chaque image originale, sa version compressée `_c`, le `.txt`
     * OCR de chaque capture, le HTML de synthèse du groupe et la fiche PDF du groupe.
     *
     * Groupe sans capture : son dossier est créé (et celui de ses ancêtres) et l'appelant reçoit
     * un `Ok` honnête à 0 fichier — ce n'est pas une erreur, le groupe existe bel et bien.
     */
    suspend fun exportGroupTree(
        context: Context,
        groupId: String,
        cancel: ExportCancelToken = ExportCancelToken(),
        onProgress: ((Int, Int, String) -> Unit)? = null,
    ): Result {
        val stats = ExportStats()
        val started = System.nanoTime()
        val root = targetRoot(context) ?: return Result.NeedFolder
        val plan = planGroups(context).firstOrNull { it.id == groupId }
            ?: return Result.Error("Groupe introuvable")
        // Jamais de fusion silencieuse : deux frères dont le nom replié est identique viseraient le
        // même dossier. Le refus est explicite (même règle que l'écran de la fiche groupe) et
        // précède toute création de dossier.
        val collision = PublishShare.siblingCollisions(PublishToCloud.refs(GroupsStore.list(context)))[groupId]
        if (collision != null) {
            return Result.Error(
                "« ${collision.segment} » est aussi le nom de « ${collision.otherName} » au même niveau — renommez l'un des deux"
            )
        }
        val total = exportPlanWeight(plan)
        val progress = ExportProgress(onProgress, total, plan.name)
        val texts = OcrSelectionStore.allTexts(context)
        val r = writeGroup(context, root, plan, cancel, stats, ExportDirIndex(stats), texts, datingMode(context)) {
            progress.tick()
        }
        if (r is Result.Ok) onProgress?.invoke(total, total, "Terminé")
        val files = when (r) {
            is Result.Ok -> r.filesCopied + r.unchanged
            is Result.Cancelled -> r.filesCopied + r.unchanged
            else -> 0
        }
        ExportPerf.log(stats.line("groupe=\"${plan.name}\"", null, files, stats.safBytes.get(), ExportPerf.elapsedMs(started)))
        return r
    }

    /**
     * « Synchroniser tous les groupes » : la MÊME arborescence que la fiche de groupe, mais pour
     * tous les groupes d'un coup, sous le dossier choisi. La structure des groupes et sous-groupes
     * est déjà dedans, chaque groupe avec sa fiche PDF — et chaque groupe sans capture y a son
     * dossier vide (un groupe = un dossier, même vide).
     */
    suspend fun exportAllTree(
        context: Context,
        cancel: ExportCancelToken = ExportCancelToken(),
        onProgress: ((Int, Int, String) -> Unit)? = null,
    ): Result {
        val startedAll = System.nanoTime()
        val stats = ExportStats()
        val root = targetRoot(context) ?: return Result.NeedFolder
        val plans = planGroups(context)
        if (plans.isEmpty()) return Result.Error("Aucun groupe à exporter")
        // Un export « tous les groupes » ne doit pas fusionner deux frères de même nom replié :
        // on s'arrête AVANT d'écrire quoi que ce soit plutôt que d'écraser un dossier par un autre.
        val collisions = PublishShare.siblingCollisions(PublishToCloud.refs(GroupsStore.list(context)))
        if (collisions.isNotEmpty()) {
            val c = collisions.values.first()
            return Result.Error(
                "Deux groupes visent le même dossier : « ${c.segment} » (dont « ${c.otherName} ») — renommez l'un des deux"
            )
        }
        val total = plans.sumOf { exportPlanWeight(it) }
        val progress = ExportProgress(onProgress, total, null)
        var written = 0
        var unchanged = 0
        var failed = 0
        var pages = 0
        var groups = 0
        val mode = datingMode(context)
        var dating = ExportDating.Dating(mode)
        // Une SEULE lecture de l'OCR et du mode de datage pour tout l'export : avant, chaque groupe
        // relisait `ocr_selection.json` en entier et re-testait le droit SAF.
        val texts = OcrSelectionStore.allTexts(context)
        val index = ExportDirIndex(stats)
        val result = run {
            for (plan in plans) {
                if (cancel.isCancelled) return@run Result.Cancelled(written, unchanged, failed, groups, dating)
                val snap = stats.snapshot()
                val groupStart = System.nanoTime()
                progress.label = plan.name
                val r = writeGroup(context, root, plan, cancel, stats, index, texts, mode) {
                    progress.tick()
                }
                val groupFiles = when (r) {
                    is Result.Ok -> r.filesCopied + r.unchanged
                    is Result.Cancelled -> r.filesCopied + r.unchanged
                    else -> 0
                }
                ExportPerf.log(
                    stats.line(
                        "groupe=\"${plan.name}\"", snap, groupFiles,
                        stats.safBytes.get() - snap.safBytes, ExportPerf.elapsedMs(groupStart),
                    )
                )
                when (r) {
                    is Result.Ok -> {
                        written += r.filesCopied
                        unchanged += r.unchanged
                        failed += r.failed
                        pages += r.validated
                        groups++
                        dating = dating.plus(r.dating)
                    }
                    is Result.Cancelled ->
                        return@run Result.Cancelled(written + r.filesCopied, unchanged + r.unchanged, failed + r.failed, groups,
                            dating.plus(r.dating))
                    is Result.NeedFolder -> return@run Result.NeedFolder
                    is Result.Error -> return@run r
                }
            }
            onProgress?.invoke(total, total, "Terminé")
            Result.Ok(
                filesCopied = written,
                groups = groups,
                validated = pages,
                unchanged = unchanged,
                failed = failed,
                dating = dating,
            )
        }
        val filesTotal = when (result) {
            is Result.Ok -> result.filesCopied + result.unchanged
            is Result.Cancelled -> result.filesCopied + result.unchanged
            else -> 0
        }
        val groupsTotal = when (result) {
            is Result.Ok -> result.groups
            is Result.Cancelled -> result.groups
            else -> 0
        }
        ExportPerf.log(
            stats.line("TOTAL groupes=$groupsTotal", null, filesTotal, stats.safBytes.get(), ExportPerf.elapsedMs(startedAll))
        )
        return result
    }

    /**
     * Écrit UN groupe dans son dossier : images (original + `_c`), `.txt` OCR, HTML de synthèse et
     * fiche PDF. Aucune suppression : seuls les fichiers de même nom sont remplacés.
     *
     * Groupe sans capture : le dossier est créé puis on s'arrête — aucun PDF ni HTML vide inventé.
     */
    private suspend fun writeGroup(
        context: Context,
        root: DocumentFile,
        plan: ExportGroupPlan,
        cancel: ExportCancelToken,
        stats: ExportStats = ExportStats(),
        index: ExportDirIndex = ExportDirIndex(stats),
        texts: Map<String, String> = OcrSelectionStore.allTexts(context),
        mode: ExportDating.Mode = datingMode(context),
        images: ImageSet = Settings.exportImageSet(context),
        emit: () -> Unit,
    ): Result = coroutineScope {
        val sink = ExportDatingSink(mode)
        val tDir = System.nanoTime()
        val dir = ensureDir(root, plan.crumbs, index, stats)
            ?: return@coroutineScope Result.Error("Création du dossier « ${plan.name} » impossible")
        stats.dirMs.addAndGet(ExportPerf.elapsedMs(tDir))
        // Rapport WOFR rattaché au groupe (SN + date, liaison persistée) : il est déposé dans le
        // dossier du groupe même si celui-ci n'a aucune capture ; un groupe vide sans rapport
        // garde son dossier vide, comme avant.
        val woRapport = runCatching { WoStore.rapportDuGroupe(context, plan.id) }.getOrNull()
        if (plan.isEmpty && woRapport == null) {
            emit()
            return@coroutineScope Result.Ok(filesCopied = 0, groups = 1, validated = 0, dating = ExportDating.Dating(mode))
        }
        val originals = CapturesStore.scansDir(context)
        val optDir = CapturesStore.optDir(context)
        // Date de prise de vue de chaque capture, calculée UNE fois : EXIF d'abord, mtime source
        // ensuite (`CapturesStore.exifTime`, mis en cache), `null` si aucune — jamais inventée.
        // Elle sert aux DEUX fichiers déposés pour cette capture : l'original et sa version `_c`
        // (une version compressée n'a pas d'EXIF propre : sa date de prise est celle de la capture).
        val tDates = System.nanoTime()
        val captureDates = plan.pages.associateWith { captureDateFor(File(originals, it)) }
        stats.datesMs.addAndGet(ExportPerf.elapsedMs(tDates))
        // Liste des copies : la SOURCE réelle et le nom déposé. Plus de staging (`export_stage`) :
        // le flux va directement de `scans/`/`scans_opt/` vers l'OutputStream SAF, une seule
        // écriture au lieu de deux (cacheDir puis SAF). L'ordre et les règles sont inchangés :
        // original d'abord, `_c` ensuite, capture absente = rien d'écrit.
        val copies = ArrayList<ExportCopy>(plan.pages.size * 2)
        for (page in plan.pages) {
            val original = File(originals, page)
            val date = captureDates[page]
            // Jeu d'images du réglage : originaux seuls, dérivés `_c` seuls, ou les deux.
            if (images.hasOriginals && original.isFile && original.canRead()) {
                copies += ExportCopy(original, PublishShare.flatName(page), date)
            }
            if (images.hasCompressed) {
                val opt = File(optDir, page)
                if (opt.isFile && opt.canRead()) {
                    copies += ExportCopy(opt, PublishShare.flatName(PublishShare.compressedName(page)), date)
                }
            }
        }
        val fallback = plan.pages.count { p -> !File(optDir, p).isFile && File(originals, p).isFile }
        val validated = validatedPages(plan.pages, texts)

        // Copies parallèles bornées (COPY_PARALLELISM) : chaque volet consulte le jeton
        // d'annulation AVANT d'écrire, donc un arrêt reste effectif entre deux fichiers.
        val copyJobs = copies.map { copy ->
            async(copyDispatcher) {
                if (cancel.isCancelled) return@async null
                val tWrite = System.nanoTime()
                // Seules les IMAGES sont datées ; les documents générés gardent la date de l'export.
                val r = if (PublishShare.isImage(copy.name)) {
                    writeFile(context, dir, copy.name, copy.src, copy.dateMs, sink, index, stats)
                } else {
                    writeFile(context, dir, copy.name, copy.src, index = index, stats = stats)
                }
                stats.recordWrite(copy.name, ExportPerf.elapsedMs(tWrite), copy.src.length())
                emit()
                r
            }
        }
        // Le texte OCR de chaque capture, même nom que l'image (une capture sans OCR n'écrit rien).
        val txtJobs = plan.pages.mapNotNull { page ->
            val txt = texts[page]?.trim()
            if (txt.isNullOrEmpty()) return@mapNotNull null
            val stem = page.substringBeforeLast('.', page)
            async(copyDispatcher) {
                if (cancel.isCancelled) return@async null
                val tTxt = System.nanoTime()
                val outcome = writeBytes(context, dir, "$stem.txt", "text/plain", txt.toByteArray(), index = index, stats = stats)
                stats.txtMs.addAndGet(ExportPerf.elapsedMs(tTxt))
                stats.txtFiles.incrementAndGet()
                emit()
                outcome
            }
        }
        // La synthèse du groupe, celle que produit l'app — horodatée (« Généré le … »).
        val htmlJob = if (plan.isEmpty) null else async(copyDispatcher) {
            if (cancel.isCancelled) return@async null
            val tHtml = System.nanoTime()
            val html = buildShareHtml(context, plan.pages.map { File(originals, it) }, plan.name)
            var outcome: WriteOutcome? = null
            if (html != null && html.isFile) {
                // Horodaté à chaque génération : toujours réécrit (même taille, date différente).
                outcome = writeBytes(context, dir, html.name, "text/html", html.readBytes(), alwaysRewrite = true, index = index, stats = stats)
                emit()
            }
            stats.htmlMs.addAndGet(ExportPerf.elapsedMs(tHtml))
            outcome
        }
        // La fiche PDF du groupe (captures validées uniquement : sans OCR, pas de fiche).
        val pdfJob = if (validated.isEmpty()) null else async(copyDispatcher) {
            if (cancel.isCancelled) return@async null
            val tPdf = System.nanoTime()
            val fiche = buildFichePdf(
                context,
                listOf(GroupExport(plan.nomArchive().joinToString(" - "), validated.map { File(originals, it) }, plan.notes, plan.id)),
            )
            var outcome: WriteOutcome? = null
            if (fiche != null) {
                val pdfName = PublishShare.fileName(plan.nomArchive())
                // Fiche regénérée (elle porte « Générée le … ») : toujours réécrite.
                outcome = writeBytes(context, dir, pdfName, "application/pdf", fiche, alwaysRewrite = true, index = index, stats = stats)
                emit()
            }
            stats.pdfMs.addAndGet(ExportPerf.elapsedMs(tPdf))
            outcome
        }
        // Rapport WOFR rattaché : PDF source relu au moment de l'export et déposé tel quel dans le
        // dossier du groupe. Source injoignable (droit perdu, PDF supprimé) = échec compté ;
        // l'export continue et le bilan le signale.
        val wo = woRapport
        val woJob = if (wo == null) null else async(copyDispatcher) {
            if (cancel.isCancelled) return@async null
            val tWo = System.nanoTime()
            val tmp = WoStore.copierVersCache(context, wo)
            var outcome: WriteOutcome? = null
            if (tmp != null && tmp.isFile) {
                outcome = writeFile(context, dir, WoStore.nomPdf(wo), tmp, index = index, stats = stats).outcome
                runCatching { tmp.delete() }
            } else {
                outcome = WriteOutcome.FAILED
            }
            stats.pdfMs.addAndGet(ExportPerf.elapsedMs(tWo))
            outcome
        }

        // Agrégation déterministe, hors des volets : aucun compteur partagé mutable.
        var written = 0
        var unchanged = 0
        var failed = 0
        var tally = ExportDating.Tally()
        fun account(outcome: WriteOutcome?) {
            when (outcome) {
                WriteOutcome.WRITTEN -> written++
                WriteOutcome.UNCHANGED -> unchanged++
                WriteOutcome.FAILED -> failed++
                null -> Unit
            }
        }
        for (r in copyJobs.awaitAll()) {
            if (r == null) continue
            account(r.outcome)
            r.dating?.let { tally = tally.with(it) }
        }
        for (o in txtJobs.awaitAll()) account(o)
        account(htmlJob?.await())
        account(pdfJob?.await())
        account(woJob?.await())

        if (cancel.isCancelled) {
            return@coroutineScope Result.Cancelled(written, unchanged, failed, groups = 0, dating = ExportDating.Dating(mode, tally))
        }
        Result.Ok(
            filesCopied = written,
            groups = 1,
            validated = plan.pages.size,
            originalsFallback = fallback,
            unchanged = unchanged,
            failed = failed,
            dating = ExportDating.Dating(mode, tally),
        )
    }

    /** Une copie à déposer : la source réelle (jamais une copie staging) et son nom cible. */
    private data class ExportCopy(val src: File, val name: String, val dateMs: Long?)

    /**
     * Progression PUBLIÉE de façon monotone, même quand les copies sont parallèles.
     *
     * Pourquoi : depuis que les écritures partent sur plusieurs volets, deux copies peuvent
     * terminer dans le désordre ; sans garde, l'écran verrait « 41/1317 » puis « 39/1317 » et la
     * barre reculerait. Le compteur avance atomiquement, seule la PUBLICATION est ordonnée.
     * [label] est mutable : l'export « tous les groupes » change de groupe à chaque tour.
     */
    private class ExportProgress(
        private val cb: ((Int, Int, String) -> Unit)?,
        private val total: Int,
        @Volatile var label: String?,
    ) {
        private val done = AtomicInteger(0)
        private val lastPublished = AtomicInteger(0)

        fun tick() {
            val n = done.incrementAndGet()
            val callback = cb ?: return
            val name = label ?: return
            synchronized(lastPublished) {
                if (n > lastPublished.get()) {
                    lastPublished.set(n)
                    callback(n, total, name)
                }
            }
        }
    }

    /**
     * Date de prise de vue d'une capture source, pour le datage de l'export.
     *
     * Même chaîne que l'affichage ([CapturesStore.photoTime]) : EXIF (mis en cache) d'abord, mtime
     * du fichier source ensuite — mais `null` quand aucune des deux n'existe, pour ne JAMAIS
     * écrire une date inventée (1970) sur un fichier exporté.
     */
    private fun captureDateFor(file: File): Long? = runCatching {
        ExportDating.captureDate(CapturesStore.exifTime(file), file.lastModified())
    }.getOrNull()

    /** Fiche PDF en mémoire + le groupe dont elle vient (identifiant et fil d'Ariane). */
    internal data class FichePdf(val groupId: String?, val path: String, val bytes: ByteArray)

    /**
     * Fiche PDF d'UN groupe, telle que l'export l'écrit — sert au PARTAGE de ce groupe (le lot
     * emporte les mêmes contenus que l'export local). `null` = aucune capture validée, on n'invente
     * pas de fiche.
     */
    /**
     * Nom du groupe dans l'archive : son chemin relatif, ou son nom seul quand il est coché
     * seul (le chemin est alors vide : son contenu part à la racine du zip, mais le PDF et la
     * fiche doivent quand même porter son nom).
     */
    private fun ExportGroupPlan.nomArchive(): List<String> =
        crumbs.filter { it.isNotBlank() }.ifEmpty { listOf(name) }

    internal fun fichePdfForGroup(context: Context, groupId: String): FichePdf? {
        val plan = planGroups(context).firstOrNull { it.id == groupId } ?: return null
        val texts = OcrSelectionStore.allTexts(context)
        val originals = CapturesStore.scansDir(context)
        val validated = validatedPages(plan.pages, texts).map { File(originals, it) }.filter { it.isFile }
        if (validated.isEmpty()) return null
        val path = plan.nomArchive().joinToString(" - ")
        val bytes = buildFichePdf(context, listOf(GroupExport(path, validated, plan.notes, plan.id))) ?: return null
        return FichePdf(plan.id, path, bytes)
    }

    // ---------- SAF helpers ----------

    private fun sanitizeSegment(name: String): String {
        val cleaned = name.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
            .trim('.', ' ')
        return cleaned.ifBlank { "_" }
    }

    /** Crée (si besoin) l'arborescence de segments sous root, en s'appuyant sur l'index de dossiers. */
    private fun ensureDir(
        root: DocumentFile,
        segments: List<String>,
        index: ExportDirIndex,
        stats: ExportStats? = null,
    ): DocumentFile? {
        var current = root
        for (raw in segments) {
            val name = sanitizeSegment(raw)
            val existing = index.childDir(current, name)
            if (existing != null) {
                current = existing
                continue
            }
            val created = current.createDirectory(name) ?: return null
            index.put(current, created)
            current = created
        }
        return current
    }

    /** Résultat d'une écriture de fichier dans le dossier cible. */
    private enum class WriteOutcome { WRITTEN, UNCHANGED, FAILED }

    /** Écriture + issue du datage (null quand le fichier n'est pas une image à dater). */
    private data class WriteResult(val outcome: WriteOutcome, val dating: ExportDating.Outcome? = null)

    /** Fichier existant de ce nom (non récursif), ou null. */
    private fun existingFile(dir: DocumentFile, name: String, stats: ExportStats? = null): DocumentFile? {
        val tList = System.nanoTime()
        val found = runCatching { dir.listFiles().firstOrNull { !it.isDirectory && it.name == name } }.getOrNull()
        stats?.listCount(ExportPerf.elapsedMs(tList))
        return found
    }

    /**
     * Écrit/écrase un fichier dans dir. Un fichier déjà à jour (même nom, même taille) est
     * laissé tel quel : c'est la reprise simple — seules les différences sont réécrites.
     *
     * [index] : quand il est fourni, l'existence d'un fichier est lue dans l'index du dossier
     * (une seule énumération SAF par dossier pour tout l'export) au lieu d'un `listFiles()` par
     * fichier — c'était 74 % du temps d'export mesuré. Tout fichier créé est réinséré dans
     * l'index, tout fichier supprimé en est retiré : aucune chance de servir une vue périmée.
     *
     * Datage (spec Ric 18/12) : quand [date] est fourni (images uniquement), la date de prise de
     * vue est posée APRÈS l'écriture — et aussi sur un fichier laissé inchangé, sinon un export
     * fait avant l'accord de la permission garderait sa date d'export pour toujours.
     * Aucune issue de datage ne change l'issue de l'écriture : le datage ne bloque jamais l'export.
     */
    private fun writeFile(
        context: Context,
        dir: DocumentFile,
        name: String,
        src: File,
        date: Long? = null,
        sink: ExportDatingSink? = null,
        index: ExportDirIndex? = null,
        stats: ExportStats? = null,
    ): WriteResult =
        runCatching {
            val safe = sanitizeSegment(name)
            // `index` fourni ⇒ la réponse de l'index est la réponse (présent ou absent) : un
            // `listFiles()` de repli par fichier NOUVEAU était exactement le coût qu'on supprime.
            val existing = if (index != null) index.childFile(dir, safe) else existingFile(dir, safe, stats)
            if (shouldSkipWrite(existing?.length(), src.length())) {
                return@runCatching WriteResult(WriteOutcome.UNCHANGED, sink?.date(existing?.uri?.toString(), date))
            }
            // supprime l'existant (écrasement)
            existing?.delete()
            index?.remove(dir, safe)
            val mime = mimeOf(safe)
            val target = dir.createFile(mime, safe) ?: return@runCatching WriteResult(WriteOutcome.FAILED)
            index?.put(dir, target)
            context.contentResolver.openOutputStream(target.uri, "w")?.use { out ->
                FileInputStream(src).use { it.copyTo(out) }
            } ?: return@runCatching WriteResult(WriteOutcome.FAILED)
            // Le flux est refermé : le fichier existe, sa date peut être posée.
            WriteResult(WriteOutcome.WRITTEN, sink?.date(target.uri.toString(), date))
        }.getOrDefault(WriteResult(WriteOutcome.FAILED))

    private fun writeBytes(
        context: Context,
        dir: DocumentFile,
        name: String,
        mime: String,
        bytes: ByteArray,
        alwaysRewrite: Boolean = false,
        index: ExportDirIndex? = null,
        stats: ExportStats? = null,
    ): WriteOutcome =
        runCatching {
            val existing = if (index != null) index.childFile(dir, name) else existingFile(dir, name, stats)
            if (shouldSkipWrite(existing?.length(), bytes.size.toLong(), alwaysRewrite)) return@runCatching WriteOutcome.UNCHANGED
            existing?.delete()
            index?.remove(dir, name)
            val target = dir.createFile(mime, name) ?: return@runCatching WriteOutcome.FAILED
            index?.put(dir, target)
            context.contentResolver.openOutputStream(target.uri, "w")?.use { it.write(bytes) }
                ?: return@runCatching WriteOutcome.FAILED
            WriteOutcome.WRITTEN
        }.getOrDefault(WriteOutcome.FAILED)

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "pdf" -> "application/pdf"
        "json" -> "application/json"
        "txt" -> "text/plain"
        "html" -> "text/html"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        else -> "application/octet-stream"
    }

    // ---------- PDF fiche ----------

    /** Contexte de rendu d'une fiche : un groupe exporté (chemin, captures validées, notes). */
    private data class GroupExport(
        val path: String,
        val captures: List<File>,
        val notes: String? = null,
        val id: String? = null,
    )

    @SuppressLint("Recycle")
    private fun buildFichePdf(context: Context, groups: List<GroupExport>): ByteArray? {
        val doc = android.graphics.pdf.PdfDocument()
        val pageW = PdfKit.PAGE_W; val pageH = PdfKit.PAGE_H; val margin = PdfKit.MARGIN
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; isFakeBoldText = true; color = Color.rgb(24, 28, 38) }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f; color = Color.rgb(110, 118, 135) }
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12.5f; isFakeBoldText = true; color = Color.rgb(24, 28, 38) }
        val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = Color.rgb(70, 76, 92) }
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 229, 255); strokeWidth = 2f }
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = Color.rgb(205, 212, 224) }

        var pageNum = 0
        var page: android.graphics.pdf.PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun newPage(): Canvas {
            pageNum += 1
            page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            return page!!.canvas
        }
        fun finishPage() {
            page?.let { doc.finishPage(it) }; page = null
        }
        fun ensure(space: Float): Canvas {
            if (canvas == null || y + space > pageH - 36f) {
                finishPage(); canvas = newPage(); y = 48f
            }
            return canvas!!
        }

        // Page 1 : en-tête
        canvas = newPage(); y = 56f
        canvas!!.drawText("Fiche captures", margin, y, titlePaint); y += 18f
        canvas!!.drawText(
            "Générée le " + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(java.util.Date()) +
                " — ${groups.size} groupe(s) · ${groups.sumOf { it.captures.size }} capture(s) validée(s)",
            margin, y, subPaint
        ); y += 6f
        canvas!!.drawRect(margin, y, pageW - margin, y + 2.5f, rulePaint); y += 22f

        val thumbW = 150f; val thumbH = 110f; val gap = 14f; val capH = 12f
        val cols = ((pageW - 2 * margin + gap) / (thumbW + gap)).toInt().coerceAtLeast(1)
        // recadrages EFFECTIFS (NDF 7b : `#crop` manuel sinon quad `#quad`), proportions sur
        // l'image après rotation, lus une seule fois pour tout le document
        val crops = OcrSelectionStore.loadAllEffectiveCrops(context)
        // notes dynamiques des captures, lues une seule fois pour tout le document
        val notesCaptures = runCatching { CaptureNotes.loadAll(context) }.getOrDefault(emptyMap())

        for (g in groups) {
            // en-tête de groupe
            ensure(60f)
            canvas!!.drawText(g.path, margin, y, headPaint); y += 4f
            canvas!!.drawRect(margin, y, margin + 160f, y + 1.6f, rulePaint); y += 14f
            val count = "${g.captures.size} capture(s) validée(s)"
            canvas!!.drawText(count, margin, y, subPaint); y += 10f
            g.notes?.let { notes ->
                // encadré notes du groupe (même esprit que la fiche de partage)
                val notesPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f; color = Color.rgb(70, 76, 92) }
                val lines = PdfKit.wrapText(notesPaint, notes, pageW - 2 * margin - 20f)
                val boxH = lines.size * 13f + 14f
                ensure(boxH + 4f)
                val boxTop = y
                canvas!!.drawRoundRect(android.graphics.RectF(margin, boxTop, pageW - margin, boxTop + boxH), 6f, 6f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(242, 244, 248) })
                canvas!!.drawRect(margin, boxTop + 4f, margin + 3f, boxTop + boxH - 4f, rulePaint)
                var ny = boxTop + 15f
                for (line in lines) { canvas!!.drawText(line, margin + 10f, ny, notesPaint); ny += 13f }
                y = boxTop + boxH + 8f
            }

            var col = 0; var rowTop = y
            for (file in g.captures) {
                if (col == 0) { ensure(thumbH + capH + 14f); rowTop = y }
                val x = margin + col * (thumbW + gap)
                val bmp = loadPdfBitmap(context, file, 400, crops[file.name])
                if (bmp != null) {
                    val scale = minOf(thumbW / bmp.width, thumbH / bmp.height)
                    val w = bmp.width * scale; val h = bmp.height * scale
                    val dst = RectF(x, rowTop, x + w, rowTop + h)
                    canvas!!.drawBitmap(bmp, null, dst, null)
                    canvas!!.drawRect(dst, boxPaint)
                    bmp.recycle()
                }
                val caption = file.name.take(28)
                canvas!!.drawText(caption, x, rowTop + thumbH + capH, captionPaint)
                col += 1
                if (col >= cols) { col = 0; y = rowTop + thumbH + capH + 14f }
            }
            if (col != 0) y = rowTop + thumbH + capH + 14f
            // Notes dynamiques des captures du groupe : elles font partie de l'export.
            val notesGroupe = g.captures.mapNotNull { f ->
                NotesCapture.texte(notesCaptures[f.name].orEmpty())
                    ?.lines()?.joinToString(" · ")
                    ?.let { f.name to it }
            }
            if (notesGroupe.isNotEmpty()) {
                val notesPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.rgb(70, 76, 92) }
                for ((nom, note) in notesGroupe) {
                    val ligne = "Note — ${nom.take(28)} : $note"
                    val lines = PdfKit.wrapText(notesPaint, ligne, pageW - 2 * margin - 10f)
                    ensure(lines.size * 12f + 4f)
                    for (l in lines) { canvas!!.drawText(l, margin + 6f, y + 9f, notesPaint); y += 12f }
                }
                y += 4f
            }
            y += 8f
        }
        if (groups.isEmpty()) {
            ensure(30f)
            canvas!!.drawText("Aucune capture validée pour l'instant.", margin, y, subPaint)
        }
        finishPage()

        val out = java.io.ByteArrayOutputStream()
        doc.writeTo(out); doc.close()
        return out.toByteArray()
    }
}

/**
 * Index des enfants d'un dossier SAF pour UN export — la correction du coût dominant mesuré.
 *
 * Pourquoi : sur le S22, un `DocumentFile.listFiles()` coûte ~170 ms (le provider est
 * re-interrogé pour chaque enfant quand on demande `name`/`isDirectory`), et l'export en faisait
 * un PAR FICHIER écrit (`existingFile`) plus un par niveau de dossier : 1446 appels = 250 s sur
 * 337 s. L'index liste chaque dossier UNE fois (54 dossiers) et sert ensuite les noms depuis la
 * carte mémoire — les 1446 appels deviennent 54.
 *
 * Exactitude : toute création ou suppression passe par [put]/[remove], donc jamais de vue
 * périmée à l'intérieur d'un export. L'index vit le temps d'un export seulement : au run suivant
 * l'état distant est relu, et c'est lui la source de vérité (reprise incrémentale).
 * Aucune comparaison de contenu : la règle « même nom + même taille ⇒ on saute » ne change pas.
 */
internal class ExportDirIndex(private val stats: ExportStats? = null) {

    private val dirs = HashMap<String, LinkedHashMap<String, DocumentFile>>()

    private fun key(dir: DocumentFile): String? = runCatching { dir.uri.toString() }.getOrNull()

    @Synchronized
    private fun listing(dir: DocumentFile): LinkedHashMap<String, DocumentFile>? {
        val k = key(dir) ?: return null
        dirs[k]?.let { return it }
        val started = System.nanoTime()
        val map = LinkedHashMap<String, DocumentFile>()
        runCatching { dir.listFiles() }.getOrDefault(emptyArray()).forEach { child ->
            val name = runCatching { child.name }.getOrNull()
            if (name != null) map[name] = child
        }
        stats?.listCount(ExportPerf.elapsedMs(started))
        dirs[k] = map
        return map
    }

    /** Fichier de ce nom (non récursif), ou `null` s'il n'existe pas. */
    @Synchronized
    fun childFile(dir: DocumentFile, name: String): DocumentFile? {
        val child = listing(dir)?.get(name) ?: return null
        return if (runCatching { child.isDirectory }.getOrDefault(false)) null else child
    }

    /** Sous-dossier de ce nom, ou `null`. */
    @Synchronized
    fun childDir(dir: DocumentFile, name: String): DocumentFile? {
        val child = listing(dir)?.get(name) ?: return null
        return if (runCatching { child.isDirectory }.getOrDefault(true)) child else null
    }

    /**
     * Enregistre un enfant qu'on vient de créer. Ne touche JAMAIS à un dossier non encore listé
     * (on ne fabrique pas une vue partielle qui ferait passer les fichiers existants pour absents).
     */
    @Synchronized
    fun put(dir: DocumentFile, child: DocumentFile) {
        val k = key(dir) ?: return
        val map = dirs[k] ?: return
        val name = runCatching { child.name }.getOrNull() ?: return
        map[name] = child
    }

    /** Retire un enfant qu'on vient de supprimer (écrasement). */
    @Synchronized
    fun remove(dir: DocumentFile, name: String) {
        val k = key(dir) ?: return
        dirs[k]?.remove(name)
    }
}
