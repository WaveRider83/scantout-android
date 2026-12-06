package com.ric.scantoutv5

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Suggestions sur 2 lignes défilantes horizontalement.
 * Un bouton à gauche des 2 lignes permet de changer la logique d'affichage :
 *   « Pertinence » (ordre du score) → « Inverse » (ordre renversé) → « A→Z » (alphabétique).
 * Tap sur une chip = appliquer, icône copier = presse-papier.
 */
@Composable
fun SuggestionChips(
    suggestions: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (suggestions.isEmpty()) return
    var mode by remember { mutableIntStateOf(0) }
    val modes = listOf("Pertinence", "Inverse", "A→Z")
    val shown = when (mode) {
        1 -> suggestions.reversed()
        2 -> suggestions.sortedBy { it.lowercase() }
        else -> suggestions
    }
    val half = (shown.size + 1) / 2
    val rows = listOf(shown.take(half), shown.drop(half))
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        rows.forEachIndexed { rowIdx, rowItems ->
            if (rowItems.isEmpty()) return@forEachIndexed
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (rowIdx == 0) {
                    AssistChip(
                        onClick = { mode = (mode + 1) % modes.size },
                        label = { Text(modes[mode]) },
                        leadingIcon = { Icon(Icons.Default.SwapVert, contentDescription = "Changer l'ordre / la logique des suggestions", modifier = Modifier.size(18.dp)) },
                    )
                }
                rowItems.forEach { sug ->
                    AssistChip(
                        onClick = { onPick(sug) },
                        label = {
                            Text(
                                sug,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 220.dp),
                            )
                        },
                        trailingIcon = { CopySuggestionIcon(sug) },
                    )
                }
            }
        }
    }
}

/** Copie un texte dans le presse-papier + toast discret. */
fun copyToClipboard(context: android.content.Context, text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("suggestion", text))
    AppToast.post("Copié : ${text.take(40)}")
}

/** Icône copier compacte pour une suggestion (chip). */
@Composable
fun CopySuggestionIcon(text: String) {
    val context = LocalContext.current
    Icon(
        Icons.Default.ContentCopy,
        contentDescription = "Copier « $text »",
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .size(28.dp)
            .clickable { copyToClipboard(context, text) }
            .padding(6.dp),
    )
}
