package com.ric.scantoutv5.wo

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Écran « Gestion de la base locale » : liste, édition, suppression, import fichier, vidage. */
@Composable
fun BaseScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    var revision by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<WoClient?>(null) }
    var deleteTarget by remember { mutableStateOf<WoClient?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var showMappings by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }

    val all = remember(revision) { WoClients.all(context) }
    val filtered = remember(all, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) all else all.filter {
            (listOf(it.name, it.sn, it.modele, it.siren, it.phone, it.address, it.attention, it.vat)
                + it.extra.values.toList())
                .any { v -> v.lowercase().contains(q) }
        }
    }

    if (showMappings) {
        ImportProfilesScreen(onClose = { showMappings = false })
        return
    }
    if (showImport) {
        ImportFlow(
            onClose = { imported ->
                showImport = false
                revision++
            }
        )
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Fermer") }
            Text("Base locale", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${all.size} fiche(s)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Rechercher (nom, SN, modèle, SIREN, téléphone…)") },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(4.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(filtered, key = { "${it.sn}|${it.name}|${it.updatedAt}|${it.hashCode()}" }) { c ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name.ifBlank { "(sans nom)" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(
                            listOf(c.sn.takeIf { it.isNotBlank() }, c.modele.takeIf { it.isNotBlank() },
                                  listOf(c.address.takeIf { it.isNotBlank() }).joinToString(" ").takeIf { it.isNotBlank() })
                                .filterNotNull().joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { editing = c }) { Icon(Icons.Default.Edit, contentDescription = "Modifier") }
                    IconButton(onClick = { deleteTarget = c }) { Icon(Icons.Default.Delete, contentDescription = "Supprimer") }
                }
            }
            if (filtered.isEmpty()) {
                item { Text("Aucune fiche.", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = { showImport = true }, modifier = Modifier.weight(1f)) { Text("Importer un fichier…") }
            OutlinedButton(onClick = { showMappings = true }, modifier = Modifier.weight(1f)) { Text("Mappings…", maxLines = 1) }
            TextButton(onClick = { confirmClear = true }) { Text("Vider", color = MaterialTheme.colorScheme.error) }
        }
    }

    // ---- Édition d'une fiche ----
    editing?.let { c ->
        var name by remember(c) { mutableStateOf(c.name) }
        var address by remember(c) { mutableStateOf(c.address) }
        var phone by remember(c) { mutableStateOf(c.phone) }
        var attention by remember(c) { mutableStateOf(c.attention) }
        var vat by remember(c) { mutableStateOf(c.vat) }
        var siren by remember(c) { mutableStateOf(c.siren) }
        var siret by remember(c) { mutableStateOf(c.siret) }
        var contract by remember(c) { mutableStateOf(c.contract) }
        var modele by remember(c) { mutableStateOf(c.modele) }
        var sn by remember(c) { mutableStateOf(c.sn) }
        var wStart by remember(c) { mutableStateOf(c.wStart) }
        var wEnd by remember(c) { mutableStateOf(c.wEnd) }
        val customFields = remember { CustomFields.list(context) }
        var customValues by remember(c) { mutableStateOf(customFields.associate { it.id to (c.extra[it.id] ?: "") }) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Modifier la fiche") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nom client") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(sn, { sn = it }, label = { Text("SN / n° de série") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(modele, { modele = it }, label = { Text("Modèle") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(address, { address = it }, label = { Text("Adresse") }, singleLine = false, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(phone, { phone = it }, label = { Text("Téléphone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(attention, { attention = it }, label = { Text("À l'attention de") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(siren, { siren = it }, label = { Text("SIREN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(siret, { siret = it }, label = { Text("SIRET") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(vat, { vat = it }, label = { Text("N° TVA") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(contract, { contract = it }, label = { Text("Type de contrat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(wStart, { wStart = it }, label = { Text("Warranty start") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(wEnd, { wEnd = it }, label = { Text("Warranty End") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    if (customFields.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text("Champs personnalisés", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        customFields.forEach { cf ->
                            val v = customValues[cf.id] ?: ""
                            OutlinedTextField(v, { nv -> customValues = customValues + (cf.id to nv) },
                                label = { Text(cf.label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val knownIds = customFields.map { it.id }.toSet()
                    val mergedExtra = c.extra.toMutableMap().also { m ->
                        knownIds.forEach { id ->
                            val v = customValues[id]?.trim().orEmpty()
                            if (v.isBlank()) m.remove(id) else m[id] = v
                        }
                    }
                    val updated = c.copy(
                        name = name.trim(), address = address.trim(), phone = phone.trim(), attention = attention.trim(),
                        vat = vat.trim().uppercase(), siren = siren.trim(), siret = siret.trim(), contract = contract.trim(),
                        modele = modele.trim(), sn = sn.trim(), wStart = wStart.trim(), wEnd = wEnd.trim(),
                        extra = mergedExtra,
                    )
                    WoClients.replace(context, c, updated)
                    revision++; editing = null
                }) { Text("Enregistrer") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Annuler") } },
        )
    }

    // ---- Suppression d'une fiche ----
    deleteTarget?.let { c ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Supprimer cette fiche ?") },
            text = { Text(listOf(c.name, c.sn).filter { it.isNotBlank() }.joinToString(" · ")) },
            confirmButton = {
                TextButton(onClick = { WoClients.remove(context, c); revision++; deleteTarget = null }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Annuler") } },
        )
    }

    // ---- Vider la base ----
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Vider la base locale ?") },
            text = { Text("Les ${all.size} fiches seront supprimées. Le fichier source n'est pas affecté.") },
            confirmButton = {
                TextButton(onClick = { WoClients.clear(context); revision++; confirmClear = false }) { Text("Effacer") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Annuler") } },
        )
    }
}
