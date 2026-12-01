package com.ric.scantoutv5.wo

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

/** Clés de jetons connues (mêmes que le mapping), proposées à l'insertion rapide. */
private val QUICK_KEYS = listOf(
    "wo_numero", "date", "date_iso",
    "sn", "modele", "matricule",
    "client_nom", "adresse", "telephone", "attention",
    "siren", "siret", "tva", "contrat", "wty_start", "wty_end", "garantie_ligne",
    "appel_date", "appel_heure", "down", "panne", "objet",
    "technicien", "prof_nom", "prof_role", "prof_email", "prof_matricule",
)

@Composable
fun TokenEditorScreen(
    templateId: String,
    templateName: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    var paragraphs by remember { mutableStateOf<List<DocParagraphs.Paragraph>>(emptyList()) }
    var loadState by remember { mutableStateOf("loading") }
    var editing by remember { mutableStateOf<DocParagraphs.Paragraph?>(null) }
    var editText by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        try {
            val list = DocParagraphs.list(context, templateId)
            paragraphs = list
            loadState = "ok"
        } catch (t: Throwable) {
            loadState = "error:\n" + t.stackTraceToString()
        }
    }

    val visible = paragraphs.filter { it.text.isNotBlank() }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, contentDescription = "Retour") }
            Column(Modifier.weight(1f)) {
                Text("Éditer les zones — $templateName", fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    "Tapez une ligne → modifiez son texte, insérez des jetons {{clé}}. Enregistrer recharge le modèle.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (loadState.startsWith("error")) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                androidx.compose.material3.Text(
                    loadState,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(16.dp).heightIn(max = 400.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                )
            }
        }
        feedback?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(visible, key = { it.index }) { p ->
                val hasToken = DocParagraphs.hasToken(p.text)
                Column(
                    Modifier.fillMaxWidth()
                        .clickable { editing = p; editText = p.text }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Row {
                        Text("§ ${p.index}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp))
                        Text(
                            p.text,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (hasToken) {
                        Text(
                            "jeton(s) présent(s)", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 48.dp, top = 2.dp),
                        )
                    }
                }
                HorizontalDivider()
            }
            if (visible.isEmpty()) {
                item { Text("Aucun texte éditable trouvé dans ce document.", modifier = Modifier.padding(16.dp)) }
            }
        }
    }

    editing?.let { p ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Zone §${p.index}") },
            text = {
                Column {
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        label = { Text("Texte de la zone") },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Insérer un jeton :", style = MaterialTheme.typography.labelSmall)
                    // clé -> grille de boutons à défilement horizontal wrap via Column of rows
                    val rows = QUICK_KEYS.chunked(4)
                    rows.forEach { rowKeys ->
                        Row {
                            rowKeys.forEach { k ->
                                TextButton(onClick = { editText += "{{$k}}" }, modifier = Modifier.widthIn(max = 130.dp)) {
                                    Text("{{$k}}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = runCatching { DocParagraphs.replaceText(context, templateId, p.index, editText) }.getOrElse { false }
                    if (ok) runCatching { TemplateStore.refreshTokens(context, templateId) }
                    if (ok) {
                        paragraphs = runCatching { DocParagraphs.list(context, templateId) }.getOrDefault(paragraphs)
                        feedback = "Enregistré."
                    } else {
                        feedback = "Échec de l'écriture du document."
                    }
                    editing = null
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Annuler") } },
        )
    }
}
