package com.ric.scantoutv5.wo

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement as FlowArrangement
import com.ric.scantoutv5.CopyIconButton

/** Clés de jetons connues, regroupées par thème. */
private val TOKEN_GROUPS = listOf(
    "WO / Système" to listOf("wo_numero", "date", "date_iso", "technicien", "prof_nom", "prof_role", "prof_email", "prof_matricule", "prof_signature"),
    "Client" to listOf("client_nom", "adresse", "telephone", "attention", "siren", "siret", "tva", "contrat"),
    "Machine" to listOf("sn", "modele", "matricule", "wty_start", "wty_end", "garantie_ligne"),
    "Intervention" to listOf("appel_date", "appel_heure", "down", "panne", "objet"),
)

private fun normToken(s: String): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "")
        .replace(Regex("[^A-Za-z0-9]+"), "_")
        .trim('_')
        .ifEmpty { "Champ" }

/** Rendu d'un texte avec les {{jetons}} surlignés (aperçu lecture seule). */
@Composable
private fun RichTokenText(text: String, modifier: Modifier = Modifier, bold: Boolean = false, sizeHalfPt: Int = 0) {
    val regex = Regex("""\{\{[^}]*\}\}""")
    val baseSize = if (sizeHalfPt > 0) (sizeHalfPt / 2).sp else 14.sp
    val annotated = buildAnnotatedString {
        fun pushBase() = pushStyle(androidx.compose.ui.text.SpanStyle(
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = baseSize))
        pushBase()
        var last = 0
        for (m in regex.findAll(text)) {
            append(text.substring(last, m.range.first))
            pushStyle(androidx.compose.ui.text.SpanStyle(
                background = MaterialTheme.colorScheme.primaryContainer,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                fontSize = baseSize,
            ))
            append(m.value)
            pop()
            pushBase()
            last = m.range.last + 1
        }
        append(text.substring(last))
    }
    Text(annotated, modifier = modifier, style = MaterialTheme.typography.bodyMedium.copy(fontSize = baseSize))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TokenEditorScreen(
    templateId: String,
    templateName: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var blocks by remember { mutableStateOf<List<DocBlock>>(emptyList()) }
    var loadState by remember { mutableStateOf("loading") }
    var editing by remember { mutableStateOf<DocPara?>(null) }
    var editValue by remember { mutableStateOf(TextFieldValue("")) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var pendingBindings by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var jetonFilter by remember { mutableStateOf("") }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        try {
            blocks = DocBlocks.structure(context, templateId)
            loadState = "ok"
        } catch (t: Throwable) {
            loadState = "error:\n" + t.stackTraceToString()
        }
    }

    val visible = blocks

    fun insertToken(token: String, baseBinding: String? = null) {
        val sel = editValue.selection
        val insert = "{{$token}}"
        val newText = editValue.text.substring(0, sel.start) + insert + editValue.text.substring(sel.end)
        editValue = TextFieldValue(newText, TextRange(sel.start + insert.length))
        if (baseBinding != null) {
            // appliqué uniquement à l'enregistrement du paragraphe (atomique avec l'écriture docx)
            pendingBindings = pendingBindings + (token to baseBinding)
        }
    }

        fun openEditor(p: DocPara) { editing = p; editValue = TextFieldValue(p.text, TextRange(p.text.length)) }
    fun saveCurrent(p: DocPara): Boolean {
        val ok = runCatching {
            val r = DocParagraphs.replaceText(context, templateId, p.index, editValue.text)
            if (r && pendingBindings.isNotEmpty()) {
                val meta = TemplateStore.readMeta(context, templateId)
                val m = LinkedHashMap(meta.mapping)
                m.putAll(pendingBindings)
                TemplateStore.saveMapping(context, templateId, m)
            }
            r
        }.getOrElse { false }
        if (ok) {
            runCatching { TemplateStore.refreshTokens(context, templateId) }
            if (pendingBindings.isNotEmpty()) pendingBindings = emptyMap()
            blocks = runCatching { DocBlocks.structure(context, templateId) }.getOrDefault(blocks)
        }
        return ok
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onClose) { Icon(Icons.Default.ArrowBack, contentDescription = "Retour") }
            Column(Modifier.weight(1f)) {
                Text("Éditer les zones — $templateName", fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    "Touchez une ligne pour la modifier, puis insérez un jeton à la position du curseur.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (loadState.startsWith("error")) {
            Text(loadState, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace, modifier = Modifier.padding(16.dp))
        }
        feedback?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(visible.size, key = { it }) { i ->
                when (val b = visible[i]) {
                    is DocBlock.P -> ParagraphRow(b.p, ::openEditor)
                    is DocBlock.T -> TableBlock(b, ::openEditor)
                }
            }
            if (visible.isEmpty()) {
                item { Text("Aucun texte éditable trouvé dans ce document.", modifier = Modifier.padding(16.dp)) }
            }
        }
    }

    editing?.let { p ->
        val baseTables = remember { BaseSchema.all(context) }
        // Dialogue large à dessein : la largeur par défaut d'un AlertDialog (≈320 dp) tassait
        // le filtre de jetons et les puces de champs — noms coupés, colonnes illisibles. Ici la
        // fenêtre prend 94 % de la largeur et le filtre respire.
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { editing = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth(0.94f).padding(vertical = 24.dp),
            ) {
                Column(Modifier.padding(16.dp)) {
                Text("Zone §${p.index}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it },
                        label = { Text("Texte de la zone") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), editValue.text) })
                    Spacer(Modifier.height(8.dp))
                    Text("Aperçu", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
                    ) { RichTokenText(editValue.text, Modifier.padding(10.dp)) }

                    OutlinedTextField(
                        value = jetonFilter,
                        onValueChange = { jetonFilter = it },
                        label = { Text("Filtrer les jetons…") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), jetonFilter) })
                    val q = jetonFilter.trim().lowercase()
                    fun match(t: String) = q.isBlank() || t.lowercase().contains(q)
                    TOKEN_GROUPS.forEach { (group, keys) ->
                        val shown = keys.filter { match(it) }
                        if (shown.isEmpty()) return@forEach
                        Text("$group · ${shown.size}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                        FlowRow(horizontalArrangement = FlowArrangement.spacedBy(2.dp)) {
                            shown.forEach { k ->
                                AssistChip(
                                    onClick = {
                                        insertToken(k)
                                        if (saveCurrent(p)) { feedback = "Jeton {{$k}} inséré."; editing = null }
                                        else feedback = "Échec de l'écriture du document."
                                    },
                                    label = { Text("{{$k}}", style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                    baseTables.forEach { t ->
                        val shownFields = t.fields.filter { match(it.label) }
                        if (shownFields.isEmpty()) return@forEach
                        Text("Base : ${t.label} · ${shownFields.size}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                        FlowRow(horizontalArrangement = FlowArrangement.spacedBy(2.dp)) {
                            shownFields.forEach { f ->
                                AssistChip(
                                    onClick = {
                                        val token = normToken("${t.label}_${f.label}")
                                        insertToken(token, "base:${t.id}:${f.id}")
                                        if (saveCurrent(p)) { feedback = "Jeton lié à ${t.label} · ${f.label}"; editing = null }
                                        else feedback = "Échec de l'écriture du document."
                                    },
                                    label = { Text((if (f.key) "🔑 " else "") + f.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                    ),
                                )
                            }
                        }
                    }
                }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { editValue = TextFieldValue("", TextRange(0)) }) { Text("Effacer") }
                        TextButton(onClick = { editing = null }) { Text("Annuler") }
                        TextButton(onClick = {
                            feedback = if (saveCurrent(p)) "Enregistré." else "Échec de l'écriture du document."
                            editing = null
                        }) { Text("Enregistrer") }
                    }
                }
            }
        }
    }
}


