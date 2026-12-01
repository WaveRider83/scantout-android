package com.ric.scantoutv5.wo

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Normalisation pour la recherche (minuscule, sans accents ni ponctuation). */
internal fun normLoose(s: String): String =
    java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9]+"), "")

/**
 * Menu déroulant de sélection de champ avec recherche au fil de la frappe.
 * Renvoie via [onPick] : FIELD_IGNORE, le nom d'un WoField, une clé "custom:<id>", ou "__new__" pour « Nouveau champ… ».
 */
@Composable
fun MappingFieldDropdown(
    currentKey: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    buttonModifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val q = normLoose(filter)
    fun match(label: String) = q.isBlank() || normLoose(label).contains(q)

    androidx.compose.foundation.layout.Box(modifier) {
        OutlinedButton(onClick = { filter = ""; expanded = true }, modifier = buttonModifier) {
            Text(MappingKeys.labelOf(context, currentKey), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            OutlinedTextField(
                value = filter, onValueChange = { filter = it },
                singleLine = true,
                placeholder = { Text("Rechercher un champ…") },
                modifier = Modifier.width(260.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            )
            if (match("ignorer")) {
                DropdownMenuItem(text = { Text("— Ignorer —") }, onClick = { onPick(FIELD_IGNORE); expanded = false })
            }
            WoField.entries.filter { it != WoField.NONE && match(it.label) }.forEach { f ->
                DropdownMenuItem(text = { Text(f.label) }, onClick = { onPick(f.name); expanded = false })
            }
            val customs = CustomFields.list(context).filter { match(it.label) }
            if (customs.isNotEmpty()) {
                HorizontalDivider()
                Text("Champs personnalisés", style = androidx.compose.material3.MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                customs.forEach { cf ->
                    DropdownMenuItem(text = { Text("✚ " + cf.label) }, onClick = { onPick(MappingKeys.customKey(cf.id)); expanded = false })
                }
            }
            if (!match("ignorer") && WoField.entries.none { it != WoField.NONE && match(it.label) } && customs.isEmpty()) {
                Text("Aucun champ trouvé", style = androidx.compose.material3.MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("＋ Nouveau champ…", color = androidx.compose.material3.MaterialTheme.colorScheme.primary) },
                onClick = { onPick("__new__"); expanded = false },
            )
        }
    }
}
