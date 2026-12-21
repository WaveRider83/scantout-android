package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Rayons

import com.ric.scantoutv5.theme.Couleur

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalContext
import java.io.File

/**
 * Sélecteur de groupe (feuille basse) : arbre dépliable, replié par défaut,
 * déplié automatiquement jusqu'au groupe actif. Tap sur une ligne = activer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupPickerSheet(
    groups: List<CaptureGroup>,
    activeGroupId: String?,
    onPick: (String?) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
    // Mode « déplacer » : tap sur un groupe = choisir comme destination (au lieu d'activer)
    pickTarget: ((String?) -> Unit)? = null,
    onPickNewFolder: ((String?) -> Unit)? = null,
    selectionCount: Int = 0,
    onGroupsChanged: (() -> Unit)? = null,
    showManage: Boolean = true,
    onNewParent: (() -> Unit)? = null,
) {
    val pickMode = pickTarget != null
    val ctx = LocalContext.current
    var showNewSub by remember { mutableStateOf(false) }
    var createAtRoot by remember { mutableStateOf(false) }
    val byId = remember(groups) { groups.associateBy { it.id } }
    val byParent = remember(groups) { groups.groupBy { it.parentId } }

    // Déplié par défaut : tous les ancêtres du groupe actif
    var expanded by remember(groups) {
        mutableStateOf(buildSet {
            var cur = activeGroupId?.let { byId[it] }
            var guard = 0
            while (cur?.parentId != null && guard++ < 64) {
                add(cur.parentId!!)
                cur = byId[cur.parentId]
            }
        })
    }

    data class Row(val g: CaptureGroup, val depth: Int, val hasChildren: Boolean, val isOpen: Boolean)
    val rows = remember(groups, expanded) {
        buildList {
            fun walk(parentId: String?, depth: Int) {
                byParent[parentId]?.sortedBy { it.name.lowercase() }?.forEach { g ->
                    val kids = byParent[g.id].orEmpty()
                    val open = g.id in expanded
                    add(Row(g, depth, kids.isNotEmpty(), open))
                    if (open) walk(g.id, depth + 1)
                }
            }
            walk(null, 0)
        }
    }

    // Défiler sur le groupe actif à l'ouverture
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        val idx = rows.indexOfFirst { it.g.id == activeGroupId }
        if (idx >= 0) listState.scrollToItem(idx)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            // En-tête
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (pickMode) "Déplacer $selectionCount élément(s) vers…" else "Groupe actif",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, contentDescription = "Fermer") }
            }

            // Ligne « Sans groupe » (capture à la racine)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(Rayons.Card)
                    .clickable { if (pickTarget != null) pickTarget(null) else onPick(null) }
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Inbox, contentDescription = null,
                    tint = if (!pickMode && activeGroupId == null) Couleur.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp))
                Spacer10()
                Text(
                    if (pickMode) "Racine (retirer du groupe)" else "Sans groupe",
                    modifier = Modifier.weight(1f),
                    color = if (!pickMode && activeGroupId == null) Couleur.primary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (!pickMode && activeGroupId == null) FontWeight.Bold else FontWeight.Normal,
                )
                if (!pickMode && activeGroupId == null) Icon(Icons.Outlined.Check, contentDescription = "Actif", tint = Couleur.primary)
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

            if (rows.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Aucun groupe pour l'instant.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 460.dp)) {
                    items(rows, key = { it.g.id }) { row ->
                        val g = row.g
                        val isActive = !pickMode && g.id == activeGroupId
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = (8 + row.depth * 20).dp)
                                .clip(Rayons.Card)
                                .clickable { if (pickTarget != null) pickTarget(g.id) else onPick(g.id) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Chevron (déplier/replier) — zone tactile dédiée
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(Rayons.Small)
                                    .clickable(enabled = row.hasChildren) {
                                        expanded = if (row.isOpen) expanded - g.id else expanded + g.id
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (row.hasChildren) {
                                    Icon(
                                        if (row.isOpen) Icons.Outlined.KeyboardArrowDown else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                        contentDescription = if (row.isOpen) "Replier" else "Déplier",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Icon(
                                if (row.isOpen) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = if (isActive) Couleur.primary else Color(0xFFD9B95B),
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer10()
                            Text(
                                g.name,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (isActive) Couleur.primary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                            )
                            Text(
                                "${g.pages.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                            if (isActive) Icon(Icons.Outlined.Check, contentDescription = "Actif", tint = Couleur.primary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            if (pickMode) {
                if (onPickNewFolder != null) {
                    if (activeGroupId != null) {
                        val activeName = byId[activeGroupId]?.name
                        TextButton(onClick = { onPickNewFolder(activeGroupId) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                            Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                            Text("Nouveau groupe dans « $activeName » → déplacer ici")
                        }
                    }
                    TextButton(onClick = { onPickNewFolder(null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text("Nouveau dossier à la racine → déplacer ici")
                    }
                }
                if (onNewParent != null) {
                    TextButton(onClick = onNewParent, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text("Créer un groupe parent pour la sélection…")
                    }
                }
            } else if (!pickMode) {
                val activeName = activeGroupId?.let { id -> byId[id]?.name }
                TextButton(onClick = { createAtRoot = false; showNewSub = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                    Text(if (activeName != null) "Nouveau groupe dans « $activeName »…" else "Nouveau groupe…")
                }
                if (showManage) {
                    TextButton(onClick = onManage, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        Icon(Icons.Outlined.FolderSpecial, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text("Gérer les groupes dans l'historique…")
                    }
                }
            }
        }
    }
    // Création d'un groupe (sous-groupe du groupe actif, ou racine si demandé) — avec suggestions intelligentes
    if (showNewSub) {
        val parentName = activeGroupId?.let { byId[it]?.name }
        val suggestions = remember(showNewSub) {
            activeGroupId?.let { Suggestions.rankedForActiveGroup(ctx, it) } ?: emptyList()
        }
        SuggestNameDialog(
            title = "Nouveau groupe",
            initial = "",
            suggestions = suggestions,
            confirmLabel = "Créer",
            onDismiss = { showNewSub = false },
            parentName = parentName,
            atRoot = createAtRoot,
            onAtRootChange = { createAtRoot = it },
            onConfirm = { name ->
                val parent = if (createAtRoot) null else activeGroupId
                val created = GroupsStore.create(ctx, name, parent)
                onGroupsChanged?.invoke()
                showNewSub = false
                onPick(created.id)
            },
        )
    }
}

@Composable
private fun Spacer10() {
    androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
}
