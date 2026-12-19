package com.ric.scantoutv5

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lecture d'un PDF (rapport d'intervention WO reçu par mail) en texte — 100 % local :
 * [PdfRenderer] rend les pages en bitmap, [OcrEngine] (ML Kit) en extrait les lignes.
 * Couvre aussi bien les PDF texte que les PDF scannés.
 */
object PdfOcr {
    const val PAGES_MAX = 3

    /**
     * Texte OCR des premières pages du PDF désigné par [uri] (copié dans le cache car
     * [PdfRenderer] exige un fichier seekable). Lignes remises dans l'ordre de lecture
     * (haut → bas, gauche → droite). Retourne null si le fichier est illisible.
     */
    suspend fun texte(context: Context, uri: Uri, nomAffiche: String? = null): String? =
        withContext(Dispatchers.IO) {
            val src = copier(context, uri, nomAffiche) ?: return@withContext null
            try {
                val pfd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY)
                pfd.use { fd ->
                    val pdf = PdfRenderer(fd)
                    try {
                        val sb = StringBuilder()
                        val n = minOf(pdf.pageCount, PAGES_MAX)
                        for (i in 0 until n) {
                            val page = pdf.openPage(i)
                            try {
                                val scale = 2f
                                val w = (page.width * scale).toInt().coerceAtLeast(1)
                                val h = (page.height * scale).toInt().coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val zones = OcrEngine.recognize(bmp, withBarcodes = false)
                                val lignes = zones.sortedWith(compareBy({ it.box.top }, { it.box.left }))
                                sb.append(lignes.joinToString("\n") { it.text }).append('\n')
                                bmp.recycle()
                            } finally {
                                page.close()
                            }
                        }
                        sb.toString()
                    } finally {
                        pdf.close()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("PdfOcr", "lecture PDF impossible", e)
                null
            } finally {
                runCatching { src.delete() }
            }
        }

    private fun copier(context: Context, uri: Uri, nomAffiche: String?): File? = runCatching {
        val dir = File(context.cacheDir, "wo_pdf").apply { mkdirs() }
        val safe = (nomAffiche ?: uri.lastPathSegment ?: "rapport.pdf")
            .replace(Regex("[/\\\\]"), "_")
        val out = File(dir, safe)
        val ins = context.contentResolver.openInputStream(uri) ?: return@runCatching null
        ins.use { input -> out.outputStream().use { output -> input.copyTo(output) } }
        out.takeIf { it.length() > 0 }
    }.getOrNull()
}
