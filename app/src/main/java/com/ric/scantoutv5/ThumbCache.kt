package com.ric.scantoutv5

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest

/**
 * Cache disque compressé (JPEG) pour les vignettes de l'historique.
 * Clé = chemin + taille + mtime + rotation + maxDim → une vignette par variante demandée.
 * Purge simple : si le dossier dépasse MAX_BYTES, les plus anciens fichiers sont supprimés.
 */
object ThumbCache {
    private const val MAX_BYTES = 64L * 1024 * 1024 // 64 Mo

    private val mem = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 48
    }

    @Synchronized
    private fun memGet(k: String): Bitmap? = mem[k]

    @Synchronized
    private fun memPut(k: String, b: Bitmap) { mem[k] = b }

    private fun dir(context: Context): File =
        File(context.cacheDir, "thumbs").apply { mkdirs() }

    private fun key(file: File, maxDim: Int, rotation: Int, crop: FloatArray?): String {
        val cropTag = crop?.takeIf { it.size == 4 }?.joinToString(",") { "%.4f".format(it) } ?: "-"
        val raw = "${file.absolutePath}:${file.length()}:${file.lastModified()}:$maxDim:$rotation:$cropTag"
        val md = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
        return md.joinToString("") { "%02x".format(it) } + ".jpg"
    }

    fun load(context: Context, file: File, maxDim: Int = 512, rotation: Int? = null, crop: FloatArray? = null): Bitmap? {
        val rot = ((rotation ?: OcrSelectionStore.loadRotation(context, file.name)) % 360 + 360) % 360
        val cacheKey = key(file, maxDim, rot, crop)
        memGet(cacheKey)?.let { return it }
        val cacheFile = File(dir(context), cacheKey)
        if (cacheFile.exists()) {
            BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { memPut(cacheKey, it); return it }
        }
        val rotated = loadRotatedBitmap(context, file, maxDim, rot) ?: return null
        val bmp = cropBitmap(rotated, crop)
        memPut(cacheKey, bmp)
        try {
            cacheFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 50, it) }
            prune(dir(context))
        } catch (_: Exception) { /* cache best-effort */ }
        return bmp
    }

    private fun prune(d: File) {
        try {
            val files = d.listFiles() ?: return
            var total = files.sumOf { it.length() }
            if (total <= MAX_BYTES) return
            files.sortedBy { it.lastModified() }.forEach {
                if (total <= MAX_BYTES) return
                total -= it.length()
                it.delete()
            }
        } catch (_: Exception) { /* best-effort */ }
    }
}
