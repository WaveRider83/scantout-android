package com.ric.scantoutv5

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Suggestions défilantes horizontalement : toutes les suggestions intelligentes,
 * une ligne, tap = appliquer, icône copier à droite de chaque chip.
 */
@Composable
fun SuggestionChips(
    suggestions: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (suggestions.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        suggestions.forEach { sug ->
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

/** Copie un texte dans le presse-papier + toast discret. */
fun copyToClipboard(context: android.content.Context, text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("suggestion", text))
    android.widget.Toast.makeText(context, "Copié : ${text.take(40)}", android.widget.Toast.LENGTH_SHORT).show()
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
            .padding(5.dp)
            .clickable { copyToClipboard(context, text) },
    )
}
