package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Rayons

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Image de ticket affichée dans la fiche NDF, zoomable au pincement (et déplaçable une fois
 * zoomée) directement dans la fiche.
 */
@Composable
fun TicketImageZoom(
    captureName: String,
    rotation: Int = 0,
    crop: FloatArray? = null,
    height: Dp = 260.dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(null, captureName, rotation, crop) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(CapturesStore.scansDir(context), captureName)
                if (!f.isFile) null
                else loadRotatedBitmap(context, f, 1600, rotation)?.let { cropBitmap(it, crop) }
            }.getOrNull()
        }
    }
    val image = bmp
    Box(
        modifier = modifier.fillMaxWidth().height(height)
            .clip(Rayons.Card)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null && image.width > 0 && image.height > 0) {
            ZoomableBitmapImage(image, "Ticket", Modifier.fillMaxSize())
        }
    }
}

/**
 * Bitmap zoomable au pincement (et déplaçable une fois zoomé) qui remplit la boîte donnée par
 * [modifier] : la fiche NDF (ticket) et l'aperçu PDF d'un rapport WOFR partagent ce geste.
 *
 * Transformation graphique pure : la taille de layout de l'image ne change JAMAIS pendant le
 * geste, donc le détecteur `pointerInput` n'est pas relancé en pleine pince (c'est ce qui tuait
 * le zoom de la fiche capture sous son plafond de layout). Une seule clé stable = le bitmap.
 */
@Composable
fun ZoomableBitmapImage(
    bitmap: Bitmap,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    var zoom by remember(bitmap) { mutableStateOf(1f) }
    var pan by remember(bitmap) { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        if (bitmap.width > 0 && bitmap.height > 0) {
            val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()
            val fitW = if (boxW / boxH > aspect) boxH * aspect else boxW
            val fitH = if (boxW / boxH > aspect) boxH else boxW / aspect
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .clipToBounds()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    }
                    .pointerInput(bitmap, boxW, boxH) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.count { it.pressed }
                                if (pressed >= 2) {
                                    val z = event.calculateZoom()
                                    val p = event.calculatePan()
                                    if (z != 1f) zoom = (zoom * z).coerceIn(1f, 8f)
                                    pan = bornerPan(pan + p, zoom, fitW, fitH, boxW, boxH)
                                } else if (pressed == 1 && zoom > 1f) {
                                    pan = bornerPan(pan + event.calculatePan(), zoom, fitW, fitH, boxW, boxH)
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            )
        }
    }
}

private fun bornerPan(pan: Offset, zoom: Float, fitW: Float, fitH: Float, boxW: Float, boxH: Float): Offset {
    val maxX = ((fitW * zoom - boxW) / 2f).coerceAtLeast(0f)
    val maxY = ((fitH * zoom - boxH) / 2f).coerceAtLeast(0f)
    return Offset(pan.x.coerceIn(-maxX, maxX), pan.y.coerceIn(-maxY, maxY))
}
