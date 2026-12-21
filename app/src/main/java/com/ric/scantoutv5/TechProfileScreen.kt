package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Rayons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Mon profil : qui signe les documents.
 *
 * Le nom saisi ici est celui qui s'écrit dans « Ajouté par » et dans les fiches ; la signature se
 * trace au doigt et se rouvre à l'identique quel que soit l'écran, puisqu'elle est gardée en
 * tracé et non en image.
 */
@Composable
fun TechProfileScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val initial = remember { TechProfile.get(context) }
    var name by remember { mutableStateOf(initial.name) }
    var company by remember { mutableStateOf(initial.company) }
    var sector by remember { mutableStateOf(initial.sector) }
    var role by remember { mutableStateOf(initial.role) }
    var phone by remember { mutableStateOf(initial.phone) }
    var email by remember { mutableStateOf(initial.email) }
    val strokes = remember { mutableStateListOf<List<Pair<Float, Float>>>().apply { addAll(initial.strokes) } }
    var current by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mon profil", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Fermer") }
        }
        Text("Ces informations s'inscrivent dans les fiches, les rapports et les notes de frais.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        Spacer(Modifier.height(16.dp))
        Champ("Nom et prénom", name) { name = it }
        Champ("Fonction", role) { role = it }
        Champ("Société", company) { company = it }
        Champ("Secteur / agence", sector) { sector = it }
        Champ("Téléphone", phone) { phone = it }
        Champ("Courriel", email) { email = it }

        Spacer(Modifier.height(20.dp))
        Text("Signature", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Trace-la au doigt dans le cadre. Elle se réutilise ensuite sans être redessinée.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))

        val encre = MaterialTheme.colorScheme.onSurface
        val fond = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        Box(
            Modifier.fillMaxWidth().height(180.dp)
                .background(fond, Rayons.Medium)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), Rayons.Medium)
                // Tracé : on garde les points NORMALISÉS, donc la signature se redessine à
                // n'importe quelle taille sans déformation.
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { p ->
                            current = listOf(
                                (p.x / size.width).coerceIn(0f, 1f) to (p.y / size.height).coerceIn(0f, 1f)
                            )
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val p = change.position
                            current = current + ((p.x / size.width).coerceIn(0f, 1f) to
                                (p.y / size.height).coerceIn(0f, 1f))
                        },
                        onDragEnd = {
                            if (current.size > 1) strokes.add(current)
                            current = emptyList()
                        },
                        onDragCancel = { current = emptyList() },
                    )
                }
        ) {
            Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                val tous = strokes + listOfNotNull(current.takeIf { it.size > 1 })
                tous.forEach { trait ->
                    for (i in 1 until trait.size) {
                        drawLine(
                            color = encre,
                            start = Offset(trait[i - 1].first * size.width, trait[i - 1].second * size.height),
                            end = Offset(trait[i].first * size.width, trait[i].second * size.height),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
                if (strokes.isEmpty() && current.isEmpty()) {
                    drawContext.canvas.nativeCanvas.drawText(
                        "signer ici", size.width / 2 - 40.dp.toPx(), size.height / 2,
                        android.graphics.Paint().apply {
                            color = android.graphics.Color.GRAY
                            textSize = 14.sp.toPx()
                        },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { strokes.clear(); current = emptyList() }) { Text("Effacer le tracé") }
        }

        Spacer(Modifier.height(20.dp))
        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
            shape = Rayons.Medium) {
            Column(Modifier.padding(12.dp)) {
                Text("Aperçu", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    TechProfile.Info(name, company, sector, role, phone, email,
                        strokes + listOfNotNull(current.takeIf { it.size > 1 })).headline(),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                val info = TechProfile.Info(
                    name, company, sector, role, phone, email,
                    strokes + listOfNotNull(current.takeIf { it.size > 1 }),
                )
                TechProfile.save(context, info)
                AppToast.post("Profil enregistré")
                onClose()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Enregistrer") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Champ(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
    )
}
