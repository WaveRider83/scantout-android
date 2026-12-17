package com.ric.scantoutv5

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.ric.scantoutv5.receipt.NotesCapture
import java.io.File
import java.io.FileInputStream

/** État partagé de la sauvegarde OneDrive (survit à la navigation ; process-death non couvert). */
object OneDriveBackupState {
    val inFlight = androidx.compose.runtime.mutableStateOf(false)
    val progress = androidx.compose.runtime.mutableFloatStateOf(-1f)
    val label = androidx.compose.runtime.mutableStateOf("")
    val cancelRequested = androidx.compose.runtime.mutableStateOf(false)
}

/**
 * Sauvegarde OneDrive (SAF) : copie de filesDir vers <dossier choisi>/scantout_backup/
 * (écrasement à chaque envoi). Captures : la version optimisée (scans_opt/) est envoyée à la
 * place de l'original ; si aucun dérivé n'existe, l'original est envoyé et comptabilisé
 * (originalsFallback). scans_opt/ n'est jamais copié tel quel. Plus Fiche_captures.pdf à la racine
 * (captures validées uniquement). Déclenchement manuel ou auto à l'ouverture (réglage).
 */
object ExportOneDrive {

    private const val BACKUP_DIR = "scantout_backup"
    private const val PDF_NAME = "Fiche_captures.pdf"

    sealed class Result {
        /** Aucun dossier configuré (ou permission perdue) : il faut (re)lancer le picker. */
        object NeedFolder : Result()
        object Cancelled : Result()
        data class Ok(val filesCopied: Int, val groups: Int, val validated: Int, val originalsFallback: Int = 0, val skipped: Int = 0, val deleted: Int = 0) : Result()
        data class Error(val message: String) : Result()
    }

    // ---------- Dossier ----------

