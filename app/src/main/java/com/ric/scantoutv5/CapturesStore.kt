package com.ric.scantoutv5

import android.content.Context
import android.graphics.BitmapFactory
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Stockage simple des captures : fichiers JPEG dans filesDir/scans/. */
object CapturesStore {
    fun scansDir(context: Context): File =
        File(context.filesDir, "scans").apply { mkdirs() }

    fun newCaptureFile(context: Context): File {
        val stamp = SimpleDateFormat("yyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return File(scansDir(context), "scan_$stamp.jpg")
    }

    /** Décode en appliquant l'orientation EXIF, en bornant la taille (maxDim px). */
    fun decodeBitmap(file: File, maxDim: Int = 1600): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / sample > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return try {
            val exif = androidx.exifinterface.media.ExifInterface(file.absolutePath)
            val matrix = android.graphics.Matrix()
            when (exif.getAttributeInt(
                androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
            )) {
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                else -> return raw
            }
            android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        } catch (e: Exception) {
            raw
        }
    }

    private val exifTimeCache = java.util.concurrent.ConcurrentHashMap<String, Long>() // -1 = pas d'EXIF

    /** Date de prise selon l'EXIF (DateTimeOriginal, sinon DateTimeDigitized, sinon DateTime), ou null. Mise en cache par (chemin + mtime). */
    fun exifTime(file: File): Long? {
        val key = file.path + ":" + file.lastModified()
        val v = exifTimeCache.getOrPut(key) {
            try {
                val exif = androidx.exifinterface.media.ExifInterface(file.absolutePath)
                val s = exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_DIGITIZED)
                    ?: exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME)
                if (s.isNullOrBlank()) -1L
                else SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s.trim())?.time ?: -1L
            } catch (e: Exception) {
                -1L
            }
        }
        return if (v == -1L) null else v
    }

    // Cache mémoire (clé path+mtime) : l'EXIF ne change pas pour une capture donnée,
    // évite de relire chaque fichier à chaque ouverture de fiche groupe.
    private val photoTimeCache = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Date d'affichage/tri : EXIF si présent, sinon lastModified. */
    fun photoTime(file: File): Long {
        val key = "${file.absolutePath}:${file.lastModified()}"
        return photoTimeCache.getOrPut(key) { exifTime(file) ?: file.lastModified() }
    }

    /** Date de la page la plus récente du groupe (EXIF si dispo) ; fallback si vide. */
    fun newestPageTime(context: Context, pages: List<String>, fallback: Long): Long {
        if (pages.isEmpty()) return fallback
        val dir = scansDir(context)
        var max = Long.MIN_VALUE
        for (p in pages) {
            val t = photoTime(File(dir, p))
            if (t > max) max = t
        }
        return if (max == Long.MIN_VALUE) fallback else max
    }

    fun deleteAll(context: Context) = deleteAll(context.filesDir)

    /**
     * « Effacer l'historique » : supprime scans + dérivés et purge `tickets.json`.
     * Cœur sur [File] pour être testable en JVM sans `Context`. Si on ne purgéait pas les fiches,
     * elles resteraient orphelines (comptées dans les totaux) et une recapture réutilisant le même
     * nom hériterait d'une fiche fantôme.
     */
    internal fun deleteAll(filesDir: File) {
        File(filesDir, "scans").listFiles()?.forEach { it.delete() }
        File(filesDir, "scans_opt").listFiles()?.forEach { it.delete() }
        TicketsStore.clear(File(filesDir, TicketsStore.FILE_NAME))
        NdfDetectStore.clear(File(filesDir, NdfDetectStore.FILE_NAME))
        // Texte OCR + notes + recadrages : ne pas laisser de données personnelles sur disque
        OcrSelectionStore.clear(File(filesDir, "ocr_selection.json"))
    }

    /** Copie une image choisie (URI) dans le dossier des scans. Retourne le fichier créé. */
    fun importFromUri(context: Context, uri: android.net.Uri): File? {
        return try {
            val dest = newCaptureFile(context)
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            dest
        } catch (e: Exception) {
            null
        }
    }

    fun list(context: Context): List<File> =
        scansDir(context).listFiles { f -> f.isFile && f.extension == "jpg" }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    // --- Compression auto (option) : dérivé JPEG dans filesDir/scans_opt/, original conservé ---

    fun optDir(context: Context): File =
        File(context.filesDir, "scans_opt").apply { mkdirs() }

    fun optFile(context: Context, file: File): File = File(optDir(context), file.name)

    data class OptStats(val total: Int, val optCount: Int, val origBytes: Long, val optBytes: Long) {
        val gainPct: Int get() = if (origBytes > 0) ((1.0 - optBytes.toDouble() / origBytes) * 100).toInt() else 0
    }

    /** Statistiques originaux vs dérivés (scans_opt), pour affichage menu. */
    fun optStats(context: Context): OptStats {
        val orig = list(context)
        val optDirF = optDir(context)
        var optBytes = 0L
        var optCount = 0
        orig.forEach { f ->
            val o = File(optDirF, f.name)
            if (o.exists()) { optBytes += o.length(); optCount++ }
        }
        return OptStats(orig.size, optCount, orig.sumOf { it.length() }, optBytes)
    }

    /** Fichier à utiliser pour l'affichage/OCR : dérivé compressé si l'option est active et le dérivé existe, sinon l'original. */
    fun displayFile(context: Context, file: File): File {
        if (!Settings.autoCompress(context)) return file
        val opt = optFile(context, file)
        return if (opt.exists() && opt.length() > 0) opt else file
    }

    /** Génère (ou régénère) le dérivé compressé d'un scan. L'original n'est jamais modifié. EXIF date conservée, orientation normalisée. */
    fun ensureCompressed(context: Context, file: File): Boolean {
        return try {
            val t0 = System.currentTimeMillis()
            val exif = androidx.exifinterface.media.ExifInterface(file.absolutePath)
            val dt = exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME)
            val tDec = System.currentTimeMillis()
            val bmp = decodeBitmap(file, 4096) ?: return false
            val decodeMs = System.currentTimeMillis() - tDec
            val opt = optFile(context, file)
            val tmp = File(optDir(context), opt.name + ".tmp")
            java.io.FileOutputStream(tmp).use { out ->
                if (!bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, Settings.optQuality(context), out)) {
                    bmp.recycle(); tmp.delete(); return false
                }
            }
            bmp.recycle()
            // EXIF écrit sur le fichier TEMPORAIRE, avant le renommage : aucune fenêtre pendant
            // laquelle le dérivé existerait sans sa date. L'écriture est VÉRIFIÉE par relecture —
            // `saveAttributes()` peut échouer en silence (fichier sans segment APP1, disque plein)
            // et un dérivé sans date de prise mentirait dans l'historique et sur OneDrive.
            fun stamp(): Boolean = runCatching {
                val e = androidx.exifinterface.media.ExifInterface(tmp.absolutePath)
                e.setAttribute(
                    androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                    androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL.toString(),
                )
                if (!dt.isNullOrBlank()) {
                    e.setAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL, dt)
                    e.setAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME, dt)
                }
                e.saveAttributes()
                dt.isNullOrBlank() || androidx.exifinterface.media.ExifInterface(tmp.absolutePath)
                    .getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL)?.isNotBlank() == true
            }.getOrDefault(false)
            val stamped = stamp() || stamp()
            if (!tmp.renameTo(opt)) {
                tmp.delete()
                return false
            }
            if (!stamped && !dt.isNullOrBlank()) {
                // Pas de repli silencieux : plutôt aucun dérivé qu'un dérivé qui annonce la date
                // de sa compression. L'app retombe alors sur l'original pour l'affichage et l'OCR.
                opt.delete()
                android.util.Log.w("ScantoutWork", "ensureCompressed ${file.name}: EXIF de prise non écrit — dérivé refusé")
                return false
            }
            android.util.Log.i("ScantoutWork", "ensureCompressed ${file.name}: decode=${decodeMs}ms compress=${System.currentTimeMillis() - t0 - decodeMs}ms")
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Génère les dérivés manquants pour tous les scans existants. À appeler hors thread UI. */
    fun backfillCompressed(context: Context, onProgress: ((done: Int, total: Int) -> Unit)? = null): Int {
        // Migration : si les dérivés ont été générés avec une autre qualité (ou legacy), on les régénère tous.
        val q = Settings.optQuality(context)
        if (Settings.builtOptQuality(context) != q) {
            clearOpt(context)
            Settings.setBuiltOptQuality(context, q)
        }
        var n = 0
        val targets = list(context).filter { f ->
            val opt = optFile(context, f)
            !opt.exists() || opt.lastModified() < f.lastModified()
        }
        val total = targets.size
        onProgress?.invoke(0, total)
        targets.forEachIndexed { i, f ->
            if (ensureCompressed(context, f)) n++
            onProgress?.invoke(i + 1, total)
        }
        return n
    }

    /** Supprime tous les dérivés (les originaux ne sont jamais touchés). */
    fun clearOpt(context: Context) {
        optDir(context).listFiles()?.forEach { it.delete() }
    }

    /** Supprime un scan et son dérivé éventuel. */
    fun deleteScan(context: Context, file: File) {
        file.delete()
        optFile(context, file).delete()
        // Hook NDF : suppression d'une capture = suppression de sa fiche (y compris via la
        // cascade de GroupsStore.delete, qui passe par ici pour chaque page) et de sa détection.
        TicketsStore.remove(context, file.name)
        NdfDetectStore.remove(context, file.name)
        // La note dynamique vit avec l'OCR de la capture : elle suit la capture (source de vérité
        // unique, aucun orphelin dans `ocr_selection.json`).
        CaptureNotes.remove(context, file.name)
    }
}
