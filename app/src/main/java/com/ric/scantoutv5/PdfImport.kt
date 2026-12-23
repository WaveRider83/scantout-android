package com.ric.scantoutv5

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Import d'un PDF comme captures : **une page = une capture JPEG** dans `scans/`.
 * [PdfRenderer] rend chaque page sur fond blanc, à une dimension cible lisible (≈ 2000 px sur le
 * grand côté — pas le 2× de [PdfOcr], qui ne sert qu'à l'OCR), puis un JPEG daté (EXIF
 * `DateTimeOriginal` + orientation NORMAL) est écrit par page. Fichier illisible ou 0 page →
 * null et **rien de créé** (les pages déjà écrites sont supprimées en cas d'échec en cours).
 */
object PdfImport {
    const val MAX_DIM = 2000
    const val JPEG_QUALITY = 92
    const val MIME = "application/pdf"

    /** Dimensions de rendu d'une page (w, h) bornées à [maxDim] sur le grand côté, proportions conservées. */
    fun renderSize(pageW: Int, pageH: Int, maxDim: Int = MAX_DIM): Pair<Int, Int> {
        val longest = maxOf(pageW, pageH).coerceAtLeast(1)
        val scale = maxDim.toFloat() / longest
        return Pair(
            (pageW * scale).roundToInt().coerceAtLeast(1),
            (pageH * scale).roundToInt().coerceAtLeast(1),
        )
    }

    /**
     * Scope applicatif des imports : [importer] y survit à la fermeture de l'écran qui l'a lancé
     * (les pages rendues dans `scans/` ne restent pas en l'air sans suite). Dispatcheur Main
     * immédiat : l'appelant est sur le thread principal, l'IO interne d'[importer] bascule sur IO,
     * et ce qui suit l'import (assignation au groupe, mise à jour d'état) retrouve le thread
     * principal comme avec `rememberCoroutineScope()`. Les mises à jour d'état Compose d'un écran
     * disparu sont sans effet : relancer la partie UI dans le scope de l'écran si on veut la garder.
     */
    val importScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Types MIME que des providers servent sans savoir ce qu'ils donnent : l'extension décide. */
    private val TYPES_GENERIQUES = setOf("application/octet-stream", "binary/octet-stream", "*/*")

    /**
     * Décision pure : vrai si ([type], [nom]) désigne un PDF. Un type MIME précis (non générique)
     * est décisif ; absent, vide ou générique (octet-stream, joker) → l'extension `.pdf` du nom
     * affiché décide.
     */
    fun estPdf(type: String?, nom: String?): Boolean {
        val t = type?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (t.isNotEmpty() && t !in TYPES_GENERIQUES) return t == MIME || t == "application/x-pdf"
        return nom?.trim()?.lowercase()?.endsWith(".pdf") == true
    }

    /** Vrai si l'URI désigne un PDF : type MIME du provider, sinon extension du nom affiché. */
    fun estPdf(context: Context, uri: Uri): Boolean {
        val type = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val nom = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment
        return estPdf(type, nom)
    }

    /**
     * Rend toutes les pages du PDF [uri] en captures JPEG dans `scans/`. Retourne les fichiers
     * créés dans l'ordre des pages, ou null si le PDF est illisible / vide (rien n'est créé).
     * Suspend : à appeler hors du thread principal (IO interne).
     */
    suspend fun importer(context: Context, uri: Uri): List<File>? = withContext(Dispatchers.IO) {
        val src = copier(context, uri) ?: return@withContext null
        val out = mutableListOf<File>()
        try {
            ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val pdf = PdfRenderer(fd)
                try {
                    if (pdf.pageCount <= 0) return@withContext null
                    for (i in 0 until pdf.pageCount) {
                        // PdfRenderer impose de fermer une page avant d'ouvrir la suivante.
                        val page = pdf.openPage(i)
                        try {
                            val (w, h) = renderSize(page.width, page.height)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            try {
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val target = newUniqueCaptureFile(context)
                                val dt = Date()
                                val ok = runCatching {
                                    FileOutputStream(target).use { o ->
                                        bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, o)
                                    }
                                }.getOrDefault(false)
                                if (!ok) {
                                    runCatching { target.delete() }
                                    throw IOException("compression JPEG impossible (page ${i + 1})")
                                }
                                runCatching { ecrireExif(target, dt) }.getOrElse {
                                    runCatching { target.delete() }
                                    throw IOException("EXIF non écrit (page ${i + 1})", it)
                                }
                                out.add(target)
                            } finally {
                                bmp.recycle()
                            }
                        } finally {
                            page.close()
                        }
                    }
                } finally {
                    pdf.close()
                }
            }
            out
        } catch (e: Exception) {
            android.util.Log.w("PdfImport", "import PDF impossible", e)
            out.forEach { runCatching { it.delete() } }
            null
        } finally {
            runCatching { src.delete() }
        }
    }

    /** Fichier scan horodaté ; attend 2 ms si le nom (résolution ms) est déjà pris. */
    private fun newUniqueCaptureFile(context: Context): File {
        var target = CapturesStore.newCaptureFile(context)
        var guard = 0
        while (target.exists() && guard++ < 50) {
            Thread.sleep(2)
            target = CapturesStore.newCaptureFile(context)
        }
        if (target.exists()) target = File(target.parentFile, target.nameWithoutExtension + "_${System.nanoTime()}.jpg")
        return target
    }

    /** EXIF DateTimeOriginal (+ DateTime) et orientation NORMAL, vérifié par relecture. */
    private fun ecrireExif(file: File, dt: Date) {
        val stamp = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(dt)
        fun write() {
            val e = ExifInterface(file.absolutePath)
            e.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            e.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, stamp)
            e.setAttribute(ExifInterface.TAG_DATETIME, stamp)
            e.saveAttributes()
        }
        write()
        if (ExifInterface(file.absolutePath).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != stamp) write()
        if (ExifInterface(file.absolutePath).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != stamp) {
            throw IOException("EXIF DateTimeOriginal non lu après écriture (${file.name})")
        }
    }

    /** Copie l'URI dans le cache : PdfRenderer exige un fichier seekable. */
    private fun copier(context: Context, uri: Uri): File? = runCatching {
        val dir = File(context.cacheDir, "import_pdf").apply { mkdirs() }
        val out = File(dir, "import_${System.nanoTime()}.pdf")
        val ins = context.contentResolver.openInputStream(uri) ?: return@runCatching null
        ins.use { input -> out.outputStream().use { output -> input.copyTo(output) } }
        out.takeIf { it.length() > 0 }
    }.getOrNull()
}
