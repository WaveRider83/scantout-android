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

    private fun dir(context: Context): File =
        File(context.cacheDir, "thumbs").apply { mkdirs() }

    private fun key(file: File, maxDim: Int, rotation: Int): String {
        val raw = "${file.absolutePath}:${file.length()}:${file.lastModified()}:$maxDim:$rotation"
        val md = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
        return md.joinToString("") { "%02x".format(it) } + ".jpg"
    }

    fun load(context: Context, file: File, maxDim: Int = 512, rotation: Int? = null): Bitmap? {
        val rot = ((rotation ?: OcrSelectionStore.loadRotation(context, file.name)) % 360 + 360) % 360
        val cacheFile = File(dir(context), key(file, maxDim, rot))
        if (cacheFile.exists()) {
            BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { return it }
        }
        val bmp = loadRotatedBitmap(context, file, maxDim, rot) ?: return null
        try {
            cacheFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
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
