package com.ric.scantoutv5.wo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset

/** Zone de signature dessinée au doigt ; exporte un PNG (fond blanc, trait noir). */
@Composable
fun SignaturePad(
    modifier: Modifier = Modifier,
    onSave: (ByteArray) -> Unit,
    onCancel: () -> Unit,
) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { androidx.compose.runtime.mutableStateOf(listOf<Offset>()) }

    fun exportPng(width: Int, height: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = Paint().apply {
            color = android.graphics.Color.BLACK
            strokeWidth = 5f
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            isAntiAlias = true
        }
        fun drawStroke(pts: List<Offset>) {
            if (pts.size < 2) { pts.firstOrNull()?.let { canvas.drawPoint(it.x, it.y, paint) }; return }
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (p in pts.drop(1)) lineTo(p.x, p.y)
            }
            canvas.drawPath(path, paint)
        }
        strokes.forEach(::drawStroke)
        drawStroke(current)
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    var canvasSize by remember { mutableStateOf(IntSize(800, 300)) }

    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .border(BorderStroke(1.dp, Color.Gray))
                .background(Color.White)
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { pos -> current = listOf(pos) },
                            onDrag = { change, _ ->
                                val p = change.position
                                current = current + p
                            },
                            onDragEnd = {
                                if (current.isNotEmpty()) strokes.add(current)
                                current = emptyList()
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { pos -> current = listOf(pos); strokes.add(current); current = emptyList() }
                    }
            ) {
                canvasSize = IntSize(size.width.toInt(), size.height.toInt())
                val toPath = { pts: List<Offset> ->
                    ComposePath().apply {
                        if (pts.isNotEmpty()) {
                            moveTo(pts[0].x, pts[0].y)
                            pts.drop(1).forEach { lineTo(it.x, it.y) }
                        }
                    }
                }
                strokes.forEach { pts ->
                    drawPath(toPath(pts), Color.Black, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f))
                }
                if (current.isNotEmpty()) {
                    drawPath(toPath(current), Color.Black, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f))
                }
            }
        }
        Row(Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = { strokes.clear(); current = emptyList() }) { Text("Effacer") }
            Spacer8()
            Button(onClick = {
                if (strokes.isNotEmpty() || current.isNotEmpty()) {
                    onSave(exportPng(canvasSize.width.coerceAtLeast(2), canvasSize.height.coerceAtLeast(2)))
                }
            }) { Text("Enregistrer la signature") }
            Spacer8()
            TextButton(onClick = onCancel) { Text("Annuler") }
        }
    }
}

@Composable
private fun Spacer8() = androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
