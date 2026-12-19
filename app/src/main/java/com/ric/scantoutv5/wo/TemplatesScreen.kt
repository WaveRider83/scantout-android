package com.ric.scantoutv5.wo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import com.ric.scantoutv5.AppToast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.*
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.graphics.Color
import com.ric.scantoutv5.CopyIconButton

private fun normSearch(x: String): String =
    java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "")
        .lowercase()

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

    var query by remember { mutableStateOf("") }
    val normQ = remember(query) { normSearch(query) }
    val shownTemplates = remember(templates, normQ) {
        if (normQ.isBlank()) templates else templates.filter { normSearch(it.name).contains(normQ) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Fermer") }
            Text("Modèles de documents", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(modifier = Modifier.size(48.dp), onClick = { importLauncher.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/octet-stream", "*/*")) }) {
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
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text("Rechercher un modèle…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (query.isNotBlank()) ({ IconButton(modifier = Modifier.size(48.dp), onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Effacer") } }) else null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        if (templates.isEmpty()) {
            Text(
                "Aucun modèle importé pour l'instant.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
        if (templates.isNotEmpty() && shownTemplates.isEmpty()) {
            Text("Aucun modèle ne correspond à « $query ».", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
        }
        shownTemplates.forEach { t ->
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
                IconButton(modifier = Modifier.size(48.dp), onClick = { tokenEditing = t }) { Icon(Icons.Default.Edit, contentDescription = "Éditer les zones et jetons") }
                IconButton(modifier = Modifier.size(48.dp), onClick = { editing = t }) { Icon(Icons.Default.Settings, contentDescription = "Régler le mapping") }
                IconButton(modifier = Modifier.size(48.dp), onClick = { deleteTarget = t }) { Icon(Icons.Default.Delete, contentDescription = "Supprimer le modèle", tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f)) }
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
    var required by remember(template.id) { mutableStateOf(template.required.toSet()) }
    var draftKey by remember(template.id) { mutableStateOf(template.draftKey) }
    var draftKeyMenuOpen by remember { mutableStateOf(false) }
    var newFieldToken by remember { mutableStateOf<String?>(null) }
    var newFieldName by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var stateFilter by remember { mutableStateOf("all") }   // all | todo | ok | orphan
    var viewMode by remember { mutableStateOf("cards") }    // cards | list
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    val total = template.tokens.size
    // mémoïse les tests de viabilité (évite N lectures JSON disque par recomposition)
    val aliveMap = remember(draft) {
        draft.values.filter { it.isNotBlank() }.distinct().associateWith { TemplateSources.isAlive(context, it) }
    }
    fun stateOf(tok: String): String {
        val v = draft[tok] ?: ""
        return when {
            v.isEmpty() -> "todo"
            aliveMap[v] == false -> "orphan"
            else -> "ok"
        }
    }
    val bound = template.tokens.count { stateOf(it) == "ok" }
    val orphans = template.tokens.filter { stateOf(it) == "orphan" }
    val visible = template.tokens.filter { tok ->
        (stateFilter == "all" || (stateFilter == "req" && required.contains(tok)) || stateOf(tok) == stateFilter) &&
            (filter.isBlank() || tok.contains(filter.trim(), ignoreCase = true))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onClose) { Icon(Icons.Default.ArrowBack, contentDescription = "Retour") }
            Column(Modifier.weight(1f)) {
                Text("Mapping — ${template.name}", fontWeight = FontWeight.Bold, maxLines = 1)
                Text("$bound/$total jetons liés · ${required.size} obligatoire(s)", style = MaterialTheme.typography.bodySmall,
                    color = if (bound == total) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
            FilterChip(selected = viewMode == "cards", onClick = { viewMode = "cards" }, label = { Text("Cartes", fontSize = 11.sp) })
            Spacer(Modifier.width(4.dp))
            FilterChip(selected = viewMode == "list", onClick = { viewMode = "list" }, label = { Text("Liste", fontSize = 11.sp) })
        }
        LinearProgressIndicator(progress = { if (total == 0) 1f else bound / total.toFloat() }, modifier = Modifier.fillMaxWidth())
        if (orphans.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${orphans.size} liaison(s) vers une table supprimée", fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text("Ces jetons recevront une valeur vide. Reliez-les à nouveau ou déliez-les.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                    TextButton(onClick = { draft = draft.toMutableMap().apply { orphans.forEach { this[it] = "" } } }) {
                        Text("Délier", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = filter, onValueChange = { filter = it },
                label = { Text("Filtrer les jetons") }, singleLine = true,
                modifier = Modifier.weight(1f),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), filter) })
            Spacer(Modifier.padding(start = 8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
            listOf(
                "all" to "Tous ($total)",
                "todo" to "À lier (${total - bound - orphans.size})",
                "ok" to "Liés ($bound)",
                "orphan" to "Orphelins (${orphans.size})",
                "req" to "★ Requis (${required.size})",
            ).forEach { (key, label) ->
                FilterChip(selected = stateFilter == key, onClick = { stateFilter = key },
                    label = { Text(label, fontSize = 11.sp) })
            }
        }
        Spacer(Modifier.height(6.dp))
        Row {
            TextButton(onClick = { draft = template.tokens.associateWith { tok -> TemplateSources.autoMap(context, tok) } }) { Text("🪄 Auto-lier") }
            TextButton(onClick = { draft = emptyMap() }) { Text("Tout délier") }
        }
        Text(
            "★ = jeton obligatoire : saisie demandée à la génération. Les jetons « non liés » restent tels quels dans le document généré.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))

        if (viewMode == "list") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$total jeton(s) — affectation actuelle", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val sb = StringBuilder()
                    template.tokens.forEach { tok ->
                        val v = draft[tok] ?: ""
                        val lbl = if (v.isEmpty()) "(non lié)" else TemplateSources.label(context, v)
                        sb.append("{{").append(tok).append("}} → ").append(lbl).append('\n')
                    }
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(sb.toString()))
                }) { Text("Copier la liste") }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(visible, key = { it }) { token ->
                    val v = draft[token] ?: ""
                    val st = stateOf(token)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val dotColor = when (st) {
                            "ok" -> MaterialTheme.colorScheme.primary
                            "orphan" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.outline
                        }
                        Box(Modifier.size(8.dp).background(dotColor, shape = androidx.compose.foundation.shape.CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text("{{$token}}", fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                            modifier = Modifier.weight(0.42f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                        Text(
                            when (st) {
                                "ok" -> TemplateSources.label(context, v)
                                "orphan" -> "⚠ " + TemplateSources.label(context, v)
                                else -> "non lié"
                            },
                            fontSize = 12.sp, maxLines = 2,
                            color = if (st == "ok") MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(0.58f),
                        )
                        Text(
                            if (required.contains(token)) "★" else "☆",
                            fontSize = 16.sp,
                            color = if (required.contains(token)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.clickable { required = if (required.contains(token)) required - token else required + token }.padding(horizontal = 4.dp),
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp)
                }
            }
        }
        if (viewMode == "cards") {
        LazyColumn(Modifier.weight(1f)) {
            items(visible, key = { it }) { token ->
                val current = draft[token] ?: ""
                val st = stateOf(token)
                val isBound = st == "ok"
                val isOrphan = st == "orphan"
                var expanded by remember(token) { mutableStateOf(false) }
                var srcFilter by remember(token) { mutableStateOf("") }
                var newBaseFieldToken by remember(token) { mutableStateOf(false) }
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = when (st) {
                            "ok" -> MaterialTheme.colorScheme.surface
                            "orphan" -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                        }
                    ),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "{{$token}}",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            when (st) {
                                "ok" -> Icon(Icons.Default.Check, contentDescription = "Lié", tint = MaterialTheme.colorScheme.primary)
                                "orphan" -> Icon(Icons.Default.Warning, contentDescription = "Liaison orpheline", tint = MaterialTheme.colorScheme.error)
                            }
                            IconButton(onClick = { required = if (required.contains(token)) required - token else required + token }, modifier = Modifier.size(48.dp)) {
                                Text(if (required.contains(token)) "★" else "☆",
                                    fontSize = 20.sp,
                                    color = if (required.contains(token)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Box {
                            OutlinedButton(
                                onClick = { srcFilter = ""; expanded = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    when (st) {
                                        "ok" -> TemplateSources.label(context, current)
                                        "orphan" -> "⚠ " + TemplateSources.label(context, current)
                                        else -> "— choisir la source —"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (st == "ok") MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                )
                            }
                            // Largeur du menu de choix de source : 320 dp fixes tronquaient les
                            // libellés « Base : … / Champ » sur un écran large, et débordaient
                            // sur un écran étroit. Elle suit l'écran, entre 320 et 560 dp.
                            val menuWidth = (LocalConfiguration.current.screenWidthDp.dp * 0.92f)
                                .coerceIn(320.dp, 560.dp)
                            DropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false },
                                modifier = Modifier.heightIn(max = 480.dp).width(menuWidth),
                            ) {
                                OutlinedTextField(
                                    value = srcFilter, onValueChange = { srcFilter = it },
                                    singleLine = true, placeholder = { Text("Rechercher une source…") },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), srcFilter) })
                                fun match(label: String) = srcFilter.isBlank() || label.contains(srcFilter.trim(), ignoreCase = true)
                                DropdownMenuItem(text = { Text("— non lié —") }, onClick = {
                                    draft = draft.toMutableMap().apply { this[token] = "" }; expanded = false
                                })
                                // Sources du modèle de base (tables utilisateur)
                                BaseSchema.all(context).forEach { t ->
                                    val fields = t.fields.filter { match(it.label) || match(t.label) }
                                    if (fields.isNotEmpty()) {
                                        HorizontalDivider()
                                        Text("Base : ${t.label}", style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                        fields.forEach { f ->
                                            DropdownMenuItem(text = { Text((if (f.key) "🔑 " else "") + f.label) }, onClick = {
                                                draft = draft.toMutableMap().apply { this[token] = "base:${t.id}:${f.id}" }; expanded = false
                                            })
                                        }
                                    }
                                }
                                // Sources WO / système / profil
                                TemplateSources.groups.forEach { g ->
                                    val srcs = TemplateSources.ALL.filter { it.group == g && match(it.label) }
                                    if (srcs.isNotEmpty()) {
                                        HorizontalDivider()
                                        Text(g, style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                        srcs.forEach { src ->
                                            DropdownMenuItem(text = { Text(src.label) }, onClick = {
                                                draft = draft.toMutableMap().apply { this[token] = src.id }; expanded = false
                                            })
                                        }
                                    }
                                }
                                val customs = CustomFields.list(context).filter { match(it.label) }
                                if (customs.isNotEmpty()) {
                                    HorizontalDivider()
                                    Text("Champs personnalisés (legacy)", style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                    customs.forEach { cf ->
                                        DropdownMenuItem(text = { Text("✚ " + cf.label) }, onClick = {
                                            draft = draft.toMutableMap().apply { this[token] = MappingKeys.customKey(cf.id) }; expanded = false
                                        })
                                    }
                                }
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("＋ Champ dans une table de base…", color = MaterialTheme.colorScheme.primary) }, onClick = {
                                    newBaseFieldToken = true; expanded = false
                                })
                            }
                        }
                        // Création guidée d'un champ dans une table de base, puis liaison immédiate
                        if (newBaseFieldToken) {
                            NewBaseFieldDialog(
                                onDismiss = { newBaseFieldToken = false },
                                onCreated = { tableId, fieldId ->
                                    draft = draft.toMutableMap().apply { this[token] = "base:$tableId:$fieldId" }
                                    newBaseFieldToken = false
                                },
                            )
                        }
                    }
                }
            }
            if (visible.isEmpty()) {
                item { Text("Aucun jeton ne correspond.", modifier = Modifier.padding(16.dp)) }
            }
        }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Clé du brouillon", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
            Box {
                OutlinedButton(onClick = { draftKeyMenuOpen = true }, modifier = Modifier.height(34.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                    Text(draftKey?.let { "{{$it}}" } ?: "Automatique (SN)", fontSize = 12.sp, maxLines = 1)
                }
                androidx.compose.material3.DropdownMenu(expanded = draftKeyMenuOpen, onDismissRequest = { draftKeyMenuOpen = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Automatique (SN)") }, onClick = { draftKey = null; draftKeyMenuOpen = false })
                    template.tokens.forEach { tok ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text("{{$tok}}") }, onClick = { draftKey = tok; draftKeyMenuOpen = false })
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
            OutlinedButton(onClick = onClose, modifier = Modifier.widthIn(min = 130.dp)) { Text("Annuler") }
            Button(onClick = {
                TemplateStore.saveMapping(context, template.id, draft.filterValues { it.isNotEmpty() })
                TemplateStore.saveRequired(context, template.id, required.toList())
                TemplateStore.saveDraftKey(context, template.id, draftKey)
                onSaved()
            }, modifier = Modifier.widthIn(min = 130.dp)) { Text("Enregistrer") }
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
                    OutlinedTextField(value = newFieldName, onValueChange = { newFieldName = it }, singleLine = true, label = { Text("Nom du champ") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), newFieldName) })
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


/** Création guidée d'un champ dans une table du modèle de base, depuis l'éditeur de mapping. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun NewBaseFieldDialog(onDismiss: () -> Unit, onCreated: (tableId: String, fieldId: String) -> Unit) {
    val context = LocalContext.current
    val tables = BaseSchema.all(context)
    var tableId by remember { mutableStateOf(tables.firstOrNull()?.id) }
    var label by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(FieldType.TEXT) }
    var typeOpen by remember { mutableStateOf(false) }
    var tableOpen by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouveau champ de la base") },
        text = {
            Column {
                ExposedDropdownMenuBox(expanded = tableOpen, onExpandedChange = { tableOpen = it }) {
                    OutlinedTextField(value = tables.find { it.id == tableId }?.label ?: "", onValueChange = {}, readOnly = true,
                        label = { Text("Table") }, modifier = Modifier.menuAnchor().fillMaxWidth(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), tables.find { it.id == tableId }?.label ?: "") })
                    ExposedDropdownMenu(expanded = tableOpen, onDismissRequest = { tableOpen = false }) {
                        tables.forEach { t -> DropdownMenuItem(text = { Text(t.label) }, onClick = { tableId = t.id; tableOpen = false }) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = label, onValueChange = { label = it }, singleLine = true,
                    label = { Text("Libellé du champ") }, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), label) })
                Spacer(Modifier.height(8.dp))
                ExposedDropdownMenuBox(expanded = typeOpen, onExpandedChange = { typeOpen = it }) {
                    OutlinedTextField(value = type.label, onValueChange = {}, readOnly = true,
                        label = { Text("Type") }, modifier = Modifier.menuAnchor().fillMaxWidth(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), type.label) })
                    ExposedDropdownMenu(expanded = typeOpen, onDismissRequest = { typeOpen = false }) {
                        FieldType.entries.forEach { t -> DropdownMenuItem(text = { Text(t.label) }, onClick = { type = t; typeOpen = false }) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val t = tableId ?: return@TextButton
                val res = BaseSchema.addField(context, t, label.trim(), type)
                res.refusal?.let { AppToast.post(it) }
                res.valueOrNull?.let { f -> onCreated(t, f.id) }
            }, enabled = tableId != null && label.isNotBlank()) { Text("Créer et lier") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
