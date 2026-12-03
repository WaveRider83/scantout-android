package com.ric.scantoutv5

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Liste plate et défilante de TOUS les groupes (parcours profondeur d'abord, indentée par niveau).
 * - Mode normal (pickTarget == null) : tap = activer le groupe pour la caméra.
 * - Mode destination (pickTarget != null) : tap = choisir cette destination ; la racine est une destination valide.
 */
@Composable
fun GroupExplorerDialog(
    groups: List<CaptureGroup>,
    activeGroupId: String?,
    onSelectActive: (String?) -> Unit,
    onEdit: (String) -> Unit,
    onDeleteRequest: (String) -> Unit,
    onNewSubgroup: (String?) -> Unit,
    onDismiss: () -> Unit,
    pickTarget: ((String?) -> Unit)? = null,
    onPickNewFolder: ((String?) -> Unit)? = null,
    selectionCount: Int = 0,
) {
    var query by remember { mutableStateOf("") }
    // Repli par défaut : seules les racines sont visibles ; chevron pour déplier un nœud avec enfants
    var expandedIds by remember { mutableStateOf(emptySet<String>()) }
    val byParent = groups.groupBy { it.parentId }
    val subCounts = groups.groupBy { it.parentId }.mapValues { it.value.size }
    val totals = remember(groups) {
        val bp = groups.groupBy { it.parentId }
        val memo = HashMap<String, Int>()
        fun total(g: CaptureGroup): Int = memo.getOrPut(g.id) { g.pages.size + bp[g.id].orEmpty().sumOf { total(it) } }
        groups.associate { it.id to total(it) }
    }
    // Liste aplatie en profondeur d'abord, avec profondeur — c'est elle qui garantit que tout est atteignable en scrollant.
    val flat: List<Pair<CaptureGroup, Int>> = remember(groups, expandedIds) {
        val out = mutableListOf<Pair<CaptureGroup, Int>>()
        fun walk(parentId: String?, depth: Int, guard: Int = 0) {
            if (guard > 32) return
            byParent[parentId].orEmpty().sortedBy { it.name.lowercase() }.forEach { g ->
                out.add(g to depth)
                if (g.id in expandedIds) walk(g.id, depth + 1, guard + 1)
            }
        }
        walk(null, 0)
        // groupes orphelins (parent disparu) — toujours visibles tout en bas
        val seen = out.map { it.first.id }.toSet()
        groups.filter { it.id !in seen }.forEach { out.add(it to 0) }
        out
    }
    val searching = query.isNotBlank()
    val visible = if (searching) {
        val q = query.trim().lowercase()
        val all = mutableListOf<Pair<CaptureGroup, Int>>()
        fun walkAll(parentId: String?, depth: Int, guard: Int = 0) {
            if (guard > 32) return
            byParent[parentId].orEmpty().sortedBy { it.name.lowercase() }.forEach { g ->
                all.add(g to depth); walkAll(g.id, depth + 1, guard + 1)
            }
        }
        walkAll(null, 0)
        all.filter { it.first.name.lowercase().contains(q) }
    } else flat

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (pickTarget != null && selectionCount > 0) "Déplacer $selectionCount élément(s)" else "Groupes (${groups.size})",
                        fontWeight = FontWeight.SemiBold, maxLines = 1
                    )
                    if (pickTarget == null) {
                        Text(
                            if (activeGroupId == null) "Groupe actif : aucun" else "Groupe actif : ${groups.firstOrNull { it.id == activeGroupId }?.name.orEmpty()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }
                IconButton(onClick = { onNewSubgroup(null) }) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Nouveau dossier racine", tint = MaterialTheme.colorScheme.primary)
                }
            }
        },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().height(44.dp).padding(bottom = 2.dp),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                    placeholder = { Text("Rechercher un groupe…", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Text("✕") } }
                )
                if (pickTarget != null) {
                    Button(
                        onClick = { pickTarget(null) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                    ) {
                        Text(if (pickTarget != null) "Retirer de tout groupe (mettre à la racine)" else "Racine", maxLines = 1)
                    }
                    if (onPickNewFolder != null) {
                        OutlinedButton(
                            onClick = { onPickNewFolder(null) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Nouveau dossier à la racine → déplacer ici", maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                } else if (!searching) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelectActive(null) }
                            .padding(vertical = 7.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.FolderOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Aucun groupe", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        if (activeGroupId == null) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = "Groupe actif : aucun", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (visible.isEmpty()) {
                    Text(
                        if (searching) "Aucun groupe ne correspond à « $query »" else "Aucun groupe pour l'instant",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp, horizontal = 6.dp)
                    )
                }
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(visible, key = { it.first.id }) { (g, depth) ->
                        val subs = subCounts[g.id] ?: 0
                        val hasKids = (subCounts[g.id] ?: 0) > 0
                        val isCollapsed = g.id !in expandedIds
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasKids && !searching) {
                                IconButton(onClick = { expandedIds = if (isCollapsed) expandedIds + g.id else expandedIds - g.id }, modifier = Modifier.size(26.dp)) {
                                    Icon(if (isCollapsed) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowDown, contentDescription = if (isCollapsed) "Déplier" else "Replier", modifier = Modifier.size(20.dp))
                                }
                            } else {
                                Spacer(Modifier.width(26.dp))
                            }
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (pickTarget != null) pickTarget(g.id)
                                        else { onSelectActive(g.id); onDismiss() }
                                    }
                                    .padding(start = (depth * 16).dp + 2.dp, top = 2.dp, bottom = 2.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (depth > 0) {
                                    Text("↳", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(4.dp))
                                }
                                Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(g.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(
                                        buildString {
                                            append("${totals[g.id] ?: g.pages.size} p.")
                                            if (subs > 0) append(" · $subs doss.")
                                            if (g.notes.isNotBlank()) append(" · ✎")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (pickTarget == null && activeGroupId == g.id) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = "Groupe actif caméra", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                }
                            }
                            if (pickTarget != null) {
                                IconButton(onClick = { pickTarget(g.id) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.Check, contentDescription = "Déplacer ici", tint = MaterialTheme.colorScheme.primary)
                                }
                            } else {
                                IconButton(onClick = { onNewSubgroup(g.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Nouveau sous-groupe", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onEdit(g.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "Fiche du groupe", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } }
    )
}
