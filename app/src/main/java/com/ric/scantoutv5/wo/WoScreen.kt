package com.ric.scantoutv5.wo

import com.ric.scantoutv5.OcrSelectionStore
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DATE_FMT = SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE)
private val TIME_FMT = SimpleDateFormat("HH:mm", Locale.FRANCE)
private val ISO_FMT = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE)

private fun parseDateLoose(s: String): Date? {
    val t = s.trim()
    for (f in listOf(DATE_FMT, ISO_FMT)) {
        try { return f.parse(t) } catch (_: Exception) {}
    }
    return null
}

private fun ocrTokensOf(context: android.content.Context, path: String?): List<String> {
    if (path == null) return emptyList()
    val f = File(path)
    val text = OcrSelectionStore.loadText(context, f.name)?.takeIf { it.isNotBlank() }
        ?: OcrSelectionStore.load(context, f.name).joinToString("\n")
    if (text.isBlank()) return emptyList()
    val rx = Regex("[A-Za-z0-9][A-Za-z0-9/._-]{3,23}[A-Za-z0-9]")
    return rx.findAll(text).map { it.value.trim('-', '_', '.', '/') }
        .filter { it.length in 5..25 }
        .distinctBy { it.uppercase() }
        .take(30)
        .toList()
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    placeholder: String = "",
) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
        singleLine = singleLine,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun SectionCard(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun WoScreen(sourcePath: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("wo_prefs", android.content.Context.MODE_PRIVATE) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val ocrTokens = remember { ocrTokensOf(context, sourcePath) }
    val snCandidates = remember(ocrTokens) {
        ocrTokens.filter { t -> t.any { it.isDigit() } && t.any { it.isLetter() } }
            .sortedByDescending { it.length }
            .take(8)
    }
    val modeleCandidates = remember(ocrTokens) {
        ocrTokens.filter { it.any { c -> c.isLetter() } }.take(8)
    }

    var sn by remember { mutableStateOf(snCandidates.firstOrNull() ?: "") }
    var modele by remember { mutableStateOf("") }
    var matricule by remember { mutableStateOf("") }
    var clientName by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var attention by remember { mutableStateOf("") }
    var siren by remember { mutableStateOf("") }
    var vat by remember { mutableStateOf("") }
    var contract by remember { mutableStateOf(prefs.getString("contract", "Full Risk") ?: "Full Risk") }
    var wStart by remember { mutableStateOf("") }
    var wEnd by remember { mutableStateOf("") }
    var garantieManual by remember { mutableStateOf<String?>(null) }
    var callDate by remember { mutableStateOf(DATE_FMT.format(Date())) }
    var callTime by remember { mutableStateOf(TIME_FMT.format(Date())) }
    var down by remember { mutableStateOf("0% down") }
    var desc by remember { mutableStateOf("") }
    var technician by remember { mutableStateOf(prefs.getString("technician", "Cedric Burnotte") ?: "Cedric Burnotte") }

    val garantieAuto = remember(wEnd) {
        val d = parseDateLoose(wEnd)
        when {
            wEnd.isBlank() || d == null -> ""
            !d.before(java.util.Date()) -> "Sous garantie"
            else -> "Hors garantie"
        }
    }
    val garantieLine = garantieManual ?: garantieAuto

    // Recherche dans la base locale
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(listOf<WoClient>()) }
    var dbCount by remember { mutableStateOf(WoClients.count(context)) }
    fun runSearch(q: String) {
        query = q
        results = if (q.length >= 2) WoClients.search(context, q, 8) else emptyList()
    }
    fun fillFrom(c: WoClient) {
        clientName = c.name; address = c.address; phone = c.phone; attention = c.attention
        vat = c.vat; siren = c.siren; if (c.contract.isNotBlank()) contract = c.contract
        if (c.modele.isNotBlank()) modele = c.modele
        if (c.sn.isNotBlank()) sn = c.sn
        if (c.wStart.isNotBlank()) wStart = c.wStart
        if (c.wEnd.isNotBlank()) wEnd = c.wEnd
        query = ""; results = emptyList()
    }

    // --- Profils technicien/ingénieur ---
    var profiles by remember { mutableStateOf(WoProfiles.all(context)) }
    var selectedProfileId by remember { mutableStateOf(prefs.getString("wo_profile", null)) }
    var showProfiles by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<WoProfile?>(null) }
    var drawingSignature by remember { mutableStateOf(false) }
    var confirmDeleteProfile by remember { mutableStateOf<WoProfile?>(null) }
    val selectedProfile = profiles.firstOrNull { it.id == selectedProfileId }

    // --- Import de fichier tableur ---
    var importedRows by remember { mutableStateOf<List<List<String>>?>(null) }
    var importedIsXlsx by remember { mutableStateOf(true) }
    var mapping by remember { mutableStateOf<Map<Int, WoField>>(emptyMap()) }
    var tableWidth by remember { mutableStateOf(0) }
    var headerLabels by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingSignature by remember { mutableStateOf("") }
    var headerRowIndex by remember { mutableStateOf(0) }
    var showClearDb by remember { mutableStateOf(false) }
    var viesState by remember { mutableStateOf<String?>(null) } // null, "…", "OK", "Invalide", "Erreur"
    var toast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            kotlinx.coroutines.delay(4000); toast = null
        }
    }

    fun importUri(uri: Uri) {
        scope.launch {
            val parsed = withContext(Dispatchers.IO) {
                try {
                    val name = uri.lastPathSegment?.lowercase() ?: ""
                    val isCsv = name.endsWith(".csv") || name.endsWith(".txt")
                    val rows = if (isCsv) {
                        importedIsXlsx = false
                        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                        ImportTable.readCsv(text.removePrefix("﻿"))
                    } else {
                        importedIsXlsx = true
                        context.contentResolver.openInputStream(uri)?.use { ImportTable.readXlsx(it) } ?: emptyList()
                    }
                    if (rows.isEmpty()) return@withContext null
                    val preview = ImportTable.analyze(rows)
                    val known = ImportProfiles.load(context, preview.signature)
                    Triple(rows, if (known != null) preview.copy(suggested = known) else preview, preview.signature)
                } catch (e: Exception) {
                    null
                }
            }
            if (parsed == null) { toast = "Import impossible : fichier illisible"; return@launch }
            val (rows, preview, sig) = parsed
            importedRows = rows
            pendingSignature = sig
            headerLabels = preview.headers
            tableWidth = preview.headers.size
            headerRowIndex = ImportTable.detectHeaderRow(rows)
            mapping = preview.suggested
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importUri(uri)
    }

    val sigImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val ep = editingProfile
        if (uri != null && ep != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext false
                        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext false
                        val maxW = 900
                        val scaled = if (bmp.width > maxW) android.graphics.Bitmap.createScaledBitmap(bmp, maxW, (bmp.height.toLong() * maxW / bmp.width).toInt().coerceAtLeast(1), true) else bmp
                        val out = java.io.ByteArrayOutputStream()
                        scaled.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                        java.io.File(WoProfiles.sigDir(context), "sig_${ep.id}.png").writeBytes(out.toByteArray())
                        true
                    } catch (e: Exception) { false }
                }
                if (ok) editingProfile = ep.copy(signatureFile = "sig_${ep.id}.png")
                else toast = "Image illisible"
            }
        }
    }

    // ============ ÉCRAN DE MAPPING (après choix de fichier) ============
    if (importedRows != null) {
        val rows = importedRows!!
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Text("Import du tableau", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("${rows.size} lignes · ${tableWidth} colonnes. Associe chaque colonne à un champ (ou « — Ignorer — »). L'association sera mémorisée pour ce format de fichier.",
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                for (col in 0 until tableWidth) {
                    val field = mapping[col] ?: WoField.NONE
                    var expanded by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Colonne ${'A' + (col % 26)} — « ${headerLabels.getOrElse(col) { "" }} »",
                                style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            Text(rows.drop(headerRowIndex + 1).take(2).joinToString(" | ") { it.getOrElse(col) { "" } },
                                style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            OutlinedButton(onClick = { expanded = true }) { Text(field.label, maxLines = 1) }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                WoField.entries.forEach { f ->
                                    DropdownMenuItem(text = { Text(f.label) }, onClick = {
                                        mapping = mapping.toMutableMap().apply { this[col] = f }
                                        expanded = false
                                    })
                                }
                            }
                        }
                    }
                    Divider()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { importedRows = null }, modifier = Modifier.weight(1f)) { Text("Annuler") }
                Button(onClick = {
                    val clean = mapping.filterValues { it != WoField.NONE }
                    val clients = ImportTable.toClients(rows, headerRowIndex, clean)
                    val n = WoClients.upsertAll(context, clients)
                    ImportProfiles.save(context, pendingSignature, clean)
                    dbCount = WoClients.count(context)
                    toast = "$n fiche(s) importée(s)"
                    importedRows = null
                }, modifier = Modifier.weight(1f)) { Text("Importer ${rows.size - headerRowIndex - 1} lignes") }
            }
        }
        return
    }

    // ============ ÉCRAN PROFILS (technicien / ingénieur) ============
    if (showProfiles) {
        fun persistProfile(p: WoProfile) {
            val saved = WoProfiles.upsert(context, p)
            profiles = WoProfiles.all(context)
            editingProfile = null
            selectedProfileId = selectedProfileId ?: saved.id
        }

        // ---- Éditeur de profil ----
        val ep = editingProfile
        if (ep != null) {
            val sigPath = if (ep.signatureFile.isNotBlank()) File(WoProfiles.sigDir(context), ep.signatureFile).takeIf { it.exists() } else null
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { editingProfile = null; showProfiles = profiles.isEmpty().let { true } }) {
                        Icon(androidx.compose.material.icons.Icons.Default.ArrowBack, contentDescription = "Retour")
                    }
                    Text("Profil", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                var name by remember(ep.id) { mutableStateOf(ep.name) }
                var role by remember(ep.id) { mutableStateOf(ep.role) }
                var email by remember(ep.id) { mutableStateOf(ep.email) }
                var matricule by remember(ep.id) { mutableStateOf(ep.matricule) }
                val sigFile = ep.signatureFile
                Field("Nom", name, { name = it }, placeholder = "Nom prénom")
                Spacer(Modifier.height(8.dp))
                Field("Fonction", role, { role = it }, placeholder = "Technicien / Ingénieur…")
                Spacer(Modifier.height(8.dp))
                Field("E-mail pro", email, { email = it }, placeholder = "prenom.nom@entreprise.fr")
                Spacer(Modifier.height(8.dp))
                Field("Matricule", matricule, { matricule = it })
                Spacer(Modifier.height(12.dp))
                Text("Signature", style = MaterialTheme.typography.labelLarge)
                if (drawingSignature) {
                    SignaturePad(
                        onSave = { bytes ->
                            val f = File(WoProfiles.sigDir(context), "sig_${ep.id}.png")
                            f.writeBytes(bytes)
                            editingProfile = ep.copy(signatureFile = f.name)
                            drawingSignature = false
                        },
                        onCancel = { drawingSignature = false }
                    )
                } else {
                    if (sigPath != null || sigFile.isNotBlank()) {
                        val f = if (sigPath != null) sigPath else File(WoProfiles.sigDir(context), sigFile)
                        val bmp = remember(sigFile) { android.graphics.BitmapFactory.decodeFile(f.absolutePath)?.let { android.graphics.Bitmap.createScaledBitmap(it, 440, (440f * it.height / it.width).toInt().coerceAtLeast(1), true) } }
                        if (bmp != null) {
                            androidx.compose.foundation.Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Signature",
                                modifier = Modifier.fillMaxWidth().height(120.dp)
                                    .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline))
                            )
                        }
                    } else {
                        Text("Aucune signature", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = { drawingSignature = true }) { Text("Dessiner") }
                        OutlinedButton(onClick = { sigImportLauncher.launch("image/*") }) { Text("Importer une image") }
                        if (sigFile.isNotBlank()) {
                            OutlinedButton(onClick = { WoProfiles.deleteSignature(context, ep.id); editingProfile = ep.copy(signatureFile = "") }) { Text("Effacer") }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Button(onClick = { persistProfile(ep.copy(name = name.trim(), role = role.trim(), email = email.trim(), matricule = matricule.trim())) },
                    modifier = Modifier.fillMaxWidth()) { Text("Enregistrer le profil") }
                Spacer(Modifier.height(24.dp))
            }
            return
        }

        // ---- Liste des profils ----
        Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showProfiles = false }) {
                    Icon(androidx.compose.material.icons.Icons.Default.ArrowBack, contentDescription = "Retour")
                }
                Text("Profils technicien / ingénieur", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { editingProfile = WoProfile() }) { Text("+ Nouveau") }
            }
            if (profiles.isEmpty()) {
                Text("Aucun profil. Crée-en un : il sera proposé dans le WO et sa signature sera intégrée au document.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
            }
            profiles.forEach { p ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name.ifBlank { "(sans nom)" }, fontWeight = FontWeight.Bold)
                            if (p.role.isNotBlank()) Text(p.role, style = MaterialTheme.typography.bodySmall)
                            if (p.email.isNotBlank()) Text(p.email, style = MaterialTheme.typography.bodySmall)
                            if (p.matricule.isNotBlank()) Text("Matricule : ${p.matricule}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (selectedProfileId == p.id) {
                            Text("Utilisé", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        } else {
                            TextButton(onClick = {
                                selectedProfileId = p.id
                                prefs.edit().putString("wo_profile", p.id).apply()
                                technician = p.name; matricule = p.matricule
                            }) { Text("Utiliser") }
                        }
                        IconButton(onClick = { editingProfile = p }) { Icon(androidx.compose.material.icons.Icons.Default.Edit, contentDescription = "Modifier") }
                        IconButton(onClick = { confirmDeleteProfile = p }) { Icon(androidx.compose.material.icons.Icons.Default.Delete, contentDescription = "Supprimer") }
                    }
                }
            }
        }
        confirmDeleteProfile?.let { p ->
            AlertDialog(
                onDismissRequest = { confirmDeleteProfile = null },
                title = { Text("Supprimer le profil ?") },
                text = { Text("« ${p.name} » et sa signature seront supprimés.") },
                confirmButton = { TextButton(onClick = { WoProfiles.delete(context, p.id); if (selectedProfileId == p.id) { selectedProfileId = null; prefs.edit().remove("wo_profile").apply() }; profiles = WoProfiles.all(context); confirmDeleteProfile = null }) { Text("Supprimer") } },
                dismissButton = { TextButton(onClick = { confirmDeleteProfile = null }) { Text("Annuler") } }
            )
        }
        return
    }

    // ============ FORMULAIRE WO ============
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(androidx.compose.material.icons.Icons.Default.ArrowBack, contentDescription = "Retour")
            }
            Text("Nouveau WO", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { showClearDb = true }) { Text("Base : $dbCount") }
        }
        toast?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // ---- Profil technicien / ingénieur ----
            SectionCard("Profil") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        selectedProfile?.let { p -> listOf(p.name, p.role).filter { it.isNotBlank() }.joinToString(" · ") }
                            ?: "Aucun profil — le WO partira sans signature",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = { showProfiles = true }) { Text("Profils…") }
                }
            }

            // ---- Machine ----
            SectionCard("Machine (cliché source)") {
                if (snCandidates.isNotEmpty()) {
                    Text("Jetons détectés dans le scan :", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        snCandidates.take(4).forEach { t ->
                            androidx.compose.material3.AssistChip(onClick = { sn = t }, label = { Text(t, maxLines = 1) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Field("SN", sn, { sn = it }, placeholder = "S…")
                Spacer(Modifier.height(8.dp))
                if (modeleCandidates.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        modeleCandidates.take(4).forEach { t ->
                            androidx.compose.material3.AssistChip(onClick = { modele = t }, label = { Text(t, maxLines = 1) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Modèle", modele, { modele = it }, modifier = Modifier.weight(1.4f))
                    Field("Matricule", matricule, { matricule = it }, modifier = Modifier.weight(1f))
                }
            }

            // ---- Client ----
            SectionCard("Client") {
                OutlinedTextField(
                    value = query, onValueChange = { runSearch(it) },
                    label = { Text("Rechercher dans la base (nom, SN, SIREN…)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(onClick = { pickFile.launch("*/*") }) {
                            Icon(androidx.compose.material.icons.Icons.Default.FileUpload, contentDescription = "Importer un tableau clients/machines")
                        }
                    }
                )
                if (results.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    results.forEach { c ->
                        TextButton(onClick = { fillFrom(c) }, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                listOf(c.name, c.sn.takeIf { it.isNotBlank() }, c.modele.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · "),
                                maxLines = 1, modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Divider()
                }
                Spacer(Modifier.height(8.dp))
                Field("Nom du client", clientName, { clientName = it })
                Spacer(Modifier.height(8.dp))
                Field("Adresse", address, { address = it }, singleLine = false)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Téléphone", phone, { phone = it }, modifier = Modifier.weight(1f))
                    Field("À l'attention de", attention, { attention = it }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field("SIREN", siren, { siren = it.filter(Char::isDigit).take(9) }, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        val t = tvaFrFromSiren(siren)
                        if (t != null) vat = t
                    }, enabled = siren.length == 9) { Text("TVA auto") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field("N° TVA", vat, { vat = it.uppercase() }, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        val digits = vat.filter { it.isDigit() }
                        if (vat.startsWith("FR", true) && digits.length >= 11) {
                            viesState = "…"
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { viesCheck(digits.takeLast(9)) }
                                viesState = if (ok == null) "Erreur réseau" else if (ok) "Valide ✓" else "Invalide ✗"
                            }
                        } else viesState = "Format FR attendu"
                    }) { Text("Valider (VIES)") }
                }
                viesState?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Warranty start (jj/mm/aaaa)", wStart, { wStart = it }, modifier = Modifier.weight(1f))
                    Field("Warranty End (jj/mm/aaaa)", wEnd, { wEnd = it }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Field("Type de contrat", contract, { contract = it })
                Spacer(Modifier.height(8.dp))
                Field("En-tête libre (1re ligne)", garantieLine, { garantieManual = it })
            }

            // ---- Intervention ----
            SectionCard("Intervention") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Date appel", callDate, { callDate = it }, modifier = Modifier.weight(1f))
                    Field("Heure", callTime, { callTime = it }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("0% down", "100% down").forEachIndexed { i, opt ->
                        SegmentedButton(
                            selected = down == opt,
                            onClick = { down = opt },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(opt) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Field("Technicien(s)", technician, { technician = it })
                Spacer(Modifier.height(8.dp))
                Field("Descriptif de la panne", desc, { desc = it }, singleLine = false)
            }

            Spacer(Modifier.height(8.dp))
            // ---- Actions ----
            Button(
                onClick = {
                    val data = WoData(
                        technician = technician, matricule = matricule, modele = modele, sn = sn,
                        clientName = clientName, address = address, attention = attention, phone = phone,
                        garantieLine = garantieLine,
                        warrantyStart = wStart, warrantyEnd = wEnd, vat = vat, contrat = contract,
                        callDate = callDate, callTime = callTime, down = down, desc = desc,
                    )
                    try {
                        val safe = (sn.ifBlank { clientName }).ifBlank { "WO" }.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
                        val name = "WO_${safe}_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.FRANCE).format(Date())}.docx"
                        val file = buildWoDoc(context, data, name, profile = selectedProfile)
                        WoClients.upsertOne(context, WoClient(
                            name = clientName, address = address, phone = phone, attention = attention,
                            vat = vat, siren = siren, siret = "", contract = contract,
                            modele = modele, sn = sn, wStart = wStart, wEnd = wEnd,
                        ))
                        dbCount = WoClients.count(context)
                        prefs.edit().putString("technician", technician).putString("contract", contract).apply()
                        val uri = FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "WO ${clientName.ifBlank { sn }}")
                            putExtra(Intent.EXTRA_TEXT, "Bonjour,\n\nVeuillez trouver ci-joint le WO concernant ${listOf(modele, sn).filter { it.isNotBlank() }.joinToString(" ")}.")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Partager le WO"))
                        toast = "WO généré : $name"
                    } catch (e: Exception) {
                        toast = "Erreur génération : ${e.message}"
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) { Text("Générer et partager le WO (.docx)") }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showClearDb) {
        AlertDialog(
            onDismissRequest = { showClearDb = false },
            title = { Text("Vider la base locale ?") },
            text = { Text("Les $dbCount fiches clients/machines locales seront supprimées. Le fichier source (xlsx) n'est pas affecté.") },
            confirmButton = {
                TextButton(onClick = {
                    WoClients.clear(context); dbCount = 0; showClearDb = false; toast = "Base locale effacée"
                }) { Text("Effacer") }
            },
            dismissButton = { TextButton(onClick = { showClearDb = false }) { Text("Annuler") } }
        )
    }
}

/** VIES (API publique gratuite) : vérifie un N° de TVA intracom FR à partir du SIREN (9 chiffres). */
private suspend fun viesCheck(siren9: String): Boolean? = withContext(Dispatchers.IO) {
    try {
        val key = tvaFrFromSiren(siren9) ?: return@withContext null
        val conn = (java.net.URL("https://ec.europa.eu/taxation_customs/vies/rest-api/ms/FR/vat/" + key.removePrefix("FR")).openConnection() as java.net.HttpURLConnection)
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        val body = conn.inputStream.bufferedReader().readText()
        conn.disconnect()
        val json = org.json.JSONObject(body)
        json.optBoolean("isValid", json.optBoolean("valid", false))
    } catch (e: Exception) {
        null
    }
}
