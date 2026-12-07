package com.ric.scantoutv5.wo

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ric.scantoutv5.CopyIconButton
import com.ric.scantoutv5.AppToast

private const val IGNORE = "__ignore__"

private data class ParsedSheet(
    val sheetName: String,
    val rows: List<List<String>>,
    val headers: List<String>,
    val tableWidth: Int,
    val headerRowIndex: Int,
    val signature: String,
    val fileName: String,
)

private fun colLetter(index: Int): String {
    var n = index; var s = ""
    while (true) { s = ('A' + (n % 26)) + s; n = n / 26 - 1; if (n < 0) break }
    return s
}

/** Import vers le modèle de base (tables libres). Assisté : choix de la table,
 *  mapping colonne → champ avec suggestion, création de champs à la volée,
 *  option d'importer aussi les colonnes non assignées. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportFlow(onClose: (importedCount: Int) -> Unit, initialUris: List<Uri>? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var queue by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var currentIndex by remember { mutableStateOf(0) }
    var currentName by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var totalImported by remember { mutableStateOf(0) }

    // feuilles détectées dans le classeur courant
    var sheets by remember { mutableStateOf<List<Pair<String, List<List<String>>>>?>(null) }
    var rows by remember { mutableStateOf<List<List<String>>?>(null) }
    var sheetName by remember { mutableStateOf("") }

    var tableId by remember { mutableStateOf(context.getSharedPreferences("wo_prefs", android.content.Context.MODE_PRIVATE).getString("import_default_table_id", null)) }
    var tableNonce by remember { mutableStateOf(0) }
    val tables = remember(tableNonce) { BaseSchema.all(context) }
    val currentTable = tables.find { it.id == tableId } ?: tables.firstOrNull()

    var mapping by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var tableWidth by remember { mutableStateOf(0) }
    var headerLabels by remember { mutableStateOf<List<String>>(emptyList()) }
    var headerRowIndex by remember { mutableStateOf(0) }
    var signature by remember { mutableStateOf("") }
    var importUnmapped by remember { mutableStateOf(true) }
    var showDupGuard by remember { mutableStateOf(false) }
    var dupAck by remember { mutableStateOf(false) }

    var newFieldForCol by remember { mutableStateOf<Int?>(null) }
    var newFieldName by remember { mutableStateOf("") }
    var newFieldType by remember { mutableStateOf(FieldType.TEXT) }
    var typeOpen by remember { mutableStateOf(false) }
    var showNewTable by remember { mutableStateOf(false) }
    var newTableName by remember { mutableStateOf("") }

    BackHandler { onClose(totalImported) }

    fun displayName(uri: Uri): String {
        val fromProvider = try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) { null }
        return (fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "fichier")
    }

    fun resetMappingFor(table: TableDef?, allSheets: List<Pair<String, List<List<String>>>>, sheet: String) {
        val data = allSheets.first { it.first == sheet }.second
        val headerIdx = ImportTable.detectHeaderRow(data)
        val headers = data.getOrElse(headerIdx) { emptyList() }.map { it.trim() }
        val sig = ImportTable.signature(headers)
        val w = data.maxOfOrNull { it.size } ?: 0
        val full = (0 until w).map { headers.getOrElse(it) { "" } }
        val saved = table?.let { t -> ImportProfiles2.load(context, t.id, sig)?.filterValues { fid -> t.fields.any { it.id == fid } }?.takeIf { it.isNotEmpty() } }
        val suggested = table?.let { ImportSmart.suggest(it, full, data, headerIdx) } ?: emptyMap()
        sheetName = sheet
        rows = data
        headerLabels = full
        headerRowIndex = headerIdx
        tableWidth = w
        signature = sig
        mapping = saved ?: suggested
    }

    fun loadUri(uri: Uri, position: Int) {
        loading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val name = displayName(uri)
                    val isCsv = name.endsWith(".csv", true) || name.endsWith(".tsv", true)
                    val list: List<Pair<String, List<List<String>>>> = if (isCsv) {
                        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                        listOf("Feuille 1" to ImportTable.readCsv(text.removePrefix("\uFEFF")))
                    } else {
                        context.contentResolver.openInputStream(uri)?.use { ImportTable.readXlsxSheets(it) } ?: emptyList()
                    }.filter { it.second.isNotEmpty() }
                    name to list
                } catch (e: Exception) {
                    android.util.Log.e("WoImport", "import échoué", e); null
                }
            }
            loading = false
            if (result == null || result.second.isEmpty()) {
                AppToast.post("Fichier illisible ou format non supporté")
                val next = position + 1
                if (next < queue.size) { currentIndex = next; loadUri(queue[next], next) } else onClose(totalImported)
                return@launch
            }
            currentName = result.first
            sheets = result.second
            if (result.second.size == 1) {
                val t = currentTable ?: tables.firstOrNull()
                if (t != null && tableId == null) tableId = t.id
                resetMappingFor(t, result.second, result.second.first().first)
            } else {
                // plusieurs feuilles : l'utilisateur choisit laquelle importer
                rows = null
            }
        }
    }

    val queueFiles: (List<Uri>) -> Unit = { ok ->
        queue = ok; currentIndex = 0; totalImported = 0
        sheets = null; rows = null
        loadUri(ok[0], 0)
    }

    LaunchedEffect(Unit) {
        initialUris?.takeIf { it.isNotEmpty() }?.let { ok ->
            queue = ok; currentIndex = 0; totalImported = 0
            loadUri(ok[0], 0)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val ok = uris.filter {
            val n = displayName(it).lowercase()
            n.endsWith(".xlsx") || n.endsWith(".csv") || n.endsWith(".tsv")
        }
        if (ok.isEmpty()) {
            AppToast.post("Aucun tableur sélectionné (.xlsx, .csv, .tsv)")
            onClose(0)
            return@rememberLauncherForActivityResult
        }
        if (ok.size != uris.size) AppToast.post("Certains fichiers ignorés (format non supporté)")
        queueFiles(ok)
    }

    fun goNext() {
        val next = currentIndex + 1
        sheets = null; rows = null
        dupAck = false; showDupGuard = false
        if (next < queue.size) { currentIndex = next; loadUri(queue[next], next) } else onClose(totalImported)
    }

    // ---------- Écran : sélection de fichier ----------
    if (sheets == null && rows == null) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(modifier = Modifier.size(48.dp).align(Alignment.Start), onClick = { onClose(totalImported) }) {
                    Icon(Icons.Default.Close, contentDescription = "Fermer")
                }
                Spacer(Modifier.weight(1f))
                Text(if (loading) "Lecture du fichier…" else "Importer des fichiers dans la base",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Choisis un ou plusieurs fichiers .xlsx / .csv. L'import cible la table de ton choix : tu peux mapper, créer des champs, ou importer toutes les colonnes.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { picker.launch("*/*") }, enabled = !loading) { Text("Choisir des fichiers…") }
                Spacer(Modifier.weight(1f))
            }
        }
        return
    }

    // ---------- Écran : choix de la feuille ----------
    if (rows == null) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(modifier = Modifier.size(48.dp), onClick = { onClose(totalImported) }) { Icon(Icons.Default.Close, contentDescription = "Fermer") }
                    Text("$currentName — ${sheets?.size ?: 0} feuilles", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                Text("Quelle feuille importer ?", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn {
                    items(sheets ?: emptyList()) { (name, data) ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                            val t = currentTable ?: tables.firstOrNull()
                            if (t != null && tableId == null) tableId = t.id
                            resetMappingFor(t, sheets!!, name)
                        }) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, fontWeight = FontWeight.SemiBold)
                                    Text("${data.size} lignes · ${data.maxOfOrNull { it.size } ?: 0} colonnes",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ChevronRight, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val currentRows = rows!!
    val table = currentTable
    val fields = table?.fields ?: emptyList()
    val mappedCount = mapping.values.count { it != IGNORE }
    val unmappedCols = (0 until tableWidth).filter { (mapping[it] ?: IGNORE) == IGNORE && currentRows.drop(headerRowIndex + 1).any { r -> r.getOrElse(it) { "" }.isNotBlank() } }

            fun doImport(t: TableDef) {
                val finalMapping = mapping.toMutableMap()
                if (importUnmapped) {
                    unmappedCols.forEach { col ->
                        val label = headerLabels.getOrElse(col) { "" }.ifBlank { "Colonne ${colLetter(col)}" }
                        val existing = BaseSchema.all(context).find { it.id == t.id }?.fields
                            ?.firstOrNull { normHeaderEq(it.label, label) }
                        val field = existing ?: BaseSchema.addField(context, t.id, label, FieldType.TEXT)
                        if (field != null) finalMapping[col] = field.id
                    }
                }
                val clean = finalMapping.filterValues { it != IGNORE }
                // construire les lignes (id champ -> valeur)
                val outRows = currentRows.drop(headerRowIndex + 1)
                    .filter { r -> r.any { it.isNotBlank() } }
                    .map { r ->
                        buildMap {
                            for ((col, fieldId) in clean) {
                                val v = r.getOrElse(col) { "" }.trim()
                                if (v.isNotEmpty()) put(fieldId, v)
                            }
                        }
                    }
                    .filter { it.isNotEmpty() }
                val (added, updated) = BaseTable.upsertByKey(context, BaseSchema.table(context, t.id)!!, outRows)
                ImportProfiles2.save(context, t.id, signature, headerLabels, clean)
                tableNonce++
                totalImported += added + updated
                AppToast.post("Table « ${t.label} » : +$added ligne(s), $updated mise(s) à jour")
                goNext()
            }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Import — $currentName", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sheetName.isNotBlank()) Text("Feuille : $sheetName", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(modifier = Modifier.size(48.dp), onClick = { onClose(totalImported) }) { Icon(Icons.Default.Close, contentDescription = "Annuler l'import") }
        }

        // --- Choix de la table cible ---
        Text("Table cible", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tables.forEach { t ->
                FilterChip(selected = t.id == table?.id, onClick = {
                    tableId = t.id
                    context.getSharedPreferences("wo_prefs", android.content.Context.MODE_PRIVATE).edit().putString("import_default_table_id", t.id).apply()
                    resetMappingFor(t, sheets ?: listOf(sheetName to currentRows), sheetName)
                }, label = { Text(t.label) })
            }
            FilterChip(selected = false, onClick = { showNewTable = true }, label = { Text("＋ Table") })
        }

        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(
                "Table « ${table?.label ?: "—"} » : $mappedCount/$tableWidth colonne(s) assignée(s), ${unmappedCols.size} non assignée(s). « Ignorer » = colonne non importée.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp)
            )
        }
        Text("${currentRows.size - headerRowIndex - 1} lignes · en-tête ligne ${headerRowIndex + 1}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))

        LazyColumn(Modifier.weight(1f)) {
            items(tableWidth) { col ->
                val fieldKey = mapping[col] ?: IGNORE
                val unmapped = fieldKey == IGNORE
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("${colLetter(col)} — « ${headerLabels.getOrElse(col) { "" }} »",
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            currentRows.drop(headerRowIndex + 1).take(3).joinToString("  |  ") { it.getOrElse(col) { "" } },
                            style = MaterialTheme.typography.bodySmall, maxLines = 2,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                        if (unmapped) Text("non assignée", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    ColumnFieldDropdown(table = table, currentKey = fieldKey, onPick = { key ->
                        if (key == "__new__") { newFieldForCol = col; newFieldName = headerLabels.getOrElse(col) { "" }; newFieldType = FieldType.TEXT }
                        else mapping = mapping.toMutableMap().apply { this[col] = key }
                    })
                }
                HorizontalDivider()
            }
        }

        if (unmappedCols.isNotEmpty()) {
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = importUnmapped, onCheckedChange = { importUnmapped = it })
                Text("Importer aussi les ${unmappedCols.size} colonne(s) non assignée(s) en créant les champs correspondants",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.clickable { importUnmapped = !importUnmapped })
            }
        }

        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { goNext() }, modifier = Modifier.weight(1f)) { Text("Ignorer ce fichier") }
            Button(onClick = {
                val t = table ?: return@Button
                // Garde-fou doublons : clé existante mais colonne clé non mappée → confirmation explicite
                val keyField = t.fields.firstOrNull { it.key }
                val keyMapped = keyField != null && mapping.values.contains(keyField.id)
                if (!dupAck && (keyField == null || !keyMapped)) { showDupGuard = true; return@Button }
                doImport(t)
            }, modifier = Modifier.weight(1f), enabled = table != null) { Text("Importer ${currentRows.size - headerRowIndex - 1} lignes") }
        }
    }

    // --- Garde-fou doublons (ré-import sans clé) ---
    if (showDupGuard) {
        AlertDialog(
            onDismissRequest = { showDupGuard = false },
            title = { Text("Importer sans clé de jointure ?") },
            text = { Text("Cette table n'a pas de champ clé mappé : réimporter ce fichier créera des lignes en double. Continuer quand même ?") },
            confirmButton = { TextButton(onClick = { showDupGuard = false; dupAck = true; table?.let { doImport(it) } }) { Text("Importer quand même") } },
            dismissButton = { TextButton(onClick = { showDupGuard = false }) { Text("Annuler") } },
        )
    }

    // --- Création de champ à la volée ---
    newFieldForCol?.let { col ->
        AlertDialog(
            onDismissRequest = { newFieldForCol = null },
            title = { Text("Nouveau champ dans « ${table?.label} »") },
            text = {
                Column {
                    OutlinedTextField(value = newFieldName, onValueChange = { newFieldName = it },
                        singleLine = true, label = { Text("Libellé du champ") }, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), newFieldName) })
                    Spacer(Modifier.height(8.dp))
                    ExposedDropdownMenuBox(expanded = typeOpen, onExpandedChange = { typeOpen = it }) {
                        OutlinedTextField(value = newFieldType.label, onValueChange = {}, readOnly = true,
                            label = { Text("Type") }, modifier = Modifier.menuAnchor(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), newFieldType.label) })
                        ExposedDropdownMenu(expanded = typeOpen, onDismissRequest = { typeOpen = false }) {
                            FieldType.entries.forEach { t ->
                                DropdownMenuItem(text = { Text(t.label) }, onClick = { newFieldType = t; typeOpen = false })
                            }
                        }
                    }
                    Text("Le champ sera ajouté au modèle de la table et réutilisable partout.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val t = table
                    val label = newFieldName.trim()
                    if (t != null && label.isNotEmpty()) {
                        val f = BaseSchema.addField(context, t.id, label, newFieldType)
                        if (f != null) mapping = mapping.toMutableMap().apply { this[col] = f.id }
                        tableNonce++
                    }
                    newFieldForCol = null
                }) { Text("Créer et assigner") }
            },
            dismissButton = { TextButton(onClick = { newFieldForCol = null }) { Text("Annuler") } }
        )
    }

    // --- Création de table à la volée ---
    if (showNewTable) {
        AlertDialog(
            onDismissRequest = { showNewTable = false },
            title = { Text("Nouvelle table") },
            text = {
                OutlinedTextField(value = newTableName, onValueChange = { newTableName = it },
                    singleLine = true, label = { Text("Nom (ex. Machines, Contrats…)") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), newTableName) })
            },
            confirmButton = {
                TextButton(onClick = {
                    val t = BaseSchema.addTable(context, newTableName)
                    tableNonce++
                    tableId = t.id
                    sheets?.let { resetMappingFor(t, it, sheetName) }
                    showNewTable = false; newTableName = ""
                }, enabled = newTableName.isNotBlank()) { Text("Créer") }
            },
            dismissButton = { TextButton(onClick = { showNewTable = false }) { Text("Annuler") } }
        )
    }
}

