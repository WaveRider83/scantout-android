package com.ric.scantoutv5.wo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Liste / modifie / oublie les mappings d'import mémorisés. */
@Composable
fun ImportProfilesScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(ImportProfiles.listAll(context)) }
    var editing by remember { mutableStateOf<ImportProfile?>(null) }
    var deleting by remember { mutableStateOf<ImportProfile?>(null) }
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE) }

    fun colLetter(index: Int): String { var n = index; var s2 = ""; while (true) { s2 = ('A' + (n % 26)) + s2; n = n / 26 - 1; if (n < 0) break }; return s2 }

    fun profileTitle(p: ImportProfile): String =
        p.headers?.filter { it.isNotBlank() }?.take(4)?.joinToString(" · ")?.take(64)
            ?: "Format ${p.signature.take(8)}"

    fun profileSubtitle(p: ImportProfile): String {
        val cols = p.mapping.size
        val date = if (p.savedAt > 0) dateFmt.format(Date(p.savedAt)) else "ancien format"
        return "$cols colonne(s) liée(s) · $date · ${p.signature.take(8)}"
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, contentDescription = "Retour") }
                Text("Mappings mémorisés", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text(
                "Association colonne → champ, gardée en mémoire par format de fichier. Modifiable ou oubliable ici.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)
            )
            if (profiles.isEmpty()) {
                Text(
                    "Aucun mapping mémorisé. Importez d'abord un fichier depuis « Base locale… » → Importer un fichier.",
                    modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium
                )
            } else {
                LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    items(profiles, key = { it.signature }) { p ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(profileTitle(p), fontWeight = FontWeight.SemiBold, maxLines = 2)
                                Text(profileSubtitle(p), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(6.dp))
                                Text(p.mapping.entries.sortedBy { it.key }
                                    .joinToString("  ·  ") { "col ${colLetter(it.key)}→${MappingKeys.labelOf(context, it.value)}" },
                                    style = MaterialTheme.typography.labelSmall, maxLines = 3)
                                Spacer(Modifier.height(8.dp))
                                Row {
                                    TextButton(onClick = { editing = p }) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp)); Text("Modifier")
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    TextButton(onClick = { deleting = p }) {
                                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp)); Text("Oublier")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Édition d'un mapping existant
    editing?.let { profile ->
        var draft by remember(profile.signature) { mutableStateOf(profile.mapping) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Modifier le mapping") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(profileTitle(profile), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    profile.mapping.keys.sorted().forEach { col ->
                        var showNewField by remember(col) { mutableStateOf(false) }
                        var newFieldName by remember(col) { mutableStateOf("") }
                        val current = draft[col] ?: FIELD_IGNORE
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("Colonne ${colLetter(col)}", modifier = Modifier.width(96.dp))
                            MappingFieldDropdown(
                                currentKey = current,
                                onPick = { key ->
                                    if (key == "__new__") showNewField = true
                                    else draft = draft.toMutableMap().apply { this[col] = key }
                                },
                            )
                        }
                        if (showNewField) {
                            AlertDialog(
                                onDismissRequest = { showNewField = false },
                                title = { Text("Nouveau champ") },
                                text = {
                                    Column {
                                        OutlinedTextField(value = newFieldName, onValueChange = { newFieldName = it }, singleLine = true, label = { Text("Nom du champ") })
                                        val sugg = CustomFields.list(context)
                                            .filter { newFieldName.isBlank() || normLoose(it.label).contains(normLoose(newFieldName)) }
                                            .take(4)
                                        if (sugg.isNotEmpty()) {
                                            Spacer(Modifier.height(6.dp))
                                            Text("Déjà existants :", style = MaterialTheme.typography.labelSmall)
                                            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                sugg.forEach { cf ->
                                                    androidx.compose.material3.AssistChip(
                                                        onClick = {
                                                            draft = draft.toMutableMap().apply { this[col] = MappingKeys.customKey(cf.id) }
                                                            showNewField = false
                                                        },
                                                        label = { Text("✚ " + cf.label, maxLines = 1) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = {
                                        val label = newFieldName.trim()
                                        if (label.isNotEmpty()) {
                                            val cf = CustomFields.add(context, label)
                                            draft = draft.toMutableMap().apply { this[col] = MappingKeys.customKey(cf.id) }
                                        }
                                        showNewField = false
                                    }) { Text("Créer") }
                                },
                                dismissButton = { TextButton(onClick = { showNewField = false }) { Text("Annuler") } }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    ImportProfiles.update(context, profile.signature, draft.filterValues { it != FIELD_IGNORE })
                    profiles = ImportProfiles.listAll(context)
                    editing = null
                    Toast.makeText(context, "Mapping enregistré", Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Default.Check, contentDescription = null); Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Annuler") } }
        )
    }

    // ---- Suppression
    deleting?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Oublier ce mapping ?") },
            text = { Text("Le format « ${profileTitle(profile)} » sera oublié. Le prochain import de ce fichier remontrera l'écran de mapping. La base locale n'est pas touchée.") },
            confirmButton = {
                TextButton(onClick = {
                    ImportProfiles.delete(context, profile.signature)
                    profiles = ImportProfiles.listAll(context)
                    deleting = null
                    Toast.makeText(context, "Mapping oublié", Toast.LENGTH_SHORT).show()
                }) { Text("Oublier") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } }
        )
    }
}
