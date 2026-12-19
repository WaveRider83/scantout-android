package com.ric.scantoutv5.wo

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement as FlowArrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.ric.scantoutv5.SuggestionChips
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

private val tokenRe = Regex("""\{\{\s*([A-Za-z0-9_.\-]+)\s*\}\}""")

/** Champ actif (token) pour la barre de suggestions sous l'aperçu. */
internal val LocalActiveToken = staticCompositionLocalOf<androidx.compose.runtime.MutableState<String?>> { error("LocalActiveToken not provided") }

/** Formulaire « dans le document » : les jetons du modèle deviennent des champs
 *  directement dans la mise en page du document (paragraphes et tableaux). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TemplateInlineForm(
    context: Context,
    template: TemplateInfo,
    valueOf: (String) -> Pair<String, Int>, // token -> (valeur, statut: 0 auto / 1 modifié / 2 à compléter)
    onChange: (String, String) -> Unit,
    onReset: (String) -> Unit,
    suggestionsFor: (String) -> List<String>,
    onVies: (String) -> Unit,
    onSirenSearch: (String) -> Unit,
    sourceOf: (String) -> String,
    isVatOf: (String) -> Boolean,
    isSirenOf: (String) -> Boolean,
    vatConfirmed: Boolean = false,
    onVatValidate: (() -> Unit)? = null,
    onVatInfo: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    scopeBar: (@Composable () -> Unit)? = null,
) {
    if (template.tokens.isEmpty()) {
        Text("Ce modèle ne contient aucun jeton.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val doc = remember(template.id) {
        val f = File(File(context.filesDir, "templates"), "${template.id}.docx")
        if (f.isFile) runCatching { DocPreviewParser.parse(f.readBytes()) }.getOrNull() else null
    }
    val rendered = remember(template.id) { HashSet<String>() }
    val activeToken = remember { mutableStateOf<String?>(null) }

    CompositionLocalProvider(LocalActiveToken provides activeToken) {
        Column(modifier) {
            scopeBar?.invoke()
            if (doc == null) {
                Text(
                    "Mise en page illisible — champs listés à plat :",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                template.tokens.forEach { t ->
                    TokenFieldRow(t, template, valueOf, onChange, onReset, onVies, onSirenSearch, sourceOf, isVatOf, isSirenOf, vatConfirmed = vatConfirmed, onVatValidate = onVatValidate, onVatInfo = onVatInfo)
                }
            } else {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(10.dp),
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                ) {
                    CompositionLocalProvider(LocalContentColor provides Color(0xFF1B1B1F)) {
                        Column(Modifier.padding(10.dp).verticalScroll(rememberScrollState())) {
                            for (block in doc.blocks) {
                                when (block) {
                                    is PvBlock.P -> {
                                        InlineParagraph(block.para.runs, template, rendered, valueOf, onChange, onReset, onVies, onSirenSearch, sourceOf, isVatOf, isSirenOf, vatConfirmed = vatConfirmed, onVatValidate = onVatValidate, onVatInfo = onVatInfo)
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    is PvBlock.T -> {
                                        InlineTable(block.table, template, rendered, valueOf, onChange, onReset, onVies, onSirenSearch, sourceOf, isVatOf, isSirenOf, vatConfirmed = vatConfirmed, onVatValidate = onVatValidate, onVatInfo = onVatInfo)
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                            }
                            val missing = template.tokens.filter { it !in rendered }
                            if (missing.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text("Autres champs du modèle (en-tête / pied de page)", style = MaterialTheme.typography.labelMedium, color = Color(0xFF5F6368))
                                Spacer(Modifier.height(4.dp))
                                missing.forEach { t ->
                                    TokenFieldRow(t, template, valueOf, onChange, onReset, onVies, onSirenSearch, sourceOf, isVatOf, isSirenOf, vatConfirmed = vatConfirmed, onVatValidate = onVatValidate, onVatInfo = onVatInfo)
                                }
                            }
                        }
                    }
                }
            }
            activeToken.value?.let { tok ->
                SuggestionStrip(tok, suggestionsFor(tok), { v -> onChange(tok, v) }, { onReset(tok) })
            }
        }
    }
}

private fun statusColor(status: Int): Color = when (status) {
    0 -> Color(0xFF2E7D32)       // auto
    1 -> Color(0xFFE65100)       // modifié
    else -> Color(0xFFC62828)    // à compléter
}

/** Champ intégré dans le flux de texte. */
@Composable
private fun InlineTokenField(
    token: String,
    required: Boolean,
    value: String,
    status: Int,
    fontSizeSp: Float,
    fillWidth: Boolean = false,
    lightOnDark: Boolean = false,
    onChange: (String) -> Unit,
    onReset: () -> Unit,
) {
    val active = LocalActiveToken.current
    val w = (value.length.coerceIn(3, 24) * 7.2f + 30f).dp
    val color = if (lightOnDark) Color(0xFF9CCC65) else statusColor(status)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (required) Text("* ", color = MaterialTheme.colorScheme.error, fontSize = fontSizeSp.sp, fontWeight = FontWeight.Bold)
        Box {
            BasicTextField(
                value = value,
                onValueChange = { onChange(it); active.value = token },
                modifier = Modifier.onFocusChanged { if (it.isFocused) active.value = token },
                singleLine = true,
                textStyle = TextStyle(fontSize = fontSizeSp.sp, color = if (lightOnDark) Color.White else LocalContentColor.current),
                decorationBox = { inner ->
                    Box(
                        Modifier
                            .let { if (fillWidth) it.fillMaxWidth() else it.width(w) }
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (lightOnDark) Color.White.copy(alpha = 0.15f) else color.copy(alpha = 0.10f))
                            .border(1.dp, color, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    ) { inner() }
                },
            )
        }
    }
}

