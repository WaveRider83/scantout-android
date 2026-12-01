package com.ric.scantoutv5.wo

import com.ric.scantoutv5.OcrSelectionStore
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.focus.onFocusEvent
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
    suggestions: List<String> = emptyList(),
    ocrChoices: List<String> = emptyList(),
    baseChoices: List<String> = emptyList(),
) {
    var expanded by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    val canPick = ocrChoices.isNotEmpty() || baseChoices.isNotEmpty()
    androidx.compose.foundation.layout.Box(modifier) {
        OutlinedTextField(
            value = value, onValueChange = { onChange(it); expanded = true },
            label = { Text(label) },
            placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
            singleLine = singleLine,
            modifier = Modifier.fillMaxWidth().onFocusEvent { if (!it.isFocused) expanded = false },
            trailingIcon = if (canPick) ({
                IconButton(onClick = { pickerOpen = true }) {
                        Text("▾", color = MaterialTheme.colorScheme.primary)
                }
            }) else null,
        )
        // Sélecteur de source : capture OCR puis base locale
        androidx.compose.material3.DropdownMenu(
            expanded = pickerOpen,
            onDismissRequest = { pickerOpen = false },
        ) {
            if (ocrChoices.isNotEmpty()) {
                Text("Capture OCR", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                ocrChoices.take(10).forEach { c ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(c, maxLines = 1) },
                        onClick = { onChange(c); pickerOpen = false; expanded = false },
                    )
                }
            }
            if (ocrChoices.isNotEmpty() && baseChoices.isNotEmpty()) {
                androidx.compose.material3.HorizontalDivider()
            }
            if (baseChoices.isNotEmpty()) {
                Text("Base locale", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                baseChoices.take(10).forEach { c ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(c, maxLines = 1) },
                        onClick = { onChange(c); pickerOpen = false; expanded = false },
                    )
                }
            }
        }
        androidx.compose.material3.DropdownMenu(
            expanded = expanded && !pickerOpen && suggestions.isNotEmpty(),
            onDismissRequest = { expanded = false },
        ) {
            suggestions.forEach { sug ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(sug, maxLines = 1) },
                    onClick = { onChange(sug); expanded = false },
                )
            }
        }
    }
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
private fun fieldSuggestions(
    all: List<WoClient>, field: String, query: String,
    currentSn: String, currentName: String,
): List<String> {
    val q = normLoose(query)
    if (q.length < 2) return emptyList()
    val extractor: (WoClient) -> String = { c ->
        when (field) {
            "sn" -> c.sn; "modele" -> c.modele; "matricule" -> c.sn
            "clientName" -> c.name; "address" -> c.address; "phone" -> c.phone
            "attention" -> c.attention; "contract" -> c.contract
            "siren" -> c.siren; "siret" -> c.siret; "vat" -> c.vat
            "wStart" -> c.wStart; "wEnd" -> c.wEnd
            else -> ""
        }
    }
    val nsn = normLoose(currentSn); val nname = normLoose(currentName)
    fun bias(c: WoClient): Int {
        var b = 0
        if (nsn.length >= 4 && normLoose(c.sn) == nsn) b += 100
        if (nname.length >= 2 && (normLoose(c.name).startsWith(nname))) b += 50
        else if (nname.length >= 2 && normLoose(c.name).contains(nname)) b += 20
        return b
    }
    return all.asSequence()
        .map { it to extractor(it) }
        .filter { (_, v) -> v.isNotBlank() && normLoose(v).contains(q) }
        .sortedWith(compareByDescending<Pair<WoClient, String>> { bias(it.first) }.thenBy { it.second.length })
        .map { it.second }
        .distinct()
        .take(6)
        .toList()
}

