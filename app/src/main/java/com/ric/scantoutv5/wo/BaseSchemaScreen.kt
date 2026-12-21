package com.ric.scantoutv5.wo

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ric.scantoutv5.CopyIconButton
import com.ric.scantoutv5.AppToast

/** Éditeur du modèle de base : tables, champs, clés. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BaseSchemaScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var revision by remember { mutableStateOf(0) }
    val tables = remember(revision) { BaseSchema.all(context) }
    var editingTableId by remember { mutableStateOf<String?>(null) }
    var showNewTable by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<TableDef?>(null) }
    val editing = tables.find { it.id == editingTableId }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onClose) { Icon(Icons.Outlined.Close, contentDescription = "Fermer") }
            Text("Modèle de base", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (editing == null) {
                TextButton(onClick = { showNewTable = true }) { Text("+ Table") }
            }
        }

        if (editing == null) {
            Text(
                "Chaque table définit sa propre structure. Les fichiers importés peuvent étendre une table (nouvelles colonnes) après confirmation.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(Modifier.padding(horizontal = 8.dp)) {
                items(tables, key = { it.id }) { t ->
                    val editable = !t.auto
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).then(if (editable) Modifier.clickable { editingTableId = t.id } else Modifier)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(if (t.auto) "⚙ ${t.label}" else t.label, fontWeight = FontWeight.SemiBold)
                                }
                                Text(t.fields.joinToString(" · ") { it.label }.ifBlank { "Aucun champ" },
                                    style = MaterialTheme.typography.bodySmall, maxLines = 2,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(if (t.auto) "Table automatique — alimentée par les captures OCR" else "${BaseTable.all(context, t.id).size} ligne(s)${if (t.source != null) " · liée à un classeur" else ""}${if (t.readOnly) " · 🔒 lecture seule" else ""}",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Icon(if (t.auto) Icons.Outlined.Lock else Icons.Outlined.ChevronRight, contentDescription = null)
                        }
                    }
                }
            }
        } else {
            TableEditor(
                table = editing,
                onBack = { editingTableId = null; revision++ },
                onChanged = { revision++ },
                onDelete = { deleteTarget = editing },
            )
        }
    }

    if (showNewTable) {
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewTable = false },
            title = { Text("Nouvelle table") },
            text = { OutlinedTextField(value = label, onValueChange = { label = it }, singleLine = true, label = { Text("Nom de la table") }, placeholder = { Text("ex. Machines") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), label) }) },
            confirmButton = { TextButton(onClick = { BaseSchema.addTable(context, label); showNewTable = false; revision++ }, enabled = label.isNotBlank()) { Text("Créer") } },
            dismissButton = { TextButton(onClick = { showNewTable = false }) { Text("Annuler") } },
        )
    }
    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Supprimer la table ?") },
            text = { Text("« ${t.label} » et ses ${BaseTable.all(context, t.id).size} ligne(s) seront supprimées définitivement. Les jetons liés à cette table dans les modèles seront marqués « orphelins » dans le mapping (rien n'est perdu côté modèle).") },
            confirmButton = { TextButton(onClick = {
                val res = BaseSchema.deleteTable(context, t.id)
                res.refusal?.let { AppToast.post(it) }
                deleteTarget = null
                if (res.succeeded) editingTableId = null
                revision++
            }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Annuler") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TableEditor(table: TableDef, onBack: () -> Unit, onChanged: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val locked = table.auto
    var name by remember(table.id) { mutableStateOf(table.label) }
    var showAddField by remember { mutableStateOf(false) }
    var confirmEditMode by remember(table.id) { mutableStateOf(false) }
    var confirmForget by remember(table.id) { mutableStateOf(false) }

    // Lier un classeur déjà présent à une table existante : c'est le geste qui manquait — sans
    // lui, une table ne pouvait provenir d'un fichier qu'en le réimportant.
    val pickWorkbook = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            val persistable = runCatching {
                context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
            }.getOrDefault(false)
            val displayName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()
            BaseSchema.setSource(context, table.id, TableSource(
                type = TableSource.TYPE_SAF,
                uri = uri.toString(),
                displayName = displayName,
                persistable = persistable,
            ))
            // Par défaut la table liée est en lecture seule : l'app n'écrit jamais dans le classeur.
            BaseSchema.setReadOnly(context, table.id, true)
            onChanged()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour") }
            OutlinedTextField(
                value = name, onValueChange = { name = it; if (!locked) { BaseSchema.renameTable(context, table.id, it); onChanged() } },
                modifier = Modifier.weight(1f), singleLine = true, label = { Text("Nom de la table") }, readOnly = locked,
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), name) })
            // Seule une table automatique (gérée par l'app) échappe à la suppression.
            if (!locked) {
                IconButton(modifier = Modifier.size(48.dp), onClick = onDelete) { Icon(Icons.Outlined.DeleteOutline, contentDescription = "Supprimer la table", tint = MaterialTheme.colorScheme.error) }
            }
        }
        // Liaison à un fichier : provenance + lecture seule
        Row(
            Modifier.fillMaxWidth().toggleable(value = table.readOnly, onValueChange = { want ->
                if (want) { BaseSchema.setReadOnly(context, table.id, true); onChanged() } else confirmEditMode = true
            }).padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = table.readOnly, onCheckedChange = null)
            Column(Modifier.weight(1f)) {
                Text("Lecture seule", fontWeight = FontWeight.SemiBold)
                Text(
                    if (table.source != null) "Table liée : aucune saisie autorisée. L'app n'écrit jamais dans le classeur."
                    else "Aucune saisie autorisée dans cette table.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        table.source?.let { src ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Source : ${src.displayName ?: "classeur"}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (src.type == TableSource.TYPE_LINK) "Lien de partage (jamais réécrit par l'app)"
                        else "Fichier OneDrive / local (jamais réécrit par l'app)",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // État de la sonde : dit si le classeur a changé ailleurs, sans jamais le modifier.
                    val st = table.sync?.lastCheckStatus
                    val at = table.sync?.lastCheckAt ?: 0L
                    if (st != null || at != 0L) {
                        val quand = if (at == 0L) "jamais contrôlé"
                        else "contrôlé le " + java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE)
                            .format(java.util.Date(at))
                        val quoi = when (st) {
                            "changed" -> "modifié ailleurs, à actualiser"
                            "failed" -> "contrôle impossible"
                            "unknown" -> "métadonnées indisponibles"
                            else -> "à jour"
                        }
                        Text("$quand · $quoi", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
                TextButton(onClick = { confirmForget = true }) { Text("Oublier la source…") }
            }
        }
        if (table.source == null && !locked) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Aucun classeur lié : la table ne se recharge pas toute seule.",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {
                    pickWorkbook.launch(arrayOf(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "application/vnd.ms-excel",
                        "text/csv",
                        "text/comma-separated-values",
                        "text/plain",
                    ))
                }) { Text("Lier un classeur…") }
            }
        }
        Text("Champs — clé de jointure conseillée : SN (même nom de champ clé dans les tables liées)",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp).navigationBarsPadding()) {
            items(table.fields, key = { it.id }) { f ->
                if (locked) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.label, modifier = Modifier.weight(1f))
                        Text(f.type.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (f.key) Icon(Icons.Outlined.Key, contentDescription = "Clé de jointure", tint = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    FieldRow(table, f, onChanged)
                }
            }
            if (!locked) item {
                TextButton(onClick = { showAddField = true }, modifier = Modifier.padding(vertical = 4.dp)) {
                    Icon(Icons.Outlined.Add, contentDescription = null); Text("Ajouter un champ")
                }
            } else item {
                Text("Table automatique : la structure et les lignes sont gérées par l'app (synchronisées à chaque capture).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp))
            }
        }
    }

    // Bascule lecture seule → édition : confirmation explicite (l'app n'écrit jamais dans le classeur).
    if (confirmEditMode) {
        AlertDialog(
            onDismissRequest = { confirmEditMode = false },
            title = { Text("Autoriser la saisie locale ?") },
            text = { Text("La prochaine synchronisation remplacera par les valeurs du fichier les saisies faites dans cette table, et les saisies locales seront écrasées. L'app n'écrit jamais dans le classeur.") },
            confirmButton = {
                TextButton(onClick = { BaseSchema.setReadOnly(context, table.id, false); confirmEditMode = false; onChanged() }) { Text("Autoriser la saisie") }
            },
            dismissButton = { TextButton(onClick = { confirmEditMode = false }) { Text("Annuler") } },
        )
    }
    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Oublier la source ?") },
            text = { Text("La table garde ses lignes actuelles mais ne pourra plus être rechargée depuis ce fichier. La lecture seule est levée (la table devient une table libre). Le classeur n'est pas modifié.") },
            confirmButton = {
                TextButton(onClick = {
                    BaseSchema.setSource(context, table.id, null)
                    BaseSchema.setReadOnly(context, table.id, false)
                    confirmForget = false
                    onChanged()
                }) { Text("Oublier") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Annuler") } },
        )
    }

    if (showAddField) {
        var label by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(FieldType.TEXT) }
        var key by remember { mutableStateOf(false) }
        var typeOpen by remember { mutableStateOf(false) }
        var lookup by remember { mutableStateOf(false) }
        var lookupSrc by remember { mutableStateOf<String?>(null) }
        var lookupOpen by remember { mutableStateOf(false) }
        var addrField by remember { mutableStateOf<String?>(null) }
        var cpField by remember { mutableStateOf<String?>(null) }
        var villeField by remember { mutableStateOf<String?>(null) }
        var computedKind by remember { mutableStateOf("address_full") }
        var formula by remember { mutableStateOf("") }
        var refTarget by remember { mutableStateOf<String?>(null) }
        var refOpen by remember { mutableStateOf(false) }
        val otherTables = BaseSchema.all(context)
        AlertDialog(
            onDismissRequest = { showAddField = false },
            title = { Text("Nouveau champ") },
            text = {
                Column {
                    OutlinedTextField(value = label, onValueChange = { label = it }, singleLine = true, label = { Text("Libellé (ex. Puissance)") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), label) })
                    Spacer(Modifier.height(8.dp))
                    ExposedDropdownMenuBox(expanded = typeOpen, onExpandedChange = { typeOpen = it }) {
                        OutlinedTextField(value = type.label, onValueChange = {}, readOnly = true, label = { Text("Type") }, modifier = Modifier.menuAnchor(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), type.label) })
                        ExposedDropdownMenu(expanded = typeOpen, onDismissRequest = { typeOpen = false }) {
                            FieldType.entries.forEach { t ->
                                DropdownMenuItem(text = { Text(t.label) }, onClick = { type = t; typeOpen = false })
                            }
                        }
                    }
                    Row(Modifier.toggleable(value = key, onValueChange = { key = it }).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = key, onCheckedChange = { key = it })
                        Text("Clé de jointure (ex. SN)")
                    }
                    if (type == FieldType.REFERENCE) {
                        Text("Table liée (les lignes de cette table seront proposées) :", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
                        ExposedDropdownMenuBox(expanded = refOpen, onExpandedChange = { refOpen = it }) {
                            OutlinedTextField(
                                value = otherTables.firstOrNull { it.id == refTarget }?.label ?: "Choisir la table…",
                                onValueChange = {}, readOnly = true, singleLine = true,
                                label = { Text("Table cible") }, modifier = Modifier.fillMaxWidth().menuAnchor().padding(top = 4.dp))
                            ExposedDropdownMenu(expanded = refOpen, onDismissRequest = { refOpen = false }) {
                                otherTables.forEach { t2 ->
                                    DropdownMenuItem(text = { Text(t2.label) }, onClick = { refTarget = t2.id; refOpen = false })
                                }
                            }
                        }
                        if (refTarget == null) Text("Choisis la table vers laquelle ce champ pointe.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (type == FieldType.COMPUTED) {
                        val textFields = table.fields.filter { it.type != FieldType.COMPUTED }
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = computedKind == "address_full", onClick = { computedKind = "address_full" }, label = { Text("Adresse complète") })
                            FilterChip(selected = computedKind == "formula", onClick = { computedKind = "formula" }, label = { Text("Formule libre") })
                        }
                        if (computedKind == "address_full") {
                            Text("« 12 rue X, 75011 Paris » — champ Adresse + CP + Ville", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                            @Composable fun FieldPick(label: String, selected: String?, onPick: (String) -> Unit) {
                                var open by remember { mutableStateOf(false) }
                                Box {
                                    OutlinedButton(onClick = { open = true }, modifier = Modifier.padding(top = 4.dp)) {
                                        Text(label + " : " + (textFields.firstOrNull { it.id == selected }?.label ?: "choisir…"), style = MaterialTheme.typography.labelMedium)
                                    }
                                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                        textFields.forEach { f -> DropdownMenuItem(text = { Text(f.label) }, onClick = { onPick(f.id); open = false }) }
                                    }
                                }
                            }
                            FieldPick("Adresse", addrField) { addrField = it }
                            FieldPick("Code postal", cpField) { cpField = it }
                            FieldPick("Ville", villeField) { villeField = it }
                        } else {
                            Text("Formule libre : texte + {id_champ}. Ex. « {adr}, {cp} {ville} »", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                            OutlinedTextField(
                                value = formula, onValueChange = { formula = it },
                                label = { Text("Formule") }, minLines = 1,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                            Text("Insérer un champ :", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp))
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                textFields.forEach { f ->
                                    AssistChip(onClick = { formula += "{" + f.id + "}" }, label = { Text(f.label, style = MaterialTheme.typography.labelSmall) })
                                }
                            }
                            textFields.filter { it.type == FieldType.REFERENCE }.forEach { rf ->
                                val tgt = rf.refTable?.let { rt -> BaseSchema.table(context, rt) }
                                if (tgt != null) {
                                    Text("Via « ${rf.label} » (→ ${tgt.label}) :", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        tgt.fields.forEach { tf ->
                                            AssistChip(onClick = { formula += "{" + rf.id + "." + tf.id + "}" }, label = { Text("${rf.label} · ${tf.label}", style = MaterialTheme.typography.labelSmall) })
                                        }
                                    }
                                }
                            }
                            val issues = ComputedFields.formulaIssues(context, table, formula)
                            if (formula.isNotBlank()) {
                                if (issues.isNotEmpty()) Text(issues.joinToString("\n"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                else Text("Formule OK — recalculée à chaque affichage et génération.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    if (type == FieldType.VAT) {
                        Row(Modifier.toggleable(value = lookup, onValueChange = { lookup = it }).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = lookup, onCheckedChange = { lookup = it })
                            Text("Recherche auto en ligne (annuaire des entreprises)")
                        }
                        if (lookup) {
                            val candidates = table.fields.filter { it.id != null }
                            Text("Rechercher à partir de :", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp))
                            ExposedDropdownMenuBox(expanded = lookupOpen, onExpandedChange = { lookupOpen = it }) {
                                OutlinedTextField(
                                    value = candidates.firstOrNull { it.id == lookupSrc }?.label ?: "Choisir le champ de recherche…",
                                    onValueChange = {}, readOnly = true, singleLine = true,
                                    label = { Text("Champ source") }, modifier = Modifier.menuAnchor(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), candidates.firstOrNull { it.id == lookupSrc }?.label ?: "Choisir le champ de recherche…") })
                                ExposedDropdownMenu(expanded = lookupOpen, onDismissRequest = { lookupOpen = false }) {
                                    candidates.forEach { f ->
                                        DropdownMenuItem(text = { Text(f.label + if (f.type != FieldType.TEXT) " (${f.type.label})" else "") }, onClick = { lookupSrc = f.id; lookupOpen = false })
                                    }
                                }
                            }
                            if (lookupSrc == null) Text("Choisis le champ qui servira à la recherche (nom, SIREN, SIRET…).", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = {
                val computed = when {
                    type != FieldType.COMPUTED -> null
                    computedKind == "formula" -> ComputedFields.specFormula(formula)
                    else -> ComputedFields.specAddressFull(addrField!!, cpField!!, villeField!!)
                }
                BaseSchema.addField(context, table.id, label, type, key && type != FieldType.COMPUTED, if (type == FieldType.VAT && lookup) lookupSrc else null, computed, if (type == FieldType.REFERENCE) refTarget else null)
                    .refusal?.let { AppToast.post(it) }
                showAddField = false; onChanged()
            }, enabled = label.isNotBlank() && (type != FieldType.VAT || !lookup || lookupSrc != null) &&
                (type != FieldType.REFERENCE || refTarget != null) &&
                (type != FieldType.COMPUTED ||
                 (computedKind == "address_full" && addrField != null && cpField != null && villeField != null) ||
                 (computedKind == "formula" && formula.isNotBlank() && ComputedFields.formulaIssues(context, table, formula).isEmpty()))) { Text("Ajouter") } },
            dismissButton = { TextButton(onClick = { showAddField = false }) { Text("Annuler") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldRow(table: TableDef, field: FieldDef, onChanged: () -> Unit) {
    val context = LocalContext.current
    var typeOpen by remember { mutableStateOf(false) }
    Column {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = field.label,
            onValueChange = { BaseSchema.updateField(context, table.id, field.id, label = it); onChanged() },
            modifier = Modifier.weight(1f), singleLine = true, label = { Text(if (field.key) "Champ clé" else "Champ") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), field.label) })
        Spacer(Modifier.width(6.dp))
        Box {
            OutlinedButton(onClick = { typeOpen = true }) { Text(field.type.label) }
            DropdownMenu(expanded = typeOpen, onDismissRequest = { typeOpen = false }) {
                FieldType.entries.forEach { t ->
                    DropdownMenuItem(text = { Text(t.label) }, onClick = { BaseSchema.updateField(context, table.id, field.id, type = t); typeOpen = false; onChanged() })
                }
            }
        }
        if (field.type == FieldType.REFERENCE) {
            var refEditOpen by remember { mutableStateOf(false) }
            val allTables = BaseSchema.all(context)
            Box {
                OutlinedButton(onClick = { refEditOpen = true }) {
                    Text(allTables.firstOrNull { it.id == field.refTable }?.label ?: "?", maxLines = 1, style = MaterialTheme.typography.bodySmall)
                }
                DropdownMenu(expanded = refEditOpen, onDismissRequest = { refEditOpen = false },
                        modifier = Modifier.heightIn(max = 420.dp)) {
                    // Les propositions d'abord : les valeurs réelles du champ départagent, pas le
                    // libellé seul. Une proposition n'est jamais appliquée d'office, elle se touche.
                    val props = remember(refEditOpen, field.id) {
                        if (!refEditOpen) emptyList() else {
                            val valeurs = BaseTable.all(context, table.id)
                                .mapNotNull { it.values[field.id]?.trim() }.filter { it.isNotEmpty() }
                            val index = allTables.mapNotNull { t2 ->
                                if (t2.id == table.id) return@mapNotNull null
                                val cle = t2.fields.firstOrNull { it.key } ?: t2.fields.firstOrNull()
                                    ?: return@mapNotNull null
                                val v = BaseTable.all(context, t2.id).mapNotNull { it.values[cle.id]?.trim() }
                                if (v.isEmpty()) return@mapNotNull null
                                LinkSuggest.Index(t2.id, t2.label, cle.id, cle.label, v.distinct().take(400))
                            }
                            LinkSuggest.rank(field.label, valeurs, index, table.id)
                        }
                    }
                    if (props.isNotEmpty()) {
                        Text("Proposé pour « ${field.label} »",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                        props.forEach { c ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("${c.tableLabel} · ${c.fieldLabel}")
                                        Text(c.reason(), style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                onClick = {
                                    // Une liaison vers une table vise sa clé : la colonne proposée
                                    // est celle dont les valeurs correspondent.
                                    BaseSchema.updateField(
                                        context, table.id, field.id,
                                        refTable = c.tableId, setRefTable = true,
                                    )
                                    refEditOpen = false; onChanged()
                                },
                            )
                        }
                        HorizontalDivider()
                    }
                    allTables.forEach { t2 ->
                        DropdownMenuItem(text = { Text(t2.label) }, onClick = {
                            BaseSchema.updateField(context, table.id, field.id, refTable = t2.id, setRefTable = true); refEditOpen = false; onChanged()
                        })
                    }
                }
            }
        }
        if (field.type != FieldType.COMPUTED) {
            IconButton(modifier = Modifier.size(48.dp), onClick = { BaseSchema.updateField(context, table.id, field.id, key = !field.key); onChanged() }) {
                Icon(Icons.Outlined.Key, contentDescription = "Clé de jointure",
                    tint = if (field.key) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
            }
        }
        IconButton(modifier = Modifier.size(48.dp), onClick = {
            BaseSchema.deleteField(context, table.id, field.id).refusal?.let { AppToast.post(it) }
            onChanged()
        }) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Supprimer le champ", tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f))
        }
    }
    if (field.type == FieldType.COMPUTED) {
        Text("ƒ " + ComputedFields.describe(field.computed) + " — valeur calculée automatiquement, non modifiable",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp, bottom = 2.dp))
    }
    if (field.type == FieldType.VAT) {
        val candidates = table.fields.filter { it.id != field.id && it.type != FieldType.VAT }
        var srcOpen by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 2.dp)) {
            Text("Recherche auto en ligne (nom/SIREN)", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Switch(
                checked = field.lookup != null,
                enabled = candidates.isNotEmpty(),
                onCheckedChange = { on ->
                    val def = if (on) (candidates.firstOrNull { it.id == "name" }?.id ?: candidates.first().id) else null
                    BaseSchema.updateField(context, table.id, field.id, setLookup = true, lookup = def)
                    onChanged()
                }
            )
        }
        if (field.lookup != null) {
            val srcLabel = candidates.firstOrNull { it.id == field.lookup }?.label ?: field.lookup
            Box(Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                OutlinedButton(onClick = { srcOpen = true }) { Text("Source de recherche : $srcLabel ⏷", style = MaterialTheme.typography.labelMedium) }
                DropdownMenu(expanded = srcOpen, onDismissRequest = { srcOpen = false }) {
                    candidates.forEach { c ->
                        DropdownMenuItem(text = { Text(c.label) }, onClick = {
                            BaseSchema.updateField(context, table.id, field.id, setLookup = true, lookup = c.id)
                            srcOpen = false; onChanged()
                        })
                    }
                }
            }
            Text("🌐 TVA remplie à la génération du WO via « $srcLabel »",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp, bottom = 2.dp))
        }
    }
    }
}
