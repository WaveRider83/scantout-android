package com.ric.scantoutv5

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Pastilles de suggestion défilantes (1 ligne) avec loupe de filtrage.
 * Tap = choisir la suggestion. La loupe ouvre un champ de filtre inline.
 */
@Composable
fun SuggestionChips(
    suggestions: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val visible = if (q.isEmpty()) suggestions else suggestions.filter { it.contains(q, ignoreCase = true) }

    if (suggestions.isEmpty() && !searchOpen) return
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) query = "" }, modifier = Modifier.heightIn(min = 36.dp)) {
            Icon(
                if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                contentDescription = if (searchOpen) "Fermer le filtre" else "Filtrer les suggestions",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        if (searchOpen) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Filtrer…", style = MaterialTheme.typography.bodySmall) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.weight(1f).heightIn(min = 40.dp).padding(end = 4.dp),
            )
        }
        LazyRow(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (visible.isEmpty()) {
                item {
                    Text("Aucune correspondance", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(visible, key = { it }) { sug ->
                AssistChip(
                    onClick = { onPick(sug) },
                    label = {
                        Text(
                            sug,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp),
                        )
                    },
                    trailingIcon = { CopySuggestionIcon(sug) },
                )
            }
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
            .size(30.dp)
            .padding(6.dp)
            .then(Modifier)
            .clickable { copyToClipboard(context, text) },
    )
}