    /**
     * Dossier cible de l'export : la MÊME résolution que l'écran « Dossier de publication »
     * (`Settings.publishTargetUri`), qui fait gagner `publish_folder_uri` et ne retombe sur
     * l'ancienne clé `onedrive_tree_uri` que pour les installations existantes.
     * Relire `oneDriveTreeUri` ici rendait l'écran C9 inerte (revue C9).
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

    // ---------- Export ----------

    @SuppressLint("Recycle")
    fun export(context: Context, onProgress: ((done: Int, total: Int, phase: String) -> Unit)? = null): Result {
        val treeUri = configuredTree(context) ?: return Result.NeedFolder
        val root = try {
            DocumentFile.fromTreeUri(context, treeUri)
        } catch (_: Exception) { null }
            ?: return Result.Error("Dossier OneDrive inaccessible — resélectionne-le")
        if (!root.canWrite()) return Result.Error("Accès en écriture refusé sur ce dossier")

        var copied = 0

        // 1) Miroir de filesDir -> <root>/scantout_backup/
        //    - scans/ : version optimisée (scans_opt/) si elle existe, sinon l'original
        //    - scans_opt/ : jamais copié tel quel (évite les doublons)
        val backupDir = ensureDir(root, listOf(BACKUP_DIR))
            ?: return Result.Error("Impossible de créer $BACKUP_DIR")
        // Miroir incrémental : indexe le distant (nom+taille), saute l'identique, copie/écrase le reste,
        // supprime le surnuméraire (vrai miroir). Annulable proprement entre deux fichiers.
        fun indexDir(dir: DocumentFile, prefix: String): MutableMap<String, DocumentFile> {
            val out = mutableMapOf<String, DocumentFile>()
            for (f in dir.listFiles()) {
                val p = if (prefix.isEmpty()) (f.name ?: "") else "$prefix/${f.name}"
                if (f.isDirectory) out.putAll(indexDir(f, p)) else out[p] = f
            }
            return out
        }
        val remote = indexDir(backupDir, "")

        val base = context.filesDir
        val optDirPath = CapturesStore.optDir(context).absolutePath
        val scansDirPath = CapturesStore.scansDir(context).absolutePath
        var originalsFallback = 0
        OneDriveBackupState.cancelRequested.value = false
        val toCopy = base.walkTopDown().filter { it.isFile && !it.absolutePath.startsWith(optDirPath) && it.name != ".onedrive_fiche_fp" }.toList()
        val desired = HashSet<String>()
        for (f in toCopy) {
            val segs = f.relativeTo(base).path.split(File.separatorChar).map { sanitizeSegment(it) }
            desired.add(segs.joinToString("/"))
        }
        // Suppression du surnuméraire distant (sauf si annulé ensuite : on n'arrive ici que si tout est copié)
        val stale = remote.keys - desired
        var deleted = 0

        val total = toCopy.size
        var done = 0
        var skipped = 0
        onProgress?.invoke(0, total, "Copie")
        for (f in toCopy) {
            if (OneDriveBackupState.cancelRequested.value) return Result.Cancelled
            var src = f
            if (f.absolutePath.startsWith(scansDirPath)) {
                val opt = CapturesStore.optFile(context, f)
                if (opt.exists()) src = opt else originalsFallback++
            }
            val rel = f.relativeTo(base).path.split(File.separatorChar)
            val key = rel.joinToString("/") { sanitizeSegment(it) }
            val remoteFile = remote[key]
            if (remoteFile != null && remoteFile.length() == src.length()) {
                skipped++
                done++
                onProgress?.invoke(done, total, "Copie")
                continue
            }
            val dir = ensureDir(backupDir, rel.dropLast(1)) ?: return Result.Error("Dossier illisible : ${rel.dropLast(1).joinToString("/")}")
            if (writeFile(context, dir, rel.last(), src)) copied++ else return Result.Error("Échec copie : ${f.name}")
            done++
            onProgress?.invoke(done, total, "Copie")
        }
        if (OneDriveBackupState.cancelRequested.value) return Result.Cancelled
        for (key in stale) { runCatching { remote[key]?.delete() }; deleted++ }
        if (OneDriveBackupState.cancelRequested.value) return Result.Cancelled
        onProgress?.invoke(total, total, "Fiche PDF…")

        // 2) Fiche(s) PDF (captures validées uniquement) — régénérée seulement si le contenu a changé
        val validatedByGroup = validatedGroups(context)
        val fingerprint = ficheFingerprint(context, validatedByGroup)
        val fpFile = File(context.filesDir, ".onedrive_fiche_fp")
        val remoteHasPdf = root.listFiles().any { !it.isDirectory && (it.name?.endsWith(".pdf", true) == true) }
        val pdfFresh = fpFile.exists() && fpFile.readText() == fingerprint && remoteHasPdf
        if (pdfFresh) {
            onProgress?.invoke(total, total, "Fiche PDF inchangée")
        } else if (validatedByGroup.size > 1) {
            root.listFiles().filter { !it.isDirectory && it.name == PDF_NAME }.forEach { it.delete() }
            for (g in validatedByGroup) {
                val bytes = buildFichePdf(context, listOf(g)) ?: continue
                val name = sanitizeSegment(g.path.replace('/', '_')) + ".pdf"
                if (!writeBytes(context, root, name, "application/pdf", bytes))
                    return Result.Error("Écriture PDF ${g.path} impossible")
            }
        } else {
            val pdfBytes = buildFichePdf(context, validatedByGroup)
            if (pdfBytes != null) {
                val ok = writeBytes(context, root, PDF_NAME, "application/pdf", pdfBytes)
                if (!ok) return Result.Error("Écriture de la fiche PDF impossible")
            }
        }
        if (validatedByGroup.isNotEmpty()) runCatching { fpFile.writeText(fingerprint) }

        return Result.Ok(
            filesCopied = copied,
            groups = validatedByGroup.size,
            validated = validatedByGroup.sumOf { it.captures.size },
            originalsFallback = originalsFallback,
            skipped = skipped,
            deleted = deleted
        )
    }

    /**
     * C15 — « Synchro du groupe » : un appui, un dossier de groupe.
     *
     * Écrit sous le dossier choisi par Ric l'arborescence exacte du groupe (tous ses ancêtres,
     * comme l'Explorateur) et y dépose : chaque image originale, sa version compressée `_c`,
     * le `.txt` OCR de chaque capture et le HTML de synthèse du groupe.
     *
     * Rien n'est supprimé. Un fichier de même nom est remplacé (c'est la mise à jour), tout le
     * reste du dossier est laissé intact — aucune propagation de suppression, jamais.
     */
    fun exportGroupTree(
        context: Context,
        groupId: String,
        onProgress: ((Int, Int, String) -> Unit)? = null,
    ): Result {
        val uriString = Settings.publishFolderUri(context) ?: return Result.NeedFolder
        val root = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(uriString)) }.getOrNull()
            ?: return Result.NeedFolder
        if (!root.isDirectory || !root.canWrite()) return Result.NeedFolder

        val groups = GroupsStore.list(context)
        val crumbs = PublishShare.breadcrumb(PublishToCloud.refs(groups), groupId)
        if (crumbs.isEmpty()) return Result.Error("Groupe introuvable")
        val groupName = crumbs.last()
        val pages = groups.firstOrNull { it.id == groupId }?.pages.orEmpty()
        if (pages.isEmpty()) return Result.Error("Ce groupe ne contient aucune capture")

        val dir = ensureDir(root, crumbs) ?: return Result.Error("Création du dossier « $groupName » impossible")

        val total = pages.size * 2 + 2
        var done = 0
        var copied = 0
        var fallback = 0
        var skipped = 0

        val originals = CapturesStore.scansDir(context)
        val staging = File(context.cacheDir, "tree_stage").apply { deleteRecursively(); mkdirs() }
        val copies = PublishShare.stageCaptures(pages, originals, CapturesStore.optDir(context), staging)
        try {
            for (copy in copies) {
                val isCompressed = PublishShare.isCompressed(copy.name)
                if (writeFile(context, dir, copy.name, copy)) {
                    copied++
                    if (!isCompressed) fallback += 0
                } else skipped++
                onProgress?.invoke(++done, total, copy.name)
            }
            // Le texte OCR de chaque capture, même nom que l'image.
            for (page in pages) {
                val txt = runCatching { OcrSelectionStore.textOf(context, page) }.getOrNull()?.trim()
                if (txt.isNullOrEmpty()) continue
                val stem = page.substringBeforeLast('.', page)
                if (writeBytes(context, dir, "$stem.txt", "text/plain", txt.toByteArray())) copied++ else skipped++
                onProgress?.invoke(++done, total, "$stem.txt")
            }
            // La synthèse du groupe, celle que produit l'app.
            val html = buildShareHtml(context, pages.map { File(originals, it) }, groupName)
            if (html != null && html.isFile) {
                if (writeBytes(context, dir, html.name, "text/html", html.readBytes())) copied++ else skipped++
            }
            onProgress?.invoke(total, total, "Terminé")
        } finally {
            runCatching { staging.deleteRecursively() }
        }

        return Result.Ok(
            filesCopied = copied,
            groups = 1,
            validated = pages.size,
            originalsFallback = fallback,
            skipped = skipped,
            deleted = 0,
        )
    }

    /**
     * « Tout synchroniser » : écrit la MÊME arborescence que la fiche de groupe, mais pour tous
     * les groupes d'un coup, sous le dossier choisi. Un seul dossier local à copier ensuite —
     * la structure des groupes et sous-groupes est déjà dedans.
     */
    fun exportAllTree(
        context: Context,
        onProgress: ((Int, Int, String) -> Unit)? = null,
    ): Result {
        val groups = GroupsStore.list(context)
        if (groups.isEmpty()) return Result.Error("Aucun groupe")
        var copied = 0
        var skipped = 0
        var pages = 0
        var done = 0
        for (g in groups) {
            val r = exportGroupTree(context, g.id) { d, _, label ->
                onProgress?.invoke(done + d, groups.size * 40, label)
            }
            when (r) {
                is Result.Ok -> {
                    copied += r.filesCopied
                    skipped += r.skipped
                    pages += r.validated
                }
                is Result.NeedFolder -> return Result.NeedFolder
                is Result.Error -> if (r.message.contains("aucune capture")) Unit else return r
                else -> Unit
            }
            done += 40
            onProgress?.invoke(done, groups.size * 40, g.name)
        }
        return Result.Ok(filesCopied = copied, groups = groups.size, validated = pages, skipped = skipped, deleted = 0)
    }

    /** Empreinte du contenu de la fiche (structure groupes + notes + captures validées + textes OCR). */
    private fun ficheFingerprint(context: Context, groups: List<GroupExport>): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        fun upd(s: String) = md.update(s.toByteArray())
        // Notes dynamiques des captures : lues une seule fois (elles font partie du contenu exporté).
        val notes = runCatching { CaptureNotes.loadAll(context) }.getOrDefault(emptyMap())
        for (g in groups) {
            upd("G:${g.path}|${g.notes ?: ""}\n")
            for (cap in g.captures) {
                upd("C:${cap.name}|${cap.length()}|${cap.lastModified()}\n")
                md.update((OcrSelectionStore.loadText(context, cap.name) ?: "").toByteArray())
                // Une note modifiée doit déclencher une nouvelle sauvegarde : elle est du contenu.
                md.update((NotesCapture.texte(notes[cap.name].orEmpty()) ?: "").toByteArray())
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Arbre des groupes (DFS depuis la racine) avec captures validées par groupe. */
    private data class GroupExport(
        val path: String,
        val captures: List<File>,
        val notes: String? = null,
        val id: String? = null,
    )

    /** Fiche PDF en mémoire + le groupe dont elle vient (identifiant et fil d'Ariane). */
    internal data class FichePdf(val groupId: String?, val path: String, val bytes: ByteArray)

    /**
     * C14/C15 — fiches PDF telles que l'export les écrit : UNE fiche par groupe validé, nommée
     * comme le dossier de son groupe (même repli ASCII, même borne), donc préfixée du groupe.
     *
     * Servait C14 au partage (dépôt dans `filesDir/publish/`) ; sert C15 à découper le lot par
     * groupe. Le nom ne dépend plus du NOMBRE de groupes (avant : `Fiche_captures.pdf` quand il
     * n'y en avait qu'un) : c'est cette dépendance qui faisait changer le nom d'un envoi à l'autre
     * et empilait les doublons côté OneDrive.
     *
     * Une liste vide signifie « aucune capture validée » : on n'invente pas de fiche.
     */
    internal fun fichePdfs(context: Context): List<FichePdf> =
        validatedGroups(context).mapNotNull { g ->
            buildFichePdf(context, listOf(g))?.let { bytes ->
                FichePdf(g.id, g.path, bytes)
            }
        }

    /** Fiche PDF d'UN groupe (et de lui seul) — support du lot « groupe courant ». */
    internal fun fichePdfFor(context: Context, groupId: String?): FichePdf? {
        if (groupId == null) return null
        val g = validatedGroups(context).firstOrNull { it.id == groupId } ?: return null
        val bytes = buildFichePdf(context, listOf(g)) ?: return null
        return FichePdf(g.id, g.path, bytes)
    }

    private fun validatedGroups(context: Context): List<GroupExport> {
        val groups = GroupsStore.list(context)
        val byParent = groups.groupBy { it.parentId }
        val scans = CapturesStore.scansDir(context)
        val out = mutableListOf<GroupExport>()
        fun walk(parentId: String?, prefix: String) {
            (byParent[parentId] ?: emptyList()).sortedBy { it.createdAt }.forEach { g ->
                val path = if (prefix.isEmpty()) g.name else "$prefix/${g.name}"
                val caps = g.pages
                    .filter { file -> OcrSelectionStore.loadText(context, file) != null }
                    .map { File(scans, it) }
                    .filter { it.isFile }
                val notes = g.notes.trim().takeIf { it.isNotBlank() }
                if (caps.isNotEmpty()) out += GroupExport(path, caps, notes, g.id)
                walk(g.id, path)
            }
        }
        walk(null, "")
        // Captures validées hors groupe : regroupées dans "_Hors groupe"
        val grouped = groups.flatMap { it.pages }.toSet()
        val allScans = scans.listFiles { f -> f.isFile && f.extension.equals("jpg", true) }?.toList().orEmpty()
        val orphan = allScans.filter { it.name !in grouped && OcrSelectionStore.loadText(context, it.name) != null }
        if (orphan.isNotEmpty()) out += GroupExport("_Hors groupe", orphan.sortedBy { it.name })
        return out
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

    /** Écrit/écrase un fichier dans dir. @return true si OK */
    private fun writeFile(context: Context, dir: DocumentFile, name: String, src: File): Boolean =
        runCatching {
            val safe = sanitizeSegment(name)
            // supprime l'existant (écrasement)
            dir.listFiles().filter { !it.isDirectory && it.name == safe }.forEach { it.delete() }
            val mime = mimeOf(safe)
            val target = dir.createFile(mime, safe) ?: return false
            context.contentResolver.openOutputStream(target.uri, "w")?.use { out ->
                FileInputStream(src).use { it.copyTo(out) }
            } ?: return false
            true
        }.getOrDefault(false)

    private fun writeBytes(context: Context, dir: DocumentFile, name: String, mime: String, bytes: ByteArray): Boolean =
        runCatching {
            dir.listFiles().filter { !it.isDirectory && it.name == name }.forEach { it.delete() }
            val target = dir.createFile(mime, name) ?: return false
            context.contentResolver.openOutputStream(target.uri, "w")?.use { it.write(bytes) } ?: return false
            true
        }.getOrDefault(false)

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "pdf" -> "application/pdf"
        "json" -> "application/json"
        "txt" -> "text/plain"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        else -> "application/octet-stream"
    }

    // ---------- PDF fiche ----------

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
