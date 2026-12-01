package com.ric.scantoutv5.wo

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ParsedImport(
    val rows: List<List<String>>,
    val headers: List<String>,
    val tableWidth: Int,
    val headerRowIndex: Int,
    val signature: String,
    val suggested: Map<Int, String>,
    val fileName: String,
)

private fun colLetter(index: Int): String {
    var n = index; var s = ""
    while (true) { s = ('A' + (n % 26)) + s; n = n / 26 - 1; if (n < 0) break }
    return s
}

/**
 * Import multi-fichiers dans la base locale, avec mapping proposé automatiquement
 * (assistant) et validation/correction par l'utilisateur. Permet de créer des champs
 * personnalisés (persistés, réutilisables ensuite dans la fiche).
 */
@Composable
fun ImportFlow(onClose: (importedCount: Int) -> Unit, initialUris: List<Uri>? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var queue by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var currentIndex by remember { mutableStateOf(0) }
    var currentName by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val positionText = if (queue.size > 1) "Fichier ${currentIndex + 1}/${queue.size}" else ""

    var rows by remember { mutableStateOf<List<List<String>>?>(null) }
    var mapping by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var tableWidth by remember { mutableStateOf(0) }
    var headerLabels by remember { mutableStateOf<List<String>>(emptyList()) }
    var headerRowIndex by remember { mutableStateOf(0) }
    var signature by remember { mutableStateOf("") }
    var totalImported by remember { mutableStateOf(0) }
    BackHandler { onClose(totalImported) }
    var newFieldForCol by remember { mutableStateOf<Int?>(null) }
    var newFieldName by remember { mutableStateOf("") }

    fun displayName(uri: Uri): String {
        val fromProvider = try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) { null }
        return (fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "fichier")
    }

    fun loadUri(uri: Uri, position: Int) {
        loading = true
        scope.launch {
            val parsed = withContext(Dispatchers.IO) {
                try {
                    val name = displayName(uri)
                    val isCsv = name.endsWith(".csv", true) || name.endsWith(".tsv", true)
                    val data = if (isCsv) {
                        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                        ImportTable.readCsv(text.removePrefix("\uFEFF"))
                    } else {
                        context.contentResolver.openInputStream(uri)?.use { ImportTable.readXlsx(it) } ?: emptyList()
                    }
                    if (data.isEmpty()) return@withContext null
                    val preview = ImportTable.analyze(data)
                    val known = ImportProfiles.load(context, preview.signature)
                    ParsedImport(data, preview.headers, preview.headers.size,
                        ImportTable.detectHeaderRow(data), preview.signature,
                        known ?: preview.suggested, name)
                } catch (e: Exception) {
                    android.util.Log.e("WoImport", "import échoué", e); null
                }
            }
            loading = false
            if (parsed == null) {
                Toast.makeText(context, "Fichier illisible ou format non supporté (pour .xls/.ods : enregistrer en .xlsx)", Toast.LENGTH_LONG).show()
                val next = position + 1
                if (next < queue.size) { currentIndex = next; loadUri(queue[next], next) } else onClose(totalImported)
                return@launch
            }
            currentName = parsed.fileName
            rows = parsed.rows
            headerLabels = parsed.headers
            tableWidth = parsed.tableWidth
            headerRowIndex = parsed.headerRowIndex
            signature = parsed.signature
            mapping = parsed.suggested
        }
    }

    val queueFiles: (List<Uri>) -> Unit = { ok ->
        queue = ok; currentIndex = 0; totalImported = 0; loadUri(ok[0], 0)
    }

    LaunchedEffect(Unit) {
        initialUris?.takeIf { it.isNotEmpty() }?.let { ok ->
            queue = ok; currentIndex = 0; totalImported = 0; loadUri(ok[0], 0)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val ok = uris.filter {
            val n = displayName(it).lowercase()
            n.endsWith(".xlsx") || n.endsWith(".csv") || n.endsWith(".tsv") || n.endsWith(".xls")
        }
        if (ok.isEmpty()) {
            Toast.makeText(context, "Aucun tableur sélectionné (.xlsx, .csv, .tsv)", Toast.LENGTH_LONG).show()
            onClose(0)
            return@rememberLauncherForActivityResult
        }
        if (ok.size != uris.size) Toast.makeText(context, "Certains fichiers ignorés (format non supporté)", Toast.LENGTH_LONG).show()
        queueFiles(ok)
    }

    fun goNext() {
        val next = currentIndex + 1
        if (next < queue.size) { currentIndex = next; loadUri(queue[next], next) } else onClose(totalImported)
    }

    // Écran d'attente / sélection si aucun fichier en cours
    if (rows == null) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = { onClose(totalImported) }, modifier = Modifier.align(Alignment.Start)) {
                    Icon(Icons.Default.Close, contentDescription = "Fermer")
                }
                Spacer(Modifier.weight(1f))
                Text(if (loading) "Lecture du fichier…" else "Importer des fichiers dans la base locale",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Sélectionne un ou plusieurs fichiers .xlsx ou .csv. L'assistant proposera un mapping colonne → champ, à vérifier et corriger avant import.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { picker.launch("*/*") }, enabled = !loading) { Text("Choisir des fichiers…") }
                Spacer(Modifier.weight(1f))
            }
        }
        return
    }

    val currentRows = rows!!
    val mappedCount = mapping.count { it.value != FIELD_IGNORE }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Import — $currentName", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (positionText.isNotBlank()) Text(positionText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { onClose(totalImported) }) { Icon(Icons.Default.Close, contentDescription = "Annuler l'import") }
        }
        // Bandeau assistant
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
        ) {
            Text(
                "Assistant : mapping proposé automatiquement ($mappedCount/${tableWidth} colonne(s) liée(s)). " +
                    "Vérifie-le, corrige-le avec les menus, ou crée un nouveau champ. « — Ignorer — » = colonne ignorée.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(10.dp)
            )
        }
        Text("${currentRows.size} lignes · $tableWidth colonnes · en-tête détectée ligne ${headerRowIndex + 1}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(tableWidth) { col ->
                val fieldKey = mapping[col] ?: FIELD_IGNORE
                val unmapped = fieldKey == FIELD_IGNORE
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Colonne ${colLetter(col)} — « ${headerLabels.getOrElse(col) { "" }} »",
                            style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        Text(currentRows.drop(headerRowIndex + 1).take(2).joinToString(" | ") { it.getOrElse(col) { "" } },
                            style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (unmapped) Text("non associée", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                    MappingFieldDropdown(
                        currentKey = fieldKey,
                        onPick = { key ->
                            if (key == "__new__") { newFieldForCol = col; newFieldName = "" }
                            else mapping = mapping.toMutableMap().apply { this[col] = key }
                        },
                    )
                }
                HorizontalDivider()
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { goNext() }, modifier = Modifier.weight(1f)) { Text("Ignorer ce fichier") }
            Button(onClick = {
                val clean = mapping.filterValues { it != FIELD_IGNORE }
                val clients = ImportTable.toClients(currentRows, headerRowIndex, clean)
                val n = WoClients.upsertAll(context, clients)
                ImportProfiles.save(context, signature, clean, headerLabels)
                totalImported += n
                Toast.makeText(context, "$n fiche(s) importée(s)", Toast.LENGTH_SHORT).show()
                goNext()
            }, modifier = Modifier.weight(1f)) { Text("Importer ${currentRows.size - headerRowIndex - 1} lignes") }
        }
    }

    // Création d'un champ personnalisé
    newFieldForCol?.let { col ->
        AlertDialog(
            onDismissRequest = { newFieldForCol = null },
            title = { Text("Nouveau champ") },
            text = {
                Column {
                    Text("Nom du champ (ajouté à la fiche machine et réutilisable dans les prochains imports)")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = newFieldName, onValueChange = { newFieldName = it },
                        singleLine = true, label = { Text("Ex. Puissance, Année, GTB…") })
                    val suggestions = remember(newFieldName) {
                        CustomFields.list(context)
                            .filter { newFieldName.isBlank() || normLoose(it.label).contains(normLoose(newFieldName)) }
                            .take(4)
                    }
                    if (suggestions.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            suggestions.forEach { cf ->
                                androidx.compose.material3.AssistChip(
                                    onClick = {
                                        newFieldForCol?.let { c ->
                                            mapping = mapping.toMutableMap().apply { this[c] = MappingKeys.customKey(cf.id) }
                                        }
                                        newFieldForCol = null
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
                        val field = CustomFields.add(context, label)
                        mapping = mapping.toMutableMap().apply { this[col] = MappingKeys.customKey(field.id) }
                        Toast.makeText(context, "Champ « $label » créé", Toast.LENGTH_SHORT).show()
                    }
                    newFieldForCol = null
                }) { Text("Créer") }
            },
            dismissButton = { TextButton(onClick = { newFieldForCol = null }) { Text("Annuler") } }
        )
    }
}
