package com.ric.scantoutv5

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.ric.scantoutv5.receipt.NotesCapture
import java.io.File
import java.io.FileInputStream

/**
 * Export local — la synchro interne de Scantout vers le dossier choisi par Ric (SAF,
 * `Settings.publishFolderUri`).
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
    fun exportGroupTree(
        context: Context,
        groupId: String,
        cancel: ExportCancelToken = ExportCancelToken(),
        onProgress: ((Int, Int, String) -> Unit)? = null,
    ): Result {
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
        var done = 0
        val total = exportPlanWeight(plan)
        val r = writeGroup(context, root, plan, cancel) {
            done++
            onProgress?.invoke(done, total, plan.name)
        }
        if (r is Result.Ok) onProgress?.invoke(total, total, "Terminé")
        return r
    }

    /**
     * « Synchroniser tous les groupes » : la MÊME arborescence que la fiche de groupe, mais pour
     * tous les groupes d'un coup, sous le dossier choisi. La structure des groupes et sous-groupes
     * est déjà dedans, chaque groupe avec sa fiche PDF — et chaque groupe sans capture y a son
     * dossier vide (un groupe = un dossier, même vide).
     */
    fun exportAllTree(
        context: Context,
        cancel: ExportCancelToken = ExportCancelToken(),
        onProgress: ((Int, Int, String) -> Unit)? = null,
    ): Result {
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
        var done = 0
        var written = 0
        var unchanged = 0
        var failed = 0
        var pages = 0
        var groups = 0
        var dating = ExportDating.Dating(datingMode(context))
        for (plan in plans) {
            if (cancel.isCancelled) return Result.Cancelled(written, unchanged, failed, groups, dating)
            val r = writeGroup(context, root, plan, cancel) {
                done++
                onProgress?.invoke(done, total, plan.name)
            }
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
                    return Result.Cancelled(written + r.filesCopied, unchanged + r.unchanged, failed + r.failed, groups,
                        dating.plus(r.dating))
                is Result.NeedFolder -> return Result.NeedFolder
                is Result.Error -> return r
            }
        }
        onProgress?.invoke(total, total, "Terminé")
        return Result.Ok(
            filesCopied = written,
            groups = groups,
            validated = pages,
            unchanged = unchanged,
            failed = failed,
            dating = dating,
        )
    }

    /**
     * Écrit UN groupe dans son dossier : images (original + `_c`), `.txt` OCR, HTML de synthèse et
     * fiche PDF. Aucune suppression : seuls les fichiers de même nom sont remplacés.
     *
     * Groupe sans capture : le dossier est créé puis on s'arrête — aucun PDF ni HTML vide inventé.
     */
    private fun writeGroup(
        context: Context,
        root: DocumentFile,
        plan: ExportGroupPlan,
        cancel: ExportCancelToken,
        emit: () -> Unit,
    ): Result {
        val mode = datingMode(context)
        val sink = ExportDatingSink(mode)
        var tally = ExportDating.Tally()
        val dir = ensureDir(root, plan.crumbs)
            ?: return Result.Error("Création du dossier « ${plan.name} » impossible")
        if (plan.isEmpty) {
            emit()
            return Result.Ok(filesCopied = 0, groups = 1, validated = 0, dating = ExportDating.Dating(mode))
        }
        val texts = OcrSelectionStore.allTexts(context)
        val originals = CapturesStore.scansDir(context)
        val optDir = CapturesStore.optDir(context)
        val staging = File(context.cacheDir, "export_stage").apply { deleteRecursively(); mkdirs() }
        // Date de prise de vue de chaque capture, calculée UNE fois : EXIF d'abord, mtime source
        // ensuite (`CapturesStore.exifTime`, mis en cache), `null` si aucune — jamais inventée.
        // Elle sert aux DEUX fichiers déposés pour cette capture : l'original et sa version `_c`
        // (une version compressée n'a pas d'EXIF propre : sa date de prise est celle de la capture).
        val captureDates = plan.pages.associateWith { captureDateFor(File(originals, it)) }
        val dateByCopy = HashMap<String, Long?>(plan.pages.size * 2)
        for ((page, t) in captureDates) {
            dateByCopy[PublishShare.flatName(page)] = t
            dateByCopy[PublishShare.flatName(PublishShare.compressedName(page))] = t
        }
        var written = 0
        var unchanged = 0
        var failed = 0
        var fallback = 0

        fun account(outcome: WriteOutcome, datingOutcome: ExportDating.Outcome? = null) {
            when (outcome) {
                WriteOutcome.WRITTEN -> written++
                WriteOutcome.UNCHANGED -> unchanged++
                WriteOutcome.FAILED -> failed++
            }
            if (datingOutcome != null) tally = tally.with(datingOutcome)
            emit()
        }

        try {
            val copies = PublishShare.stageCaptures(plan.pages, originals, optDir, staging)
            fallback = plan.pages.count { p -> !File(optDir, p).isFile && File(originals, p).isFile }
            for (copy in copies) {
                if (cancel.isCancelled) return Result.Cancelled(written, unchanged, failed, groups = 0, dating = ExportDating.Dating(mode, tally))
                // Seules les IMAGES sont datées ; les documents générés gardent la date de l'export.
                if (PublishShare.isImage(copy.name)) {
                    val r = writeFile(context, dir, copy.name, copy, dateByCopy[copy.name], sink)
                    account(r.outcome, r.dating)
                } else {
                    account(writeFile(context, dir, copy.name, copy).outcome)
                }
            }
            // Le texte OCR de chaque capture, même nom que l'image (une capture sans OCR n'écrit rien).
            for (page in plan.pages) {
                if (cancel.isCancelled) return Result.Cancelled(written, unchanged, failed, groups = 0, dating = ExportDating.Dating(mode, tally))
                val txt = texts[page]?.trim()
                if (txt.isNullOrEmpty()) continue
                val stem = page.substringBeforeLast('.', page)
                account(writeBytes(context, dir, "$stem.txt", "text/plain", txt.toByteArray()))
            }
            // La synthèse du groupe, celle que produit l'app — horodatée (« Généré le … »).
            if (cancel.isCancelled) return Result.Cancelled(written, unchanged, failed, groups = 0, dating = ExportDating.Dating(mode, tally))
            val html = buildShareHtml(context, plan.pages.map { File(originals, it) }, plan.name)
            if (html != null && html.isFile) {
                // Horodaté à chaque génération : toujours réécrit (même taille, date différente).
                account(writeBytes(context, dir, html.name, "text/html", html.readBytes(), alwaysRewrite = true))
            }
            // La fiche PDF du groupe (captures validées uniquement : sans OCR, pas de fiche).
            val validated = validatedPages(plan.pages, texts)
            if (validated.isNotEmpty()) {
                if (cancel.isCancelled) return Result.Cancelled(written, unchanged, failed, groups = 0, dating = ExportDating.Dating(mode, tally))
                val fiche = buildFichePdf(
                    context,
                    listOf(GroupExport(plan.crumbs.joinToString("/"), validated.map { File(originals, it) }, plan.notes, plan.id)),
                )
                if (fiche != null) {
                    val pdfName = PublishShare.fileName(plan.crumbs)
                    // Fiche regénérée (elle porte « Générée le … ») : toujours réécrite.
                    account(writeBytes(context, dir, pdfName, "application/pdf", fiche, alwaysRewrite = true))
                }
            }
        } finally {
            runCatching { staging.deleteRecursively() }
        }
        return Result.Ok(
            filesCopied = written,
            groups = 1,
            validated = plan.pages.size,
            originalsFallback = fallback,
            unchanged = unchanged,
            failed = failed,
            dating = ExportDating.Dating(mode, tally),
        )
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
    internal fun fichePdfForGroup(context: Context, groupId: String): FichePdf? {
        val plan = planGroups(context).firstOrNull { it.id == groupId } ?: return null
        val texts = OcrSelectionStore.allTexts(context)
        val originals = CapturesStore.scansDir(context)
        val validated = validatedPages(plan.pages, texts).map { File(originals, it) }.filter { it.isFile }
        if (validated.isEmpty()) return null
        val path = plan.crumbs.joinToString("/")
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

    /** Crée (si besoin) l'arborescence de segments sous root. */
    private fun ensureDir(root: DocumentFile, segments: List<String>): DocumentFile? {
        var current = root
        for (raw in segments) {
            val name = sanitizeSegment(raw)
            val existing = current.listFiles().firstOrNull { it.isDirectory && it.name == name }
            current = existing ?: current.createDirectory(name) ?: return null
        }
        return current
    }

    /** Résultat d'une écriture de fichier dans le dossier cible. */
    private enum class WriteOutcome { WRITTEN, UNCHANGED, FAILED }

    /** Écriture + issue du datage (null quand le fichier n'est pas une image à dater). */
    private data class WriteResult(val outcome: WriteOutcome, val dating: ExportDating.Outcome? = null)

    /** Fichier existant de ce nom (non récursif), ou null. */
    private fun existingFile(dir: DocumentFile, name: String): DocumentFile? =
        runCatching { dir.listFiles().firstOrNull { !it.isDirectory && it.name == name } }.getOrNull()

    /**
     * Écrit/écrase un fichier dans dir. Un fichier déjà à jour (même nom, même taille) est
     * laissé tel quel : c'est la reprise simple — seules les différences sont réécrites.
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
    ): WriteResult =
        runCatching {
            val safe = sanitizeSegment(name)
            val existing = existingFile(dir, safe)
            if (shouldSkipWrite(existing?.length(), src.length())) {
                return@runCatching WriteResult(WriteOutcome.UNCHANGED, sink?.date(existing?.uri?.toString(), date))
            }
            // supprime l'existant (écrasement)
            existing?.delete()
            val mime = mimeOf(safe)
            val target = dir.createFile(mime, safe) ?: return@runCatching WriteResult(WriteOutcome.FAILED)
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
    ): WriteOutcome =
        runCatching {
            val existing = existingFile(dir, name)
            if (shouldSkipWrite(existing?.length(), bytes.size.toLong(), alwaysRewrite)) return@runCatching WriteOutcome.UNCHANGED
            existing?.delete()
            val target = dir.createFile(mime, name) ?: return@runCatching WriteOutcome.FAILED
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
