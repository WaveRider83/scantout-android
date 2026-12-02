package com.ric.scantoutv5

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PhotoCamera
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
 * Explorateur de groupes façon gestionnaire de fichiers :
 * fil d'Ariane, drill-in dossier par dossier, actions directes par ligne
 * (activer / sous-groupe / renommer / supprimer).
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
    /** Non-null = mode « choisir une destination » : chaque dossier devient un bouton « Déplacer ici » et la racine est une destination valide (retirer des groupes). */
    pickTarget: ((String?) -> Unit)? = null,
    /** Mode « choisir une destination » uniquement : crée un nouveau dossier (dans le dossier courant) puis y déplace la sélection. Reçoit l'id du dossier courant (null = racine). */
    onPickNewFolder: ((String?) -> Unit)? = null,
    selectionCount: Int = 0,
) {
    var currentId by remember { mutableStateOf<String?>(if (pickTarget != null) null else activeGroupId) }
    var query by remember { mutableStateOf("") }
    val byId = groups.associateBy { it.id }
    val byParent = groups.groupBy { it.parentId }
    val subCounts = groups.groupBy { it.parentId }.mapValues { it.value.size }
    val totals = remember(groups) {
        val byParent = groups.groupBy { it.parentId }
        val memo = HashMap<String, Int>()
        fun total(g: CaptureGroup): Int = memo.getOrPut(g.id) { g.pages.size + byParent[g.id].orEmpty().sumOf { total(it) } }
        groups.associate { it.id to total(it) }
    }
    val children = byParent[currentId].orEmpty().sortedBy { it.name.lowercase() }
    val pathOf: (CaptureGroup) -> String = { g ->
        val parts = mutableListOf<String>()
        var cur: String? = g.parentId
        var guard = 0
        while (cur != null && guard++ < 32) {
            val p = byId[cur] ?: break
            parts.add(0, p.name); cur = p.parentId
        }
        parts.joinToString(" / ")
    }
    val searching = query.isNotBlank()
    val visible = if (searching)
        groups.filter { it.name.contains(query.trim(), ignoreCase = true) }.sortedBy { it.name.lowercase() }
    else children

    // Chemin racine → courant
    val path = remember(currentId, groups) {
        val out = mutableListOf<CaptureGroup>()
        var cur = currentId?.let { byId[it] }
        var guard = 0
        while (cur != null && guard++ < 32) { out.add(0, cur); cur = cur.parentId?.let { byId[it] } }
        out
    }
    val currentName = path.lastOrNull()?.name ?: "Racine"
    if (pickTarget == null) {
        LaunchedEffect(currentId) { onSelectActive(currentId) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (currentId != null) {
                    IconButton(onClick = { currentId = path.dropLast(1).lastOrNull()?.id }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Dossier parent")
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (pickTarget != null && selectionCount > 0) "Déplacer $selectionCount élément(s)" else "Groupes",
                        fontWeight = FontWeight.SemiBold, maxLines = 1
                    )
                    if (pickTarget == null) {
                        Text(
                            if (currentId == null) "Racine — aucun groupe actif" else "Ouvert : ${currentName} (actif)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }
                if (pickTarget == null) {
                    IconButton(onClick = { onNewSubgroup(currentId) }) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "Nouveau dossier ici", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        text = {
            Column {
                // Fil d'Ariane
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Racine",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (currentId == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable { currentId = null }.padding(4.dp)
                    )
                    path.forEach { g ->
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            g.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (g.id == currentId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { currentId = g.id }.padding(4.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    singleLine = true,
                    placeholder = { Text("Rechercher un groupe…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Text("✕") } }
                )
                if (pickTarget != null) {

                    Button(
                        onClick = { pickTarget(currentId) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                    ) {
                        Text(if (currentId == null) "Retirer de tout groupe (mettre à la racine)" else "Déplacer ici : « $currentName »")
                    }
                    if (onPickNewFolder != null) {
                        OutlinedButton(
                            onClick = { onPickNewFolder(currentId) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (currentId == null) "Nouveau dossier à la racine → déplacer ici" else "Nouveau sous-dossier ici → déplacer ici", maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    // Racine & non-recherche : option « Aucun groupe »
                    if (!searching && currentId == null && pickTarget == null) {
                        item(key = "__none__") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectActive(null); query = ""; currentId = null }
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
                    }
                    if (visible.isEmpty()) {
                        item {
                            Text(
                                if (searching) "Aucun groupe ne correspond à « $query »" else if (currentId == null) "Aucun groupe pour l'instant" else "Dossier vide",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 16.dp, horizontal = 6.dp)
                            )
                        }
                    }
                    items(visible, key = { it.id }) { g ->
                        val subs = subCounts[g.id] ?: 0
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clickable { if (searching) { query = "" }; currentId = g.id }
                                    .padding(vertical = 6.dp, horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(g.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(
                                        buildString {
                                            if (searching) { val p = pathOf(g); if (p.isNotBlank()) append("$p · ") }
                                            append("${totals[g.id] ?: g.pages.size} p.")
                                            if (subs > 0) append(" · $subs doss.")
                                            if (g.notes.isNotBlank()) append(" · ✎")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (activeGroupId == g.id) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = "Groupe actif caméra", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                }
                            }
                            // Actions directes
                            if (pickTarget != null) {
                                IconButton(onClick = { pickTarget(g.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.Check, contentDescription = "Déplacer ici", tint = MaterialTheme.colorScheme.primary)
                                }
                            } else {
                                IconButton(onClick = { onNewSubgroup(g.id) }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Nouveau sous-groupe", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onEdit(g.id) }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "Fiche du groupe", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    // État vide avec action (héritage)
                    if (!searching && currentId != null && visible.isEmpty() && pickTarget == null) {
                        item {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                FilledTonalButton(onClick = { onNewSubgroup(currentId) }) {
                                    Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Créer un sous-groupe")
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
