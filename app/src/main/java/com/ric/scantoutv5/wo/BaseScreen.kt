package com.ric.scantoutv5.wo

import com.ric.scantoutv5.BackgroundWork

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import android.os.Handler
import android.os.Looper
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ric.scantoutv5.CopyIconButton
import com.ric.scantoutv5.AppToast

private fun lastSyncLabel(ts: Long): String =
    if (ts <= 0L) "jamais synchronisé"
    else runCatching {
        java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(java.util.Date(ts))
    }.getOrDefault("—")

/** Base locale : navigation entre les tables du modèle, édition des lignes, import. */
@Composable
fun BaseScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    var revision by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var editingRow by remember { mutableStateOf<BaseRow?>(null) }
    var pendingLinkedEdit by remember { mutableStateOf<BaseRow?>(null) }
    var editWarnAcked by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<BaseRow?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var showSchema by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var importReloadTableId by remember { mutableStateOf<String?>(null) }

    val tables = remember(revision) { BaseSchema.all(context) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    val table = tables.find { it.id == selectedId } ?: tables.firstOrNull()
    val isAuto = table?.auto == true
    val readOnly = table?.readOnly == true
    val source = table?.source

    if (showSchema) {
        BaseSchemaScreen(onClose = { showSchema = false; revision++ })
        return
    }
    if (showImport) {
        ImportFlow(
            onClose = { showImport = false; importReloadTableId = null; revision++ },
            reloadTableId = importReloadTableId,
        )
        return
    }

    val rows = remember(table?.id, revision) { table?.let { BaseTable.all(context, it.id) } ?: emptyList() }
    val filtered = remember(rows, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) rows else rows.filter { r -> r.values.values.any { it.lowercase().contains(q) } }
    }

    // Édition : une table liée non lecture seule exige une confirmation explicite (une fois par écran).
    val requestEdit: (BaseRow) -> Unit = { row ->
        if (source != null && !readOnly && !editWarnAcked) pendingLinkedEdit = row else editingRow = row
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Fermer") }
            Text("Base locale", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${rows.size} ligne(s)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Onglets tables
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tables.forEach { t ->
                FilterChip(selected = t.id == table?.id, onClick = { selectedId = t.id }, label = { Text(if (t.auto) t.label + " ⚙" else t.label) })
            }
        }
        // Badge lecture seule
        if (readOnly) {
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                Text(
                    if (source != null) "🔒 lecture seule — liée au fichier" else "🔒 Lecture seule : aucune saisie",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        // Provenance + rechargement (sans picker)
        if (source != null) {
            val canReload = source.type == TableSource.TYPE_LINK || source.persistable
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Fichier : ${source.displayName ?: "classeur"}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    Text("Dernier import : ${lastSyncLabel(source.lastSyncAt)}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(
                    onClick = {
                        importReloadTableId = table?.id
                        showImport = true
                    },
                    enabled = canReload && table != null,
                ) { Text("Recharger") }
            }
            if (!canReload) {
                Text("« Recharger » désactivé : la permission de lecture n'a pas été conservée par le fournisseur. Repasse par « Importer → OneDrive / SharePoint » pour la rétablir.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Rechercher dans la table…") },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics { contentDescription = "Rechercher dans la table" },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), query) })
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(filtered, key = { it.id }) { row ->
                val cols = table?.fields ?: emptyList()
                val effective = table?.let { ComputedFields.effectiveValues(it, row.values, context) } ?: row.values
                val primaryField = cols.firstOrNull { it.key } ?: cols.firstOrNull()
                val primary = primaryField?.let { effective[it.id] }.orEmpty().ifBlank { table?.label ?: "(sans nom)" }
                val localMark = if (row.localEdit && source != null) "✎ saisi localement" else ""
                val secondary = (listOfNotNull(localMark.takeIf { it.isNotBlank() }) + cols.filter { it.id != primaryField?.id }
                    .mapNotNull { effective[it.id]?.replace('\n', ' ')?.trim()?.takeIf { v -> v.isNotBlank() }?.let { v -> "${it.label} : $v" } })
                    .take(3).joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(enabled = !readOnly && (!isAuto || (table?.manualRows == true))) { requestEdit(row) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(primary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (secondary.isNotBlank()) Text(secondary, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!readOnly && (!isAuto || table?.manualRows == true)) {
                        IconButton(modifier = Modifier.size(48.dp), onClick = { requestEdit(row) }) { Icon(Icons.Outlined.Edit, contentDescription = "Modifier") }
                    }
                    if (!readOnly && !isAuto) {
                        IconButton(modifier = Modifier.size(48.dp), onClick = { deleteTarget = row }) { Icon(Icons.Outlined.DeleteOutline, contentDescription = "Supprimer", tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f)) }
                    }
                }
            }
            if (filtered.isEmpty()) {
                item {
                    Text(
                        if (table == null) "Aucune table. Crée-en une dans « Modèle »." else if (table.auto) "Table automatique : synchronisée à chaque capture (bouton ↻)." else if (readOnly) "Aucune ligne. Table en lecture seule — utilise « Recharger » pour la remplir depuis le fichier." else "Aucune ligne dans « ${table.label} ». Utilise « Importer ».",
                        modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        Surface(
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { importReloadTableId = null; showImport = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Importer", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = { showSchema = true },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Modèle", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
                IconButton(modifier = Modifier.size(48.dp), onClick = {
                    BackgroundWork.submit("ocr-sync") {
                        val n = OcrCapturesSync.sync(context)
                        Handler(Looper.getMainLooper()).post {
                            AppToast.post("$n capture(s) synchronisée(s)")
                            revision++
                        }
                    }
                }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Synchroniser OCR", tint = MaterialTheme.colorScheme.primary)
                }
                if (table != null && !readOnly && (!isAuto || table.manualRows)) {
                    FilledTonalButton(
                        onClick = {
                            val t = table
                            val now = System.currentTimeMillis()
                            val r = BaseRow(BaseRow.newId(), t.fields.associate { it.id to "" }, now, now)
                            BaseTable.saveAll(context, t.id, BaseTable.all(context, t.id) + r)
                            revision++
                            requestEdit(r)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Ligne", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (!readOnly && !isAuto) {
                    IconButton(modifier = Modifier.size(48.dp), 
                        onClick = { confirmClear = true },
                        enabled = table != null,
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Vider la table", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    // ---- Confirmation avant saisie locale sur une table liée ----
    pendingLinkedEdit?.let { row ->
        AlertDialog(
            onDismissRequest = { pendingLinkedEdit = null },
            title = { Text("Éditer une table liée ?") },
            text = { Text("Cette table est liée à « ${source?.displayName ?: "un classeur"} ». La prochaine synchronisation remplacera par les valeurs du fichier toute saisie faite ici. L'app ne modifie jamais le classeur.\n\nLes lignes saisies ici sont marquées « ✎ saisi localement ».") },
            confirmButton = {
                TextButton(onClick = { pendingLinkedEdit = null; editWarnAcked = true; editingRow = row }) { Text("Continuer") }
            },
            dismissButton = { TextButton(onClick = { pendingLinkedEdit = null }) { Text("Annuler") } },
        )
    }

    // ---- Édition d'une ligne (générée depuis le modèle) ----
    editingRow?.let { row ->
        val t = table ?: return@let
        if (readOnly) return@let
        val draft = remember(row.id) { mutableMapOf<String, String>().apply { putAll(row.values) } }
        var tick by remember { mutableStateOf(0) }
        AlertDialog(
            onDismissRequest = { editingRow = null },
            title = { Text("Modifier la ligne") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    tick // force recomposition
                    val effective = ComputedFields.effectiveValues(t, draft, context)
                    t.fields.forEach { f ->
                        if (f.type == FieldType.COMPUTED) {
                            OutlinedTextField(
                                value = effective[f.id].orEmpty().replace('\n', ' '),
                                onValueChange = {}, readOnly = true, enabled = false,
                                label = { Text(f.label + " (calculé)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
                        } else if (f.type == FieldType.REFERENCE) {
                            val target = f.refTable?.let { BaseSchema.table(context, it) }
                            val targetRows = remember(f.id, revision) { target?.let { t2 -> BaseTable.all(context, t2.id) } ?: emptyList() }
                            val currentId = draft[f.id] ?: ""
                            val currentLabel = target?.let { t2 -> targetRows.firstOrNull { it.id == currentId }?.let { r -> ComputedFields.effectiveValues(t2, r.values, context).let { eff -> (t2.fields.firstOrNull { it.key }?.let { k -> eff[k.id] }?.takeIf { it.isNotBlank() } ?: eff.values.firstOrNull { it.isNotBlank() } ?: r.id.take(6)) } } } ?: if (currentId.isBlank()) "" else "(référence introuvable)"
                            var refOpen by remember(f.id) { mutableStateOf(false) }
                            Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                OutlinedTextField(
                                    value = currentLabel.ifBlank { "— choisir —" },
                                    onValueChange = {}, readOnly = true, singleLine = true,
                                    label = { Text(f.label) },
                                    modifier = Modifier.fillMaxWidth().clickable { refOpen = true },
                                    trailingIcon = { IconButton(modifier = Modifier.size(48.dp), onClick = { refOpen = true }) { Icon(Icons.Outlined.ArrowDropDown, contentDescription = "Ouvrir la liste") } })
                                DropdownMenu(expanded = refOpen, onDismissRequest = { refOpen = false }) {
                                    DropdownMenuItem(text = { Text("— aucune —") }, onClick = { draft[f.id] = ""; tick++; refOpen = false })
                                    targetRows.forEach { r ->
                                        val eff = ComputedFields.effectiveValues(target!!, r.values, context)
                                        val keyField = target.fields.firstOrNull { it.key } ?: target.fields.firstOrNull()
                                        val lbl = keyField?.let { eff[it.id] }?.takeIf { it.isNotBlank() } ?: eff.values.firstOrNull { it.isNotBlank() } ?: r.id.take(6)
                                        DropdownMenuItem(text = { Text(lbl) }, onClick = { draft[f.id] = r.id; tick++; refOpen = false })
                                    }
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = (draft[f.id] ?: "").replace('\n', ' '),
                                onValueChange = { draft[f.id] = it.replace('\n', ' '); tick++ },
                                label = { Text(f.label + if (f.key) " (clé)" else "") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), (draft[f.id] ?: "").replace('\n', ' ')) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val computedIds = t.fields.filter { it.type == FieldType.COMPUTED }.map { it.id }.toSet()
                    val cleaned = draft.filterKeys { it !in computedIds }.mapValues { it.value.replace('\n', ' ').trim() }.filterValues { it.isNotBlank() }
                    val linked = t.source != null
                    val rows2 = BaseTable.all(context, t.id).map { r ->
                        if (r.id == row.id) r.copy(values = cleaned, updatedAt = System.currentTimeMillis(), localEdit = r.localEdit || linked) else r
                    }
                    BaseTable.saveAll(context, t.id, rows2)
                    revision++; editingRow = null
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { editingRow = null }) { Text("Annuler") } },
        )
    }

    deleteTarget?.let { row ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Supprimer cette ligne ?") },
            text = { Text(table?.fields?.firstOrNull { it.key }?.let { row.values[it.id] } ?: "Ligne") },
            confirmButton = {
                TextButton(onClick = { table?.let { BaseTable.delete(context, it.id, row.id) }; revision++; deleteTarget = null }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Annuler") } },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Vider « ${table?.label} » ?") },
            text = { Text("Les ${rows.size} ligne(s) seront supprimées définitivement. Les autres tables et le schéma sont conservés.") },
            confirmButton = {
                TextButton(onClick = { table?.let { BaseTable.saveAll(context, it.id, emptyList()) }; revision++; confirmClear = false }) { Text("Vider") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Annuler") } },
        )
    }
}
