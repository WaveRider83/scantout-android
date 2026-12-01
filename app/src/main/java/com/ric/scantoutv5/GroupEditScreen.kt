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
                OutlinedButton(
                    onClick = {
                        val res = WoClients.importOcrEntries(
                            context,
                            validated.map { (f, t) -> Triple(f.name, name.trim().ifBlank { group.name }, t) }
                        )
                        Toast.makeText(
                            context,
                            "Base : +${res.added} ajoutée(s), ${res.updated} mise(s) à jour, ${res.skipped} doublon(s) ignoré(s)",
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    enabled = validated.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Storage, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (validated.isEmpty()) "Aucune capture validée" else "Compléter la base (${validated.size})")
                }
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
