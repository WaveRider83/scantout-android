package com.ric.scantoutv5

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Pages rendues au plus (un rapport d'intervention fait 1 à quelques pages). */
private const val APERCU_PAGES_MAX = 8

/** Largeur de rendu maximale d'une page : lisible au zoom sans gonfler la mémoire. */
private const val APERCU_LARGEUR_PX = 1200f

/**
 * Aperçu plein écran du PDF d'un rapport WOFR (fiche groupe → clic sur la ligne « Rapport »).
 *
 * Le PDF est relu depuis sa SOURCE RÉELLE au moment de l'ouverture — même chemin que les
 * partages ([WoStore.copierPdf] : dossier local SAF ou copie app), jamais un chemin deviné.
 * Les pages sont rendues par [PdfRenderer] et affichées en colonne, zoom au pincement
 * ([ZoomableBitmapImage]). Dossier source injoignable ou PDF supprimé : message explicite,
 * jamais un écran vide.
 */
@Composable
fun WoPdfDialog(rapport: WoRapport, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // null = chargement ; echec = source injoignable/illisible ; sinon pages + total du PDF.
    var pages by remember(rapport.wo, rapport.pdf) { mutableStateOf<List<Bitmap>?>(null) }
    var total by remember(rapport.wo, rapport.pdf) { mutableStateOf(0) }
    var echec by remember(rapport.wo, rapport.pdf) { mutableStateOf(false) }
    LaunchedEffect(rapport.wo, rapport.pdf) {
        val res = withContext(Dispatchers.IO) { rendrePdf(context, rapport) }
        if (res == null) {
            echec = true
        } else {
            total = res.first
            pages = res.second
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Fermer l'aperçu")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            rapport.wo,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(
                                rapport.rapport?.let { "n° $it" },
                                rapport.date,
                                rapport.sn?.let { "SN $it" },
                            ).joinToString(" · ").ifBlank { "Rapport WOFR" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider()
                val liste = pages
                when {
                    echec -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "PDF introuvable — dossier source injoignable ou fichier supprimé.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                    liste == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    liste.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("PDF vide (aucune page).", style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(liste) { i, bmp ->
                            if (bmp.width > 0 && bmp.height > 0) {
                                ZoomableBitmapImage(
                                    bitmap = bmp,
                                    contentDescription = "Page ${i + 1} du rapport ${rapport.wo}",
                                    modifier = Modifier.fillMaxWidth()
                                        .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                                        .background(androidx.compose.ui.graphics.Color.White),
                                )
                            }
                        }
                        if (total > liste.size) {
                            item {
                                Text(
                                    "$total pages — les ${liste.size} premières sont affichées.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Copie le PDF depuis sa source puis rend les premières pages en bitmaps.
 * Retourne `(nombre total de pages, pages rendues)` ou null si la source est injoignable/illisible.
 */
private fun rendrePdf(context: Context, r: WoRapport): Pair<Int, List<Bitmap>>? {
    val safe = r.wo.replace(Regex("[^A-Za-z0-9_-]"), "_")
    val tmp = File(File(context.cacheDir, "wo_apercu").apply { mkdirs() }, "apercu_$safe.pdf")
    if (!WoStore.copierPdf(context, r, tmp)) return null
    try {
        ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            val pdf = PdfRenderer(fd)
            try {
                val n = pdf.pageCount
                val out = ArrayList<Bitmap>(minOf(n, APERCU_PAGES_MAX))
                for (i in 0 until minOf(n, APERCU_PAGES_MAX)) {
                    val page = pdf.openPage(i)
                    try {
                        val scale = (APERCU_LARGEUR_PX / page.width).coerceIn(1f, 2.5f)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        out.add(bmp)
                    } finally {
                        page.close()
                    }
                }
                return n to out
            } finally {
                runCatching { pdf.close() }
            }
        }
    } catch (e: Exception) {
        android.util.Log.e("WoPdfDialog", "aperçu PDF impossible", e)
        return null
    } finally {
        runCatching { tmp.delete() }
    }
}
