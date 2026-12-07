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
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Liste plate et défilante de TOUS les groupes (parcours profondeur d'abord, indentée par niveau).
 * - Mode normal (pickTarget == null) : tap = activer le groupe pour la caméra (pas de désélection possible).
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
    // Sélection en attente (validée par le bouton « Valider ») et bascule chemin/navigation complète
    var pendingId by remember { mutableStateOf(activeGroupId) }
    var browseAll by remember { mutableStateOf(false) }
    // Emplacement courant de navigation (fil d'Ariane) ; null = racine.
    // Démarre sur le parent du groupe actif pour que celui-ci soit visible et coché.
    var currentId by remember { mutableStateOf(groups.firstOrNull { it.id == activeGroupId }?.parentId) }
    // Fil d'Ariane = chemin du groupe sélectionné (pendingId), indépendamment de la navigation
    val activePath: List<CaptureGroup> = remember(groups, pendingId) {
        val byId = groups.associateBy { it.id }
        buildList {
            var cur = pendingId?.let { byId[it] }
            var guard = 0
            while (cur != null && guard++ < 32) { add(0, cur); cur = cur.parentId?.let { byId[it] } }
        }
    }
    // Tout replié par défaut ; chevron pour déplier un nœud avec enfants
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
    } else if (browseAll) flat
    else byParent[currentId].orEmpty().sortedBy { it.name.lowercase() }.map { it to 0 }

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
                        Row(
                            Modifier
                                .height(36.dp)
                                .horizontalScroll(rememberScrollState())
                                .padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Racine",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                fontWeight = if (pendingId == null) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (pendingId == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clickable { currentId = null }.padding(4.dp)
                            )
                            activePath.forEach { crumb ->
                                Text(" › ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    crumb.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (crumb.id == pendingId) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (crumb.id == pendingId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.clickable { currentId = crumb.id }.padding(4.dp)
                                )
                            }
                        }
                    }
                }
                IconButton(modifier = Modifier.size(48.dp), onClick = { onNewSubgroup(null) }) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Nouveau dossier racine", tint = MaterialTheme.colorScheme.primary)
                }
            }
        },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(bottom = 4.dp).semantics { contentDescription = "Rechercher un groupe" },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                    placeholder = { Text("Rechercher un groupe…", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(modifier = Modifier.size(48.dp), onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Effacer la recherche", modifier = Modifier.size(18.dp)) } }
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
                } else if (!searching && pickTarget != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { pendingId = null }
                            .padding(vertical = 7.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.FolderOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Aucun groupe", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        if (pendingId == null) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = "Groupe choisi : aucun", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (visible.isEmpty()) {
                    Text(
                        if (searching) "Aucun groupe ne correspond à « $query »" else if (browseAll) "Aucun groupe pour l'instant" else "Aucun sous-groupe ici",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp, horizontal = 6.dp)
                    )
                }
                if (pickTarget == null && !searching) {
                    TextButton(
                        onClick = { browseAll = !browseAll },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (browseAll) "◂ Chemin du groupe actif uniquement" else "Tous les groupes…", maxLines = 1)
                    }
                }
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(visible, key = { it.first.id }) { (g, depth) ->
                        val subs = subCounts[g.id] ?: 0
                        val hasKids = (subCounts[g.id] ?: 0) > 0
                        val isCollapsed = g.id !in expandedIds
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Chevron dédié : navigation (browse) / dépliage (recherche ou « Tous les groupes »)
                            if (hasKids) {
                                IconButton(
                                    onClick = {
                                        if (searching || browseAll) {
                                            expandedIds = if (isCollapsed) expandedIds + g.id else expandedIds - g.id
                                        } else {
                                            currentId = g.id
                                        }
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        if (searching || browseAll) {
                                            if (isCollapsed) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowDown
                                        } else Icons.Default.KeyboardArrowRight,
                                        contentDescription = "Ouvrir le groupe",
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            } else {
                                Spacer(Modifier.width(22.dp))
                            }
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (pickTarget != null) pickTarget(g.id)
                                        else pendingId = g.id
                                    }
                                    .padding(start = (depth * 12).dp + 2.dp, top = 0.dp, bottom = 0.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (depth > 0) {
                                    Text("↳", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(4.dp))
                                }
                                Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(g.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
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
                                if (pickTarget == null && pendingId == g.id) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = "Groupe actif caméra", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                }
                            }
                            if (pickTarget != null) {
                                IconButton(onClick = { pickTarget(g.id) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.Check, contentDescription = "Déplacer ici", tint = MaterialTheme.colorScheme.primary)
                                }
                            } else {
                                IconButton(onClick = { pendingId = g.id }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.Check, contentDescription = "Choisir ce groupe", tint = if (pendingId == g.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onNewSubgroup(g.id) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Nouveau sous-groupe", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onEdit(g.id) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "Fiche du groupe", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (pickTarget != null) {
                TextButton(onClick = onDismiss) { Text("Fermer") }
            } else {
                Row {
                    TextButton(onClick = onDismiss) { Text("Annuler") }
                    TextButton(onClick = { onSelectActive(pendingId); onDismiss() }) { Text("Valider", fontWeight = FontWeight.Bold) }
                }
            }
        }
    )
}
