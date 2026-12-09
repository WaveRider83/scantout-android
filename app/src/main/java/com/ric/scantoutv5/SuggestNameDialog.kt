package com.ric.scantoutv5

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import java.io.File

// Boîte de nommage partagée (caméra / historique) : nom + suggestions intelligentes + option racine.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SuggestNameDialog(
    title: String,
    initial: String,
    suggestions: List<Suggestion>,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    parentName: String? = null,
    atRoot: Boolean = false,
    onAtRootChange: (Boolean) -> Unit = {},
    rememberKey: String = "group-name"
) {
    var name by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (parentName != null && !atRoot) "Sous-groupe de « $parentName »" else title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Nom du groupe") },
                    placeholder = { Text("ex. Devis Dupont") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), name) })
                if (parentName != null) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable { onAtRootChange(!atRoot) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = atRoot, onCheckedChange = onAtRootChange)
                        Spacer(Modifier.width(6.dp))
                        Text("Créer à la racine (sinon dans « $parentName »)", style = MaterialTheme.typography.bodySmall)
                    }
                }
                                    SuggestionChips(suggestions.distinctBy { it.text.uppercase() }, onPick = { name = it }, modifier = Modifier.fillMaxWidth(), rememberKey = rememberKey)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(name.trim().ifBlank { initial }) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}