@Composable
fun WoScreen(sourcePath: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    var baseClients by remember { mutableStateOf<List<WoClient>>(emptyList()) }
    LaunchedEffect(Unit) {
        baseClients = withContext(Dispatchers.IO) { WoClients.all(context) }
    }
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
    val ocrDates = remember(ocrTokens) {
        ocrTokens.filter { it.matches(Regex("""\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}""")) }.distinct().take(8)
    }
    val ocrDateChoices = if (ocrDates.isNotEmpty()) ocrDates else ocrTokens

    var sn by remember { mutableStateOf(snCandidates.firstOrNull() ?: "") }
    var modele by remember { mutableStateOf("") }
    var matricule by remember { mutableStateOf("") }
    var clientName by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var attention by remember { mutableStateOf("") }
    var siren by remember { mutableStateOf("") }
    var siret by remember { mutableStateOf("") }
    var vat by remember { mutableStateOf("") }
    var contract by remember { mutableStateOf(prefs.getString("contract", "Full Risk") ?: "Full Risk") }
    var wStart by remember { mutableStateOf("") }
    var wEnd by remember { mutableStateOf("") }
    var garantieManual by remember { mutableStateOf<String?>(null) }
    var callDate by remember { mutableStateOf(DATE_FMT.format(Date())) }
    var callTime by remember { mutableStateOf(TIME_FMT.format(Date())) }
    var down by remember { mutableStateOf("0% down") }
    var desc by remember { mutableStateOf("") }
    var technician by remember { mutableStateOf(prefs.getString("technician", "") ?: "") }

    val garantieAuto = remember(wEnd) {
        val d = parseDateLoose(wEnd)
        when {
            wEnd.isBlank() || d == null -> ""
            !d.before(java.util.Date()) -> "Sous garantie"
            else -> "Hors garantie"
        }
    }
    val garantieLine = garantieManual ?: garantieAuto

    // Auto-remplissage depuis la base locale (recherche silencieuse dès que le SN détecté correspond)
    var dbCount by remember { mutableStateOf(WoClients.count(context)) }
    var clientExtra by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var lastAutoFill by remember { mutableStateOf<Map<String, String>?>(null) }
    fun formSnapshot() = mapOf(
        "clientName" to clientName, "address" to address, "phone" to phone,
        "attention" to attention, "vat" to vat, "siren" to siren, "siret" to siret,
        "contract" to contract, "modele" to modele, "wStart" to wStart, "wEnd" to wEnd,
    )

    fun fillFrom(c: WoClient) {
        clientExtra = c.extra
        clientName = c.name; address = c.address; phone = c.phone; attention = c.attention
        vat = c.vat; siren = c.siren; siret = c.siret; if (c.contract.isNotBlank()) contract = c.contract
        if (c.modele.isNotBlank()) modele = c.modele
        if (c.sn.isNotBlank()) sn = c.sn
        if (c.wStart.isNotBlank()) wStart = c.wStart
        if (c.wEnd.isNotBlank()) wEnd = c.wEnd
        lastAutoFill = formSnapshot()
    }

    fun sug(field: String, query: String) = fieldSuggestions(baseClients, field, query, sn, clientName)

    // Auto-remplissage : dès que le SN correspond à une fiche locale, pré-remplir les champs.
    // Si la TVA est absente de la fiche, recherche automatique via l'API publique
    // recherche-entreprises (SIREN/SIRET/TVA à partir du nom + code postal).
    LaunchedEffect(sn) {
        val q = sn.trim()
        if (q.length >= 4) {
            val match = withContext(Dispatchers.IO) { WoClients.findBySn(context, q) }
            // Ne pas écraser des corrections manuelles : n'applique que si le formulaire
            // est encore tel que le dernier auto-remplissage l'a laissé (ou jamais rempli).
            if (match != null && (lastAutoFill == null || formSnapshot() == lastAutoFill)) {
                fillFrom(match)
                if (match.vat.isBlank() && match.name.isNotBlank()) {
                    val m = withContext(Dispatchers.IO) { EntrepriseApi.search(match.name, match.address) }
                    if (m != null) {
                        if (vat.isBlank()) vat = m.tva ?: vat
                        if (siren.isBlank()) siren = m.siren
                        if (siret.isBlank()) siret = m.siret
                        lastAutoFill = formSnapshot()
                    }
                }
            }
        }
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
    var showImport by remember { mutableStateOf(false) }
    var pendingImportUris by remember { mutableStateOf<List<Uri>?>(null) }
    var showTemplates by remember { mutableStateOf(false) }
    var templateMenuOpen by remember { mutableStateOf(false) }
    var selectedTemplateId by remember { mutableStateOf<String?>(null) }
    val templates = remember { try { TemplateStore.list(context) } catch (e: Exception) { emptyList() } }
    val activeTemplate = templates.firstOrNull { it.id == selectedTemplateId }
    // Clés utilisées par le modèle actif (sources du mapping) — null = tout afficher
    val usedKeys: Set<String>? = activeTemplate?.mapping?.values?.filter { it.isNotBlank() }?.toSet()
    fun showKey(k: String): Boolean = usedKeys == null || k in usedKeys
    fun anyShow(keys: List<String>) = keys.any { showKey(it) }
    var showBase by remember { mutableStateOf(false) }
    var viesState by remember { mutableStateOf<String?>(null) } // null, "…", "OK", "Invalide", "Erreur"
    var toast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(toast) {
        if (toast != null) {
            kotlinx.coroutines.delay(4000); toast = null
        }
    }

    fun displayName(uri: Uri): String {
        val fromProvider = try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) { null }
        return (fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "").lowercase()
    }

    var assistResult by remember { mutableStateOf<DocAssistResult?>(null) }
    var assistLoading by remember { mutableStateOf(false) }

    fun applyAssist(c: DocCandidate) {
        when (c.target) {
            DocTarget.SN -> sn = c.value
            DocTarget.SIREN -> {
                val d = c.value.filter { it.isDigit() }
                siren = d.take(9)
                if (d.length == 14) siret = d
                tvaFrFromSiren(d.take(9))?.let { vat = it }
            }
            DocTarget.VAT -> vat = c.value
            DocTarget.PHONE -> phone = c.value
            DocTarget.ADDRESS -> address = c.value
            DocTarget.DATE -> callDate = c.value
            DocTarget.FREE_TEXT -> desc = c.value
            DocTarget.TECHNICIAN -> technician = c.value
            DocTarget.REF -> desc = if (desc.isBlank()) "Réf. ${c.value}" else "$desc\nRéf. ${c.value}"
        }
        toast = "Valeur appliquée"
    }

    var tableChoiceUri by remember { mutableStateOf<Uri?>(null) }

    fun launchAssist(uri: Uri) {
        assistLoading = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { DocAssist.analyze(context, uri) }
            assistResult = r
            assistLoading = false
            if (r == null) toast = "Document illisible"
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val name = displayName(uri)
            if (name.endsWith(".xlsx") || name.endsWith(".csv") || name.endsWith(".tsv")) {
                tableChoiceUri = uri
            } else {
                launchAssist(uri) // .xls/.ods/txt/docx… : l'assistant affiche un message dédié
            }
        }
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

    fun templateValues(): Map<String, String> = mapOf(
        "sn" to sn, "modele" to modele, "matricule" to matricule,
        "client_nom" to clientName, "adresse" to address, "telephone" to phone, "attention" to attention,
        "siren" to siren, "siret" to siret, "tva" to vat, "contrat" to contract,
        "wty_start" to wStart, "wty_end" to wEnd, "garantie_ligne" to garantieLine,
        "appel_date" to callDate, "appel_heure" to callTime, "down" to down, "panne" to desc, "objet" to desc,
        "technicien" to technician,
        "prof_nom" to (selectedProfile?.name ?: technician),
        "prof_role" to (selectedProfile?.role ?: ""),
        "prof_email" to (selectedProfile?.email ?: ""),
        "prof_matricule" to (selectedProfile?.matricule ?: ""),
        "date" to SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(Date()),
        "date_iso" to SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date()),
        "wo_numero" to ("WO-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.FRANCE).format(Date())),
    ) + clientExtra.mapKeys { MappingKeys.customKey(it.key) }

    fun generateFromTemplate(t: TemplateInfo) {
        val out = "${t.name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)}_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.FRANCE).format(Date())}.docx"
        val res = TemplateStore.generate(context, t.id, templateValues(), out)
        if (res == null) { toast = "Erreur de génération du modèle"; return }
        toast = if (res.missing.isNotEmpty()) "Généré — jetons non remplis : ${res.missing.joinToString(", ")}" else "Document généré : $out"
        val uri = FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", res.file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, t.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Partager ${t.name}"))
    }

    if (showImport) {
        ImportFlow(
            initialUris = pendingImportUris,
            onClose = { imported ->
                showImport = false
                pendingImportUris = null
                dbCount = WoClients.count(context)
                if (imported > 0) toast = "$imported fiche(s) importée(s) au total"
            }
        )
        return
    }

    if (showTemplates) {
        TemplatesScreen(
            onClose = { showTemplates = false },
            onGenerate = { t -> generateFromTemplate(t) },
        )
        return
    }

    if (showBase) {
        BaseScreen(
            onClose = { showBase = false; dbCount = WoClients.count(context) },
        )
        return
    }

    // ============ ÉCRAN PROFILS (technicien / ingénieur) ============
    if (showProfiles) {
        BackHandler(enabled = editingProfile != null && !drawingSignature) {
            editingProfile = null
            showProfiles = true
        }
        BackHandler(enabled = drawingSignature) { drawingSignature = false }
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
        BackHandler { showProfiles = false }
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
            TextButton(onClick = { showBase = true }) { Text("Base : $dbCount") }
            IconButton(onClick = { showTemplates = true }) { Icon(androidx.compose.material.icons.Icons.Default.Edit, contentDescription = "Modèles de documents") }
        }
        // ---- Sélecteur de modèle (adapte les champs affichés) ----
        Box {
            OutlinedButton(onClick = { templateMenuOpen = true }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                Text(activeTemplate?.let { "Modèle : ${it.name}" } ?: "Modèle : aucun (formulaire complet)", maxLines = 1)
            }
            DropdownMenu(expanded = templateMenuOpen, onDismissRequest = { templateMenuOpen = false }) {
                DropdownMenuItem(text = { Text("Aucun (formulaire complet)") }, onClick = { selectedTemplateId = null; templateMenuOpen = false })
                templates.forEach { t ->
                    DropdownMenuItem(text = { Text(t.name, maxLines = 1) }, onClick = { selectedTemplateId = t.id; templateMenuOpen = false })
                }
            }
        }
        toast?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // ---- Profil technicien / ingénieur ----
            if (anyShow(listOf("prof_nom", "prof_role", "prof_email", "prof_matricule", "technicien"))) SectionCard("Profil") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        selectedProfile?.let { p -> listOf(p.name, p.role, p.email, p.matricule.takeIf { it.isNotBlank() }?.let { m -> "Mat. $m" }).filter { !it.isNullOrBlank() }.joinToString(" · ") }
                            ?: "Aucun profil — le WO partira sans signature",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = { showProfiles = true }) { Text("Profils…") }
                }
            }

            // ---- Aperçu en direct (mis à jour à chaque frappe) ----
            SectionCard("Aperçu WO (temps réel)") {
                val preview = buildList {
                    add("N° WO" to ("WO-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.FRANCE).format(Date())))
                    if (showKey("prof_nom") || showKey("technicien")) add("Technicien" to (selectedProfile?.let { listOf(it.name, it.role).filter { s -> s.isNotBlank() }.joinToString(" · ") } ?: technician))
                    if (showKey("sn") || showKey("modele")) add("SN / Modèle" to listOf(sn, modele).filter { it.isNotBlank() }.joinToString(" · "))
                    if (showKey("client_nom")) add("Client" to clientName)
                    if (showKey("adresse")) add("Adresse" to address)
                    if (showKey("telephone")) add("Téléphone" to phone)
                    if (showKey("attention")) add("À l'attention" to attention)
                    if (showKey("siren") || showKey("siret")) add("SIREN / SIRET" to listOf(siren, siret).filter { it.isNotBlank() }.joinToString(" / "))
                    if (showKey("tva")) add("TVA" to vat)
                    if (showKey("contrat")) add("Contrat" to contract)
                    if (showKey("wty_start") || showKey("wty_end") || showKey("garantie_ligne")) add("Garantie" to garantieLine)
                    if (showKey("panne") || showKey("objet")) add("Motif" to desc.replace("\n", " ").let { if (it.length > 90) it.take(90) + "…" else it })
                }
                preview.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                        Text(k, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp).padding(top = 1.dp))
                        Text(v.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2)
                    }
                }
            }

            if (assistLoading) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Lecture du document…", style = MaterialTheme.typography.bodySmall)
                }
            }
            assistResult?.let { res ->
                SectionCard("Assistant document") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(res.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                        TextButton(onClick = { assistResult = null }) { Text("Fermer") }
                    }
                    Text(res.preview, style = MaterialTheme.typography.bodySmall, maxLines = 3, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    if (res.candidates.isEmpty()) {
                        Text("Aucune valeur détectée — saisissez les champs manuellement.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        res.candidates.forEach { c ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(c.label, modifier = Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { applyAssist(c) }) { Text("Appliquer") }
                            }
                        }
                    }
                }
            }

            // ---- Machine ----
            if (anyShow(listOf("sn", "modele", "matricule"))) SectionCard("Machine (cliché source)") {
                if (showKey("sn") && snCandidates.isNotEmpty()) {
                    Text("Jetons détectés dans le scan :", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        snCandidates.take(4).forEach { t ->
                            androidx.compose.material3.AssistChip(onClick = { sn = t }, label = { Text(t, maxLines = 1) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (showKey("sn")) Field("SN", sn, { sn = it }, placeholder = "S…", suggestions = sug("sn", sn), ocrChoices = snCandidates.ifEmpty { ocrTokens }, baseChoices = sug("sn", sn))
                Spacer(Modifier.height(8.dp))
                if (showKey("modele") && modeleCandidates.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        modeleCandidates.take(4).forEach { t ->
                            androidx.compose.material3.AssistChip(onClick = { modele = t }, label = { Text(t, maxLines = 1) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (showKey("modele") || showKey("matricule")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showKey("modele")) Field("Modèle", modele, { modele = it }, modifier = Modifier.weight(1.4f), suggestions = sug("modele", modele), ocrChoices = modeleCandidates, baseChoices = sug("modele", modele))
                    if (showKey("matricule")) Field("Matricule", matricule, { matricule = it }, modifier = Modifier.weight(1f), ocrChoices = ocrTokens, baseChoices = sug("matricule", matricule))
                }
            }

            // ---- Client ----
            if (anyShow(listOf("client_nom", "adresse", "telephone", "attention", "siren", "siret", "tva", "wty_start", "wty_end", "contrat", "garantie_ligne"))) SectionCard("Client") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Remplissage auto depuis la base via le SN (ou scan).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    IconButton(onClick = { pickFile.launch("*/*") }) {
                        Icon(androidx.compose.material.icons.Icons.Default.FileUpload, contentDescription = "Charger un fichier (tableur ou document) pour assister le remplissage")
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (showKey("client_nom")) Field("Nom du client", clientName, { clientName = it }, suggestions = sug("clientName", clientName), ocrChoices = ocrTokens, baseChoices = sug("clientName", clientName))
                if (showKey("client_nom")) Spacer(Modifier.height(8.dp))
                if (showKey("adresse")) Field("Adresse", address, { address = it }, singleLine = false, suggestions = sug("address", address), ocrChoices = ocrTokens, baseChoices = sug("address", address))
                if (showKey("adresse")) Spacer(Modifier.height(8.dp))
                if (showKey("telephone") || showKey("attention")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showKey("telephone")) Field("Téléphone", phone, { phone = it }, modifier = Modifier.weight(1f), suggestions = sug("phone", phone), ocrChoices = ocrTokens, baseChoices = sug("phone", phone))
                    if (showKey("attention")) Field("À l'attention de", attention, { attention = it }, modifier = Modifier.weight(1f), suggestions = sug("attention", attention), ocrChoices = ocrTokens, baseChoices = sug("attention", attention))
                }
                if (showKey("telephone") || showKey("attention")) Spacer(Modifier.height(8.dp))
                if (showKey("siren")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field("SIREN", siren, { siren = it.filter(Char::isDigit).take(9) }, modifier = Modifier.weight(1f), suggestions = sug("siren", siren), ocrChoices = ocrTokens.filter { t -> t.all { c -> c.isDigit() } }, baseChoices = sug("siren", siren))
                    OutlinedButton(onClick = {
                        if (siren.length == 9) {
                            val t = tvaFrFromSiren(siren)
                            if (t != null) vat = t
                        } else if (clientName.isNotBlank()) {
                            viesState = "Recherche entreprise…"
                            scope.launch {
                                val m = withContext(Dispatchers.IO) { EntrepriseApi.search(clientName, address) }
                                if (m == null) {
                                    viesState = "Entreprise introuvable (nom/adresse)"
                                } else {
                                    if (vat.isBlank()) vat = m.tva ?: vat
                                    if (siren.isBlank()) siren = m.siren
                                    if (siret.isBlank()) siret = m.siret
                                    viesState = "SIREN ${m.siren} · ${m.nom}"
                                }
                            }
                        }
                    }, enabled = siren.length == 9 || clientName.isNotBlank()) { Text("TVA auto") }
                }
                if (showKey("siren")) Spacer(Modifier.height(8.dp))
                if (showKey("siret")) Field("SIRET", siret, { siret = it.filter(Char::isDigit).take(14) }, ocrChoices = ocrTokens.filter { t -> t.all { c -> c.isDigit() } }, baseChoices = sug("siret", siret))
                if (showKey("siret")) Spacer(Modifier.height(8.dp))
                if (showKey("tva")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field("N° TVA", vat, { vat = it.uppercase() }, modifier = Modifier.weight(1f), ocrChoices = ocrTokens, baseChoices = sug("vat", vat))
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
                if (showKey("tva")) {
                    viesState?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    Spacer(Modifier.height(8.dp))
                }
                if (showKey("wty_start") || showKey("wty_end")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showKey("wty_start")) Field("Warranty start (jj/mm/aaaa)", wStart, { wStart = it }, modifier = Modifier.weight(1f), suggestions = sug("wStart", wStart), ocrChoices = ocrDateChoices, baseChoices = sug("wStart", wStart))
                    if (showKey("wty_end")) Field("Warranty End (jj/mm/aaaa)", wEnd, { wEnd = it }, modifier = Modifier.weight(1f), suggestions = sug("wEnd", wEnd), ocrChoices = ocrDateChoices, baseChoices = sug("wEnd", wEnd))
                }
                if (showKey("wty_start") || showKey("wty_end")) Spacer(Modifier.height(8.dp))
                if (showKey("contrat")) Field("Type de contrat", contract, { contract = it }, suggestions = sug("contract", contract), ocrChoices = ocrTokens, baseChoices = sug("contract", contract))
                if (showKey("contrat")) Spacer(Modifier.height(8.dp))
                if (showKey("garantie_ligne")) Field("En-tête libre (1re ligne)", garantieLine, { garantieManual = it })
            }

            // ---- Intervention ----
            if (anyShow(listOf("appel_date", "appel_heure", "down", "technicien", "panne", "objet"))) SectionCard("Intervention") {
                if (showKey("appel_date") || showKey("appel_heure")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showKey("appel_date")) Field("Date appel", callDate, { callDate = it }, modifier = Modifier.weight(1f))
                    if (showKey("appel_heure")) Field("Heure", callTime, { callTime = it }, modifier = Modifier.weight(1f))
                }
                if (showKey("appel_date") || showKey("appel_heure")) Spacer(Modifier.height(8.dp))
                if (showKey("down")) SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("0% down", "100% down").forEachIndexed { i, opt ->
                        SegmentedButton(
                            selected = down == opt,
                            onClick = { down = opt },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(opt) }
                    }
                }
                if (showKey("down")) Spacer(Modifier.height(8.dp))
                if (showKey("technicien")) Field("Technicien(s)", technician, { technician = it })
                if (showKey("technicien")) Spacer(Modifier.height(8.dp))
                if (showKey("panne") || showKey("objet")) Field("Descriptif de la panne", desc, { desc = it }, singleLine = false)
            }

            Spacer(Modifier.height(8.dp))
            // ---- Actions ----
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    try {
                        WoClients.upsertOne(context, WoClient(
                            name = clientName, address = address, phone = phone, attention = attention,
                            vat = vat, siren = siren, siret = siret, contract = contract,
                            modele = modele, sn = sn, wStart = wStart, wEnd = wEnd,
                        ))
                        dbCount = WoClients.count(context)
                        prefs.edit().putString("technician", technician).putString("contract", contract).apply()
                    } catch (e: Exception) { /* upsert non bloquant */ }
                    if (activeTemplate != null) {
                        generateFromTemplate(activeTemplate)
                    } else {
                        toast = "Aucun modèle importé — touchez l'icône crayon (Modèles) pour ajouter le vôtre"
                        showTemplates = true
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text(if (activeTemplate != null) "Générer « ${activeTemplate.name.take(24)} » (.docx)" else "Importer un modèle…") }
                OutlinedButton(
                    onClick = {
                        val t = try {
                            TemplateStore.list(context).firstOrNull { normLoose(it.name).contains("checklist") }
                        } catch (e: Exception) { null }
                        if (t == null) {
                            toast = "Aucun modèle « checklist » trouvé dans les modèles"
                        } else {
                            generateFromTemplate(t)
                        }
                    },
                    modifier = Modifier,
                ) { Text("Checklist") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (tableChoiceUri != null) {
        AlertDialog(
            onDismissRequest = { tableChoiceUri = null },
            title = { Text("Fichier tableur détecté") },
            text = { Text("« Assistant » : détecter les valeurs (SN, SIRET, TVA, téléphone…) dans ce document pour pré-remplir le WO.\n\n« Import tableau » : charger les lignes (liste clients/machines) avec mapping des colonnes mémorisé.") },
            confirmButton = {
                TextButton(onClick = {
                    val uri = tableChoiceUri
                    tableChoiceUri = null
                    if (uri != null) launchAssist(uri)
                }) { Text("Assistant") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { tableChoiceUri = null }) { Text("Annuler") }
                    TextButton(onClick = {
                        val uri = tableChoiceUri
                        tableChoiceUri = null
                        if (uri != null) { pendingImportUris = listOf(uri); showImport = true }
                    }) { Text("Import tableau") }
                }
            }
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