private fun normHeaderEq(a: String, b: String): Boolean {
    fun n(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9]+"), "")
    return n(a) == n(b)
}

/** Dropdown de choix du champ cible d'une colonne. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnFieldDropdown(table: TableDef?, currentKey: String, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    fun match(label: String) = filter.isBlank() || label.lowercase().contains(filter.trim().lowercase())
    val currentLabel = when {
        currentKey == IGNORE -> "— Ignorer —"
        else -> table?.fields?.find { it.id == currentKey }?.label ?: "— Ignorer —"
    }
    Box {
        OutlinedButton(onClick = { filter = ""; expanded = true }, enabled = table != null) {
            Text(currentLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 380.dp)) {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it }, singleLine = true,
                    placeholder = { Text("Rechercher un champ…") },
                    modifier = Modifier.width(260.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                        trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), filter) })
                DropdownMenuItem(text = { Text("— Ignorer —") }, onClick = { onPick(IGNORE); expanded = false })
                (table?.fields ?: emptyList()).filter { match(it.label) }.forEach { f ->
                    DropdownMenuItem(
                        text = { Text(f.label + if (f.key) " 🔑" else "") },
                        onClick = { onPick(f.id); expanded = false },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("＋ Nouveau champ…", color = MaterialTheme.colorScheme.primary) },
                    onClick = { onPick("__new__"); expanded = false },
                )
            }
        }
    }
}
