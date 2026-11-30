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

    /** Date d'affichage/tri : EXIF si présent, sinon lastModified. */
    fun photoTime(file: File): Long = exifTime(file) ?: file.lastModified()

    /** Date de la page la plus ancienne du groupe (EXIF si dispo) ; fallback si vide. */
    fun oldestPageTime(context: Context, pages: List<String>, fallback: Long): Long {
        if (pages.isEmpty()) return fallback
        val dir = scansDir(context)
        var min = Long.MAX_VALUE
        for (p in pages) {
            val t = photoTime(File(dir, p))
            if (t < min) min = t
        }
        return if (min == Long.MAX_VALUE) fallback else min
    }

    fun deleteAll(context: Context) {
        scansDir(context).listFiles()?.forEach { it.delete() }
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
}