/** Un paragraphe = une ligne flexible de segments texte / champs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineParagraph(
    runs: List<PvRun>,
    template: TemplateInfo,
    rendered: MutableSet<String>,
    valueOf: (String) -> Pair<String, Int>,
    onChange: (String, String) -> Unit,
    onReset: (String) -> Unit,
    onVies: (String) -> Unit,
    onSirenSearch: (String) -> Unit,
    sourceOf: (String) -> String,
    isVatOf: (String) -> Boolean,
    isSirenOf: (String) -> Boolean,
    lightOnDark: Boolean = false,
    fillWidth: Boolean = false,
    vatConfirmed: Boolean = false,
    onVatValidate: (() -> Unit)? = null,
    onVatInfo: (String) -> Unit = {},
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        runs.forEach { run ->
            var last = 0
            val fs = (run.sizeHalfPt / 2).coerceIn(8, 22).toFloat()
            for (m in tokenRe.findAll(run.text)) {
                if (m.range.first > last) {
                    Text(run.text.substring(last, m.range.first), fontSize = fs.sp,
                        color = if (lightOnDark) Color.White else LocalContentColor.current,
                        fontWeight = if (run.bold) FontWeight.Bold else FontWeight.Normal)
                }
                val token = m.groupValues[1]
                rendered += token
                val (value, status) = valueOf(token)
                val req = template.required.contains(token)
                InlineTokenField(
                    token = token, required = req, value = value, status = status,
                    fontSizeSp = fs,
                    fillWidth = fillWidth, lightOnDark = lightOnDark,
                    onChange = { v -> onChange(token, v) },
                    onReset = { onReset(token) },
                )
                val src = sourceOf(token)
                if (isVatOf(token)) {
                    androidx.compose.material3.TextButton(onClick = { onVies(token) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text("Chercher TVA", fontSize = 11.sp, color = if (lightOnDark) Color.White else androidx.compose.material3.MaterialTheme.colorScheme.primary) }
                    androidx.compose.material3.TextButton(onClick = { onVatInfo(token) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 2.dp)) { Text("ⓘ", fontSize = 13.sp, color = if (lightOnDark) Color.White else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (vatConfirmed) {
                        Text("\u2713TVA", fontSize = 10.sp, color = if (lightOnDark) Color(0xFF81C784) else Color(0xFF2E7D32), modifier = Modifier.padding(horizontal = 2.dp), fontWeight = FontWeight.Bold)
                    } else if (onVatValidate != null) {
                        androidx.compose.material3.TextButton(onClick = { onVatValidate() }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text("Valider", fontSize = 11.sp, color = Color(0xFFE65100), fontWeight = FontWeight.Bold) }
                    }
                } else if (isSirenOf(token)) {
                    androidx.compose.material3.TextButton(onClick = { onSirenSearch(token) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text("Chercher", fontSize = 11.sp) }
                }
                last = m.range.last + 1
            }
            if (last < run.text.length) {
                Text(run.text.substring(last), fontSize = fs.sp,
                    color = if (lightOnDark) Color.White else LocalContentColor.current,
                    fontWeight = if (run.bold) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun InlineTable(
    table: PvTable,
    template: TemplateInfo,
    rendered: MutableSet<String>,
    valueOf: (String) -> Pair<String, Int>,
    onChange: (String, String) -> Unit,
    onReset: (String) -> Unit,
    onVies: (String) -> Unit,
    onSirenSearch: (String) -> Unit,
    sourceOf: (String) -> String,
    isVatOf: (String) -> Boolean,
    isSirenOf: (String) -> Boolean,
    vatConfirmed: Boolean = false,
    onVatValidate: (() -> Unit)? = null,
    onVatInfo: (String) -> Unit = {},
) {
    val total = table.gridWidths.sum().coerceAtLeast(1)
    Column(Modifier.fillMaxWidth()) {
        table.rows.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEachIndexed { i, cell ->
                    val w = (table.gridWidths.getOrElse(i) { total / row.size.coerceAtLeast(1) }).coerceAtLeast(1).toFloat()
                    val fill = cell.fill?.let { Color(it or 0xFF000000) }
                    val dark = fill != null && (0.299f * fill.red + 0.587f * fill.green + 0.114f * fill.blue) < 0.5f
                    Column(
                        Modifier
                            .weight(w / total)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                            .let { if (fill != null) it.background(fill) else it }
                            .padding(4.dp),
                        verticalArrangement = if (cell.vCenter) Arrangement.Center else Arrangement.Top,
                    ) {
                        cell.paras.forEach { p ->
                            InlineParagraph(p.runs, template, rendered, valueOf, onChange, onReset, onVies, onSirenSearch, sourceOf, isVatOf, isSirenOf, lightOnDark = dark, fillWidth = true, vatConfirmed = vatConfirmed, onVatValidate = onVatValidate, onVatInfo = onVatInfo)
                        }
                    }
                }
            }
        }
    }
}

/** Ligne classique (secours / tokens hors corps). */
@Composable
private fun TokenFieldRow(
    token: String,
    template: TemplateInfo,
    valueOf: (String) -> Pair<String, Int>,
    onChange: (String, String) -> Unit,
    onReset: (String) -> Unit,
    onVies: (String) -> Unit,
    onSirenSearch: (String) -> Unit,
    sourceOf: (String) -> String,
    isVatOf: (String) -> Boolean,
    isSirenOf: (String) -> Boolean,
    vatConfirmed: Boolean = false,
    onVatValidate: (() -> Unit)? = null,
    onVatInfo: (String) -> Unit = {},
) {
    val (value, status) = valueOf(token)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            (if (template.required.contains(token)) "* " else "") + "{{$token}}",
            modifier = Modifier.width(120.dp), style = MaterialTheme.typography.labelMedium,
            maxLines = 2, color = statusColor(status),
        )
        InlineTokenField(token, false, value, status, 12f,
            onChange = { v -> onChange(token, v) }, onReset = { onReset(token) })
        if (isVatOf(token)) {
            androidx.compose.material3.TextButton(onClick = { onVies(token) }) { Text("Chercher TVA") }
            androidx.compose.material3.TextButton(onClick = { onVatInfo(token) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text("ⓘ", fontSize = 13.sp) }
            if (vatConfirmed) Text("\u2713", color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 2.dp))
            else if (onVatValidate != null) androidx.compose.material3.TextButton(onClick = { onVatValidate() }) { Text("Valider", color = Color(0xFFE65100), fontWeight = FontWeight.Bold) }
        }
        else if (isSirenOf(token)) androidx.compose.material3.TextButton(onClick = { onSirenSearch(token) }) { Text("Chercher") }
    }
}


/** Barre de suggestions affichée sous l'aperçu pour le champ actif (tap pour appliquer, icône pour copier). */
@Composable
private fun SuggestionStrip(
    token: String,
    suggestions: List<String>,
    onApply: (String) -> Unit,
    onReset: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF152A3A))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Suggestions — $token",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF9CC8E4),
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onReset, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text("↺ Valeur auto", fontSize = 12.sp, color = Color(0xFFB9E2FF))
            }
        }
        if (suggestions.isEmpty()) {
            Text("Aucune suggestion pour ce champ", fontSize = 12.sp, color = Color(0xFF8CA8B8))
        } else {
            SuggestionChips(suggestions, onPick = onApply, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
