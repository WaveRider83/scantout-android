package com.ric.scantoutv5

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.ric.scantoutv5.wo.WoClients

private val snToken = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]")

private fun snOf(text: String): String =
    snToken.findAll(text).map { it.value.trim('-', '_', '.', '/') }
        .firstOrNull { it.length in 5..20 && it.any(Char::isLetter) && it.any(Char::isDigit) } ?: ""

/** Fiche d'un groupe de captures : nom + notes libres éditables. */
@Composable
fun GroupEditScreen(groupId: String, onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    val group = GroupsStore.byId(context, groupId)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (group == null) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text("Groupe introuvable")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onClose) { Text("Fermer") }
            }
            return@Surface
        }
        var name by remember { mutableStateOf(group.name) }
        var notes by remember { mutableStateOf(group.notes) }
        val scansDir = remember { CapturesStore.scansDir(context) }
        val captures = remember(group.id, group.pages) {
            group.pages.map { File(scansDir, it) }.filter { it.exists() }
                .sortedBy { runCatching { CapturesStore.photoTime(it) }.getOrDefault(Long.MAX_VALUE) }
        }
        val validated = remember(group.id, group.pages, captures.size) {
            captures.mapNotNull { f ->
                OcrSelectionStore.loadText(context, f.name)?.takeIf { it.isNotBlank() }?.let { f to it }
            }
        }
        var coverSel by remember { mutableStateOf(group.cover) }
        var textSel by remember { mutableStateOf(group.textPage) }
        var showCoverPicker by remember { mutableStateOf(false) }
        var showTextPicker by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, contentDescription = "Retour") }
                Text("Fiche groupe", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Créé le ${SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(group.createdAt))} · ${group.pages.size} page(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Nom du groupe") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it },
                    label = { Text("Notes") },
                    placeholder = { Text("Ex. machine, client, consignes…") },
                    modifier = Modifier.fillMaxWidth(), minLines = 5, maxLines = 12
                )
                Text(
                    "Personnalisation",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
                // Photo de couverture
                val effCover = GroupsStore.effectiveCover(group.copy(cover = coverSel), scansDir)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    val coverFile = effCover?.let { File(scansDir, it) }
                    val cBmp = remember(coverFile?.absolutePath) {
                        coverFile?.let { f -> loadRotatedBitmap(context, f, 256, OcrSelectionStore.loadRotation(context, f.name))?.asImageBitmap() }
                    }
                    Box(Modifier.size(64.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        if (cBmp != null) {
                            Image(cBmp, contentDescription = "Couverture", contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text("?", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Photo de couverture", style = MaterialTheme.typography.bodyMedium)
                        Text(coverSel?.let { "Choisie : $it" } ?: "Par défaut (la plus ancienne)",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { showCoverPicker = true }) { Text("Choisir…") }
                }
                // Texte OCR de référence
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Texte OCR de référence", style = MaterialTheme.typography.bodyMedium)
                        Text(textSel ?: "Aucun — le groupe n'a pas de texte attitré",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { showTextPicker = true }) { Text(if (textSel == null) "Choisir…" else "Modifier…") }
                }
                textSel?.let { tp ->
                    val refText = remember(tp) { OcrSelectionStore.loadText(context, tp) }
                    Surface(tonalElevation = 1.dp, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp)) {
                            Text("Aperçu du texte retenu — $tp", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                            Text(refText?.take(240) ?: "(page sans texte validé)",
                                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
                if (showCoverPicker) {
                    AlertDialog(
                        onDismissRequest = { showCoverPicker = false },
                        title = { Text("Photo de couverture") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                TextButton(onClick = { GroupsStore.setCover(context, group.id, null); coverSel = null; showCoverPicker = false }) {
                                    Text("Par défaut (la plus ancienne)")
                                }
                                Text("Pages du groupe", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                                captures.chunked(4).forEach { row ->
                                    Row {
                                        row.forEach { f ->
                                            CoverPickCell(f, effCover) { GroupsStore.setCover(context, group.id, f.name); coverSel = f.name; showCoverPicker = false }
                                        }
                                    }
                                }
                                GroupsStore.subtree(context, group.id).forEach { (path, sg) ->
                                    val subFiles = remember(sg.id, sg.pages) {
                                        sg.pages.map { File(scansDir, it) }.filter { it.exists() }
                                            .sortedBy { runCatching { CapturesStore.photoTime(it) }.getOrDefault(Long.MAX_VALUE) }
                                    }
                                    if (subFiles.isNotEmpty()) {
                                        Text("Sous-groupe : $path", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                                        subFiles.chunked(4).forEach { row ->
                                            Row {
                                                row.forEach { f ->
                                                    CoverPickCell(f, effCover) { GroupsStore.setCover(context, group.id, f.name); coverSel = f.name; showCoverPicker = false }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showCoverPicker = false }) { Text("Fermer") } }
                    )
                }
                if (showTextPicker) {
                    AlertDialog(
                        onDismissRequest = { showTextPicker = false },
                        title = { Text("Texte OCR de référence") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                TextButton(onClick = { GroupsStore.setTextPage(context, group.id, null); textSel = null; showTextPicker = false }) {
                                    Text("Aucun")
                                }
                                if (validated.isEmpty()) {
                                    Text("Aucune capture du groupe n'a de texte OCR validé.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    validated.forEach { (f, text) ->
                                        val sn = snOf(text)
                                        Surface(
                                            tonalElevation = 1.dp,
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable {
                                                GroupsStore.setTextPage(context, group.id, f.name); textSel = f.name; showTextPicker = false
                                            }
                                        ) {
                                            Column(Modifier.padding(8.dp)) {
                                                Text(f.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                                if (sn.isNotBlank()) Text("SN : $sn", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                Text(text.take(140).replace("\n", " "), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showTextPicker = false }) { Text("Fermer") } }
                    )
                }

                Text(
                    "Captures du groupe (${captures.size}) — ${validated.size} avec texte OCR validé",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
                if (captures.isEmpty()) {
                    Text(
                        "Aucune capture dans ce groupe.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                captures.forEach { f ->
                    val text = OcrSelectionStore.loadText(context, f.name)?.takeIf { it.isNotBlank() }
                    val sn = text?.let { snOf(it) }.orEmpty()
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                f.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (sn.isNotBlank()) {
                                Text(
                                    "SN : $sn",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (text != null) {
                                Text(
                                    text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 4
                                )
                            } else {
                                Text(
                                    "Texte OCR non validé",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        GroupsStore.rename(context, group.id, name)
                        GroupsStore.setNotes(context, group.id, notes)
                        Toast.makeText(context, "Groupe enregistré", Toast.LENGTH_SHORT).show()
                        onClose()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Enregistrer")
                }
            }
        }
    }
}

@Composable
private fun CoverPickCell(f: File, effCover: String?, onPick: () -> Unit) {
    val context = LocalContext.current
    val bmp = remember(f.absolutePath) {
        loadRotatedBitmap(context, f, 192, OcrSelectionStore.loadRotation(context, f.name))?.asImageBitmap()
    }
    val selected = (effCover == f.name)
    Box(
        Modifier
            .padding(3.dp)
            .size(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(
                if (selected) 3.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else Color(0x33FFFFFF),
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onPick)
    ) {
        if (bmp != null) Image(bmp, contentDescription = f.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}