@Composable
private fun ParagraphRow(p: DocPara, onOpen: (DocPara) -> Unit) {
    val hasToken = DocParagraphs.hasToken(p.text)
    Column(
        Modifier.fillMaxWidth()
            .clickable { onOpen(p) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
            Text("§ ${p.index}", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(48.dp).padding(top = 2.dp))
            Surface(
                color = if (hasToken) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                RichTokenText(p.text, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), bold = p.bold, sizeHalfPt = p.sizeHalfPt)
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun TableBlock(t: DocBlock.T, onOpen: (DocPara) -> Unit) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).horizontalScroll(rememberScrollState())) {
        t.rows.forEachIndexed { ri, row ->
            Row {
                row.forEachIndexed { ci, cell ->
                    val hasToken = cell.any { DocParagraphs.hasToken(it.text) }
                    Column(
                        Modifier
                            .width(150.dp)
                            .heightIn(min = 44.dp)
                            .border(0.5.dp, outline)
                            .background(if (hasToken) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface)
                            .padding(6.dp),
                    ) {
                        if (cell.isEmpty()) {
                            Text("—", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            cell.forEach { p ->
                                RichTokenText(p.text, Modifier.clickable { onOpen(p) }.fillMaxWidth(), bold = p.bold, sizeHalfPt = p.sizeHalfPt)
                            }
                        }
                    }
                }
            }
        }
    }
    HorizontalDivider()
}
