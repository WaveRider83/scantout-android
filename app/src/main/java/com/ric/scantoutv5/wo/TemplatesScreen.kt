package com.ric.scantoutv5.wo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private fun displayName(ctx: Context, uri: Uri): String {
    val fallback = uri.lastPathSegment?.substringAfterLast('/') ?: "modele.docx"
    return runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: fallback
}

@Composable
fun TemplatesScreen(
    onClose: () -> Unit,
    onGenerate: ((TemplateInfo) -> Unit)? = null,
) {
    val context = LocalContext.current
    BackHandler { onClose() }
    var templates by remember { mutableStateOf(TemplateStore.list(context)) }
    var editing by remember { mutableStateOf<TemplateInfo?>(null) }
    var deleteTarget by remember { mutableStateOf<TemplateInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = displayName(context, uri)
            val imported = TemplateStore.importTemplate(context, uri, name)
            if (imported == null) {
                error = "Échec : ce fichier n'est pas un .docx lisible."
            } else {
                error = null
                templates = TemplateStore.list(context)
            }
        }
    }

    var tokenEditing by remember { mutableStateOf<TemplateInfo?>(null) }

    // ---- Éditeur de jetons (plein écran) ----
    tokenEditing?.let { t ->
        TokenEditorScreen(
            templateId = t.id,
            templateName = t.name,
            onClose = { tokenEditing = null; templates = TemplateStore.list(context) },
        )
        return
    }

    // ---- Mapping editor (plein écran) ----
    editing?.let { t ->
        TokenMappingEditor(
            template = t,
            onClose = { editing = null },
            onSaved = { templates = TemplateStore.list(context); editing = null },
        )
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Fermer") }
            Text("Modèles de documents", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { importLauncher.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/octet-stream", "*/*")) }) {
                Icon(Icons.Default.Add, contentDescription = "Importer un modèle .docx")
            }
        }
        Text(
            "Importez un .docx contenant des jetons {{sn}}, {{client_nom}}… « Régler » lie chaque jeton à un champ. « Générer » produit le document à partir de la fiche WO en cours.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        if (templates.isEmpty()) {
            Text(
                "Aucun modèle importé pour l'instant.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
        templates.forEach { t ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(t.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                    val unmapped = t.tokens.count { (t.mapping[it] ?: "").isEmpty() }
                    Text(
                        "${t.tokens.size} jeton(s)" + if (unmapped > 0) " · $unmapped non lié(s)" else " · tous liés",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (unmapped > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { tokenEditing = t }) { Icon(Icons.Default.Edit, contentDescription = "Éditer les zones et jetons") }
                IconButton(onClick = { editing = t }) { Icon(Icons.Default.Settings, contentDescription = "Régler le mapping") }
                IconButton(onClick = { deleteTarget = t }) { Icon(Icons.Default.Delete, contentDescription = "Supprimer le modèle") }
                if (onGenerate != null) Button(onClick = { onGenerate(t) }) { Text("Générer") }
            }
        }
    }

    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Supprimer le modèle ?") },
            text = { Text("« ${t.name} » sera retiré de la liste. Le fichier d'origine n'est pas touché.") },
            confirmButton = {
                TextButton(onClick = {
                    TemplateStore.delete(context, t.id)
                    templates = TemplateStore.list(context)
                    deleteTarget = null
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Annuler") } },
        )
    }
}


@Composable
private fun TokenMappingEditor(
    template: TemplateInfo,
    onClose: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var draft by remember(template.id) { mutableStateOf(template.mapping) }
    var newFieldToken by remember { mutableStateOf<String?>(null) }
    var newFieldName by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var unboundOnly by remember { mutableStateOf(false) }

    val total = template.tokens.size
    val bound = draft.count { (_, v) -> v.isNotEmpty() }
    val visible = template.tokens.filter { tok ->
        (!unboundOnly || (draft[tok] ?: "").isEmpty()) &&
            (filter.isBlank() || tok.contains(filter.trim(), ignoreCase = true))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, contentDescription = "Retour") }
            Column(Modifier.weight(1f)) {
                Text("Mapping — ${template.name}", fontWeight = FontWeight.Bold, maxLines = 1)
                Text("$bound/$total jetons liés", style = MaterialTheme.typography.bodySmall,
                    color = if (bound == total) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
        }
        LinearProgressIndicator(progress = { if (total == 0) 1f else bound / total.toFloat() }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = filter, onValueChange = { filter = it },
                label = { Text("Filtrer les jetons") }, singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.padding(start = 8.dp))
            androidx.compose.material3.FilterChip(
                selected = unboundOnly,
                onClick = { unboundOnly = !unboundOnly },
                label = { Text("Non liés (${total - bound})") },
            )
        }
        Spacer(Modifier.height(6.dp))
        Row {
            TextButton(onClick = { draft = template.tokens.associateWith { tok -> TemplateSources.autoMap(context, tok) } }) { Text("🪄 Auto-lier") }
            TextButton(onClick = { draft = emptyMap() }) { Text("Tout délier") }
        }
        Text(
            "Les jetons « non liés » restent tels quels dans le document généré.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))

        LazyColumn(Modifier.weight(1f)) {
            items(visible, key = { it }) { token ->
                val current = draft[token] ?: ""
                val isBound = current.isNotEmpty()
                var expanded by remember(token) { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = if (isBound) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        shape = androidx.compose.foundation.shape.CircleShape,
                        modifier = Modifier.padding(end = 8.dp).size(10.dp),
                    ) {}
                    Text(
                        "{{$token}}",
                        modifier = Modifier.weight(1f),
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                    )
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.widthIn(max = 210.dp)) {
                            Text(
                                if (current.isEmpty()) "— non lié —" else TemplateSources.label(context, current),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                color = if (isBound) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                            )
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            DropdownMenuItem(text = { Text("— non lié —") }, onClick = {
                                draft = draft.toMutableMap().apply { this[token] = "" }; expanded = false
                            })
                            TemplateSources.groups.forEach { g ->
                                Text(g, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                TemplateSources.ALL.filter { it.group == g }.forEach { src ->
                                    DropdownMenuItem(text = { Text(src.label) }, onClick = {
                                        draft = draft.toMutableMap().apply { this[token] = src.id }; expanded = false
                                    })
                                }
                            }
                            val customs = CustomFields.list(context)
                            if (customs.isNotEmpty()) {
                                androidx.compose.material3.HorizontalDivider()
                                Text("Champs personnalisés", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                customs.forEach { cf ->
                                    DropdownMenuItem(text = { Text("✚ " + cf.label) }, onClick = {
                                        draft = draft.toMutableMap().apply { this[token] = MappingKeys.customKey(cf.id) }; expanded = false
                                    })
                                }
                            }
                            androidx.compose.material3.HorizontalDivider()
                            DropdownMenuItem(text = { Text("＋ Nouveau champ…", color = MaterialTheme.colorScheme.primary) }, onClick = {
                                newFieldToken = token; newFieldName = ""; expanded = false
                            })
                        }
                    }
                }
                androidx.compose.material3.HorizontalDivider()
            }
            if (visible.isEmpty()) {
                item { Text("Aucun jeton ne correspond.", modifier = Modifier.padding(16.dp)) }
            }
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("Annuler") }
            Button(onClick = {
                TemplateStore.saveMapping(context, template.id, draft.filterValues { it.isNotEmpty() })
                onSaved()
            }, modifier = Modifier.weight(1f)) { Text("Enregistrer") }
        }
    }

    newFieldToken?.let { token ->
        AlertDialog(
            onDismissRequest = { newFieldToken = null },
            title = { Text("Nouveau champ personnalisé") },
            text = {
                Column {
                    Text("Créé dans la fiche client/machine — utilisable aussi à l'import et dans les prochains modèles.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = newFieldName, onValueChange = { newFieldName = it }, singleLine = true, label = { Text("Nom du champ") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val label = newFieldName.trim()
                    if (label.isNotEmpty()) {
                        val cf = CustomFields.add(context, label)
                        draft = draft.toMutableMap().apply { this[token] = MappingKeys.customKey(cf.id) }
                    }
                    newFieldToken = null
                }) { Text("Créer") }
            },
            dismissButton = { TextButton(onClick = { newFieldToken = null }) { Text("Annuler") } },
        )
    }
}
