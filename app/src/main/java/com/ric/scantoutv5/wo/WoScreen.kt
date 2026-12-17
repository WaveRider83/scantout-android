package com.ric.scantoutv5.wo

import com.ric.scantoutv5.BackgroundWork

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.RadioButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AssistChip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.ric.scantoutv5.CopyIconButton
import com.ric.scantoutv5.SuggestionChips
import com.ric.scantoutv5.AppToast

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

private fun pageText(context: android.content.Context, fileName: String): String =
    OcrSelectionStore.loadText(context, fileName)?.takeIf { it.isNotBlank() }
        ?: OcrSelectionStore.load(context, fileName).joinToString("\n")

/** Texte OCR combiné : une capture seule, ou l'arborescence complète d'un groupe (sous-groupes inclus). */
/** Sentinelle : portée OCR = toute l'arborescence (racine). */
private const val OCR_ROOT = "__ocr_root__"

private fun sourceOcrText(context: android.content.Context, path: String?, groupId: String?): String {
    if (groupId == OCR_ROOT) {
        val groups = com.ric.scantoutv5.GroupsStore.list(context)
        val byParent = groups.groupBy { it.parentId }
        val texts = mutableListOf<String>()
        fun walk(id: String) {
            groups.firstOrNull { it.id == id }?.let { g ->
                g.pages.forEach { p -> pageText(context, p).trim().takeIf { it.isNotBlank() }?.let { texts += it } }
            }
            byParent[id].orEmpty().forEach { walk(it.id) }
        }
        groups.filter { it.parentId == null }.forEach { walk(it.id) }
        return texts.joinToString("\n\n")
    }
    if (groupId != null) {
        val groups = com.ric.scantoutv5.GroupsStore.list(context)
        val byParent = groups.groupBy { it.parentId }
        val texts = mutableListOf<String>()
        fun walk(id: String) {
            groups.firstOrNull { it.id == id }?.let { g ->
                g.pages.forEach { p -> pageText(context, p).trim().takeIf { it.isNotBlank() }?.let { texts += it } }
            }
            byParent[id].orEmpty().forEach { walk(it.id) }
        }
        walk(groupId)
        return texts.joinToString("\n\n")
    }
    if (path == null) return ""
    return pageText(context, java.io.File(path).name)
}

private fun ocrTokensOf(context: android.content.Context, path: String?, groupId: String? = null): List<String> =
    ocrTokensOfText(sourceOcrText(context, path, groupId))

private fun ocrRawTextOf(context: android.content.Context, path: String?, groupId: String? = null): String =
    sourceOcrText(context, path, groupId)

/** Lignes « nom » plausibles (raison sociale, contact…) pour les suggestions de nom client. */
private fun nameCandidatesOf(rawText: String): List<String> =
    rawText.lines().map { it.trim() }
        .filter { l ->
            l.length in 4..48 &&
                l.count { it.isLetter() } >= 4 &&
                l.count { it.isDigit() } <= 1 &&
                l.split(Regex("\\s+")).filter { it.isNotBlank() }.size >= 2
        }
        .map { it.replace(Regex("\\s{2,}"), " ") }
        .distinct()
        .take(12)

private fun ocrTokensOfText(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val rx = Regex("[A-Za-z0-9][A-Za-z0-9/._-]{3,23}[A-Za-z0-9]")
    return rx.findAll(text).map { it.value.trim('-', '_', '.', '/') }
        .filter { it.length in 5..25 }
        .distinctBy { it.uppercase() }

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
    val menuItems = remember(ocrChoices, baseChoices, suggestions) {
        (ocrChoices + baseChoices + suggestions).filter { it.isNotBlank() }.distinct()
    }
    Column(modifier) {
        OutlinedTextField(
            value = value, onValueChange = { onChange(it) },
            label = { Text(label) },
            placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
            singleLine = singleLine,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
        SuggestionChips(menuItems, onPick = { onChange(it) }, modifier = Modifier.fillMaxWidth())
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
        .filter { (_, v) -> v.isNotBlank() && (q.length < 2 || normLoose(v).contains(q)) }
        .sortedWith(compareByDescending<Pair<WoClient, String>> { bias(it.first) }.thenBy { it.second.length })
        .map { it.second }
        .distinct()
        .take(15)

        .toList()
}

private fun baseRowCount(context: android.content.Context): Int = BaseSchema.all(context).sumOf { BaseTable.all(context, it.id).size }

/** Synchronise la ligne système « Scantout » (identité technicien) depuis un profil. */
private fun syncScantoutRow(ctx: android.content.Context, p: WoProfile) {
    runCatching {
        val rows = BaseTable.all(ctx, BaseSchema.SCINTOUT_ID).toMutableList()
        val time = System.currentTimeMillis()
        if (rows.isEmpty()) {
            rows += BaseRow(BaseRow.newId(), mapOf("technicien" to p.name, "matricule" to p.matricule, "email" to p.email), time, time)
            BaseTable.saveAll(ctx, BaseSchema.SCINTOUT_ID, rows)
            return
        }
        val cur = rows[0]
        val merged = cur.values + mapOf(
            "technicien" to p.name,
            "matricule" to p.matricule,
            "email" to p.email,
        )
        if (cur.values == merged) return
        rows[0] = cur.copy(values = merged, updatedAt = time)
        // Conserve les autres lignes (table multi-lignes) : on ne réécrit que la première.
        BaseTable.saveAll(ctx, BaseSchema.SCINTOUT_ID, rows)
    }
}

@Composable
fun WoScreen(sourcePath: String?, onBack: () -> Unit, initialTemplateId: String? = null, sourceGroupId: String? = null, initialDraftId: String? = null) {
    val context = LocalContext.current
    var baseClients by remember { mutableStateOf<List<WoClient>>(emptyList()) }
    LaunchedEffect(Unit) {
        baseClients = withContext(Dispatchers.IO) { WoClients.all(context) }
        withContext(Dispatchers.IO) {
            val pid = context.getSharedPreferences("wo_prefs", android.content.Context.MODE_PRIVATE).getString("wo_profile", null)
            WoProfiles.all(context).firstOrNull { it.id == pid }?.let { syncScantoutRow(context, it) }
        }
    }
    val prefs = remember { context.getSharedPreferences("wo_prefs", android.content.Context.MODE_PRIVATE) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // Fil d'Ariane des suggestions : racine -> groupe courant (sous-groupes exclus)
    var suggestionScopeId by remember { mutableStateOf(sourceGroupId) }
    val ocrTokens = remember(suggestionScopeId, sourcePath) { ocrTokensOf(context, sourcePath, suggestionScopeId) }
    val ocrRawText = remember(suggestionScopeId, sourcePath) { ocrRawTextOf(context, sourcePath, suggestionScopeId) }
    val scopeGroups = remember(suggestionScopeId) {
        val all = com.ric.scantoutv5.GroupsStore.list(context)
        if (suggestionScopeId == OCR_ROOT) {
            Triple(emptyList<com.ric.scantoutv5.CaptureGroup>(), all.filter { it.parentId == null }, null as String?)
        } else if (suggestionScopeId == null) null
        else {
            val byId = all.associateBy { it.id }
            val chain = mutableListOf<com.ric.scantoutv5.CaptureGroup>()
            var cur = byId[suggestionScopeId]; var guard = 0
            while (cur != null && guard++ < 100) { chain.add(0, cur); cur = cur.parentId?.let { byId[it] } }
            val children = all.filter { it.parentId == suggestionScopeId }
            val parentId = byId[suggestionScopeId]?.parentId ?: OCR_ROOT
            Triple(chain, children, parentId)
        }
    }
    var scopeMenuOpen by remember { mutableStateOf(false) }
    val scopeBar: (@Composable () -> Unit)? = scopeGroups?.let { (chain, children, parentId) ->
        {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 2.dp),
            ) {
                TextButton(
                    onClick = { suggestionScopeId = parentId },
                    enabled = parentId != null,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) {
                    Text("↑ parent", style = MaterialTheme.typography.labelSmall)
                }
                Text("OCR :", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                if (suggestionScopeId == OCR_ROOT) {
                    Text("Racine (tous les groupes)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                } else {
                    TextButton(onClick = { suggestionScopeId = OCR_ROOT }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                        Text("Racine", style = MaterialTheme.typography.labelSmall)
                    }
                    chain.forEachIndexed { i, g ->
                        Text(" › ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (g.id == suggestionScopeId) {
                            Text(g.name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.widthIn(min = 0.dp, max = 150.dp))
                        } else {
                            TextButton(onClick = { suggestionScopeId = g.id }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                                Text(g.name, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (children.isNotEmpty()) {
                    Box {
                        TextButton(onClick = { scopeMenuOpen = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text("▸ sous-groupes (${children.size})", style = MaterialTheme.typography.labelSmall)
                        }
                        androidx.compose.material3.DropdownMenu(expanded = scopeMenuOpen, onDismissRequest = { scopeMenuOpen = false }) {
                            children.forEach { c ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(c.name, maxLines = 1) },
                                    onClick = { suggestionScopeId = c.id; scopeMenuOpen = false },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    val snCandidates = remember(ocrTokens) {
        ocrTokens.filter { t -> t.any { it.isDigit() } && t.any { it.isLetter() } }
            .sortedByDescending { it.length }
    }
    val modeleCandidates = remember(ocrTokens) {
        ocrTokens.filter { it.any { c -> c.isLetter() } }
    }
    val ocrDates = remember(ocrTokens) {
        ocrTokens.filter { it.matches(Regex("""\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}""")) }.distinct()
    }
    val ocrDateChoices = if (ocrDates.isNotEmpty()) ocrDates else ocrTokens
    val nameCandidates = remember(ocrRawText) { nameCandidatesOf(ocrRawText) }

    var sn by remember { mutableStateOf(snCandidates.firstOrNull() ?: "") }
    var snTouched by remember { mutableStateOf(false) }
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
    var dbCount by remember { mutableStateOf(baseRowCount(context)) }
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
        if (vat.isBlank() && c.siren.isNotBlank()) tvaFrFromSiren(c.siren)?.let { vat = it }
        if (vat.isBlank() && siren.isNotBlank()) tvaFrFromSiren(siren)?.let { vat = it }
        lastAutoFill = formSnapshot()
    }

    fun sug(field: String, query: String) = fieldSuggestions(baseClients, field, query, sn, clientName)

    // Auto-détection du SN depuis le texte OCR brut (tolère « SN XXX », préfixes, espaces) :
    // si un SN existant en base apparaît dans la capture, on le sélectionne automatiquement.
    LaunchedEffect(baseClients, ocrRawText) {
        if (snTouched || baseClients.isEmpty() || ocrRawText.isBlank()) return@LaunchedEffect
        val det = withContext(Dispatchers.IO) { WoClients.findBySnInText(context, ocrRawText) }
        if (det != null && det.sn != sn) sn = det.sn
    }

    // Auto-remplissage : dès que le SN correspond à une fiche locale, pré-remplir les champs.
    // Si la TVA est absente de la fiche, recherche automatique via l'API publique
    // recherche-entreprises (SIREN/SIRET/TVA à partir du nom + code postal).
    LaunchedEffect(sn) {
        val q = sn.trim()
        if (q.length >= 4) {
            val match = withContext(Dispatchers.IO) { WoClients.findBySn(context, q) }
            if (match != null) {
                // Ne pas écraser des corrections manuelles : n'applique que si le formulaire
                // est encore tel que le dernier auto-remplissage l'a laissé (ou jamais rempli).
                if (lastAutoFill == null || formSnapshot() == lastAutoFill) {
                    fillFrom(match)
                } else if (vat.isBlank() && match.vat.isNotBlank()) {
                    // TVA vide alors que le SN est connu : compléter la TVA sans toucher au reste.
                    vat = match.vat
                } else if (vat.isBlank() && match.siren.length == 9) {
                    tvaFrFromSiren(match.siren)?.let { vat = it }
                }
                if (vat.isBlank() && match.vat.isBlank() && match.name.isNotBlank()) {
                    val m = withContext(Dispatchers.IO) { EntrepriseApi.search(match.name, match.address) }
                    if (m != null) {
                        if (vat.isBlank()) vat = m.tva ?: tvaFrFromSiren(m.siren) ?: vat
                        if (siren.isBlank()) siren = m.siren
                        if (siret.isBlank()) siret = m.siret
                        lastAutoFill = formSnapshot()
                    }
                }
            }
        }
        // Liaison TVA multichamps : nom + adresse, dès que la TVA est vide
        // (complète sans jamais écraser une TVA saisie à la main)
        if (vat.isBlank() && clientName.trim().length >= 3) {
            val m = withContext(Dispatchers.IO) { EntrepriseApi.search(clientName.trim(), address.trim().ifBlank { null }) }
            if (m != null) {
                if (vat.isBlank()) vat = m.tva ?: tvaFrFromSiren(m.siren) ?: vat
                if (siren.isBlank()) siren = m.siren
                if (siret.isBlank()) siret = m.siret
                lastAutoFill = formSnapshot()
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
    var showSettings by remember { mutableStateOf(false) }
    var showSchema by remember { mutableStateOf(false) }
    var editingTemplateId by remember { mutableStateOf<String?>(null) }
    var ocrSyncTick by remember { mutableStateOf(0) }
    var templateMenuOpen by remember { mutableStateOf(false) }
    var modelProfileExpanded by remember { mutableStateOf(false) }
    var selectedTemplateId by remember { mutableStateOf<String?>(initialTemplateId ?: prefs.getString("default_template_id", null)) }
    var defaultTemplateId by remember { mutableStateOf(prefs.getString("default_template_id", null)) }
    var templates by remember { mutableStateOf(try { TemplateStore.list(context) } catch (e: Exception) { emptyList() }) }
    fun refreshTemplates() {
        templates = try { TemplateStore.list(context) } catch (e: Exception) { templates }
        val cur = selectedTemplateId
        if (cur != null && templates.none { it.id == cur }) selectedTemplateId = null
    }
    var pendingDoc by remember { mutableStateOf<Pair<java.io.File, TemplateInfo>?>(null) }
    // Le choix du dossier de destination a QUITTÉ la fiche WO (carte t_58fd9e4b) : il vit dans
    // Réglages › Synchro, seule maison du picker de répertoire. Ici : un renvoi, pas un picker.
    val outDirUri = com.ric.scantoutv5.Settings.publishTargetUri(context)
    var namePattern by remember(pendingDoc) { mutableStateOf(pendingDoc?.second?.outPattern?.takeIf { it.isNotBlank() } ?: (prefs.getString("out_name_pattern", "WO-{date}-{heure}") ?: "WO-{date}-{heure}").replace("{${'$'}", "{")) }
    var keepModelPrefix by remember(pendingDoc) { mutableStateOf(prefs.getBoolean("out_keep_model_prefix", false)) }
    val activeTemplate = templates.firstOrNull { it.id == selectedTemplateId }

    var tokenOverrides by remember { mutableStateOf(mapOf<String, String>()) }

    // ---- Brouillon automatique du WO (rattaché au groupe) ----
    var vatConfirmed by remember { mutableStateOf(false) } // TVA validée explicitement ?
    var draftId by remember { mutableStateOf(initialDraftId) }
    var draftName by remember { mutableStateOf<String?>(null) }
    var draftRestored by remember { mutableStateOf(initialDraftId == null) }
    var pendingDraftIndex by remember { mutableStateOf<Int?>(null) }

    /** Choisit (ou renomme vers) l'index NN du brouillon courant (Test_Template_NN). */
    fun applyDraftIndex(i: Int) {
        pendingDraftIndex = i
        val gid = sourceGroupId ?: return
        val t = templates.firstOrNull { it.id == selectedTemplateId } ?: return
        val gName = com.ric.scantoutv5.GroupsStore.byId(context, gid)?.name ?: "groupe"
        val id = draftId
        if (id != null) {
            val d = com.ric.scantoutv5.GroupsStore.draft(context, gid, id)
            if (d != null) {
                val nd = com.ric.scantoutv5.GroupsStore.draftNameFor(gName, t.name, i)
                com.ric.scantoutv5.GroupsStore.saveDraft(context, gid, d.copy(name = nd))
                draftName = nd
            }
        }
    }

    val draftSnapshot = if (draftRestored && sourceGroupId != null && selectedTemplateId != null) {
        org.json.JSONObject().apply {
            put("sn", sn); put("matricule", matricule)
            put("clientName", clientName); put("address", address); put("phone", phone); put("attention", attention)
            put("vat", vat); put("siren", siren); put("siret", siret)
            put("contract", contract); put("modele", modele)
            put("wStart", wStart); put("wEnd", wEnd)
            put("vatConfirmed", if (vatConfirmed) "1" else "0")
            put("tokenOverrides", org.json.JSONObject(tokenOverrides).toString())
        }.toString()
    } else null

    LaunchedEffect(Unit) {
        val gid = sourceGroupId ?: return@LaunchedEffect
        val did = initialDraftId ?: return@LaunchedEffect
        val d = com.ric.scantoutv5.GroupsStore.draft(context, gid, did)
        if (d == null) { draftRestored = true; return@LaunchedEffect }
        fun f(k: String) = d.fields[k].orEmpty()
        sn = f("sn").ifBlank { sn }
        matricule = f("matricule"); clientName = f("clientName"); address = f("address")
        phone = f("phone"); attention = f("attention")
        vat = f("vat"); siren = f("siren"); siret = f("siret")
        contract = f("contract").ifBlank { contract }; modele = f("modele")
        wStart = f("wStart"); wEnd = f("wEnd")
        vatConfirmed = f("vatConfirmed") == "1"
        runCatching { org.json.JSONObject(f("tokenOverrides")) }.getOrNull()?.let { o ->
            tokenOverrides = o.keys().asSequence().associateWith { k -> o.optString(k) }
        }
        selectedTemplateId = d.templateId
        draftId = d.id
        draftName = d.name
        draftRestored = true
    }

    var pendingRequired by remember { mutableStateOf<TemplateInfo?>(null) }
    var requiredDraft by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // Clés utilisées par le modèle actif (sources du mapping) — null = tout afficher
    // Le formulaire est toujours complet : le modèle pilote uniquement les valeurs générées,
    // pas l'affichage (sinon un modèle peu mappé rend l'écran quasi vide).
    fun showKey(@Suppress("UNUSED_PARAMETER") k: String): Boolean = true
    fun anyShow(@Suppress("UNUSED_PARAMETER") keys: List<String>) = true
    var showBase by remember { mutableStateOf(false) }
    /** Statut TVA client : (kind, message) — kind 0=info, 1=ok, 2=erreur, 3=chargement. */
    var vatStatus by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    // Sélecteur interactif d'entreprise (TVA) : liste de choix + recherche manuelle
    var vatPickerOpen by remember { mutableStateOf(false) }
    var vatPickerQuery by remember { mutableStateOf("") }
    var vatPickerResults by remember { mutableStateOf<List<EntrepriseMatch>?>(null) }
    var vatBaseResults by remember { mutableStateOf<List<EntrepriseMatch>?>(null) }
    var vatPickerSearching by remember { mutableStateOf(false) }
    var vatInfoOpen by remember { mutableStateOf(false) }
    var viesInfo by remember { mutableStateOf<String?>(null) }
    /** TVA auto : dès que le nom client se stabilise (débounce), recherche en ligne.
     *  N'écrase jamais une TVA saisie à la main ; reprend si le champ est vidé. */
    var lastAutoVat by remember { mutableStateOf<String?>(null) }
    var lastAutoName by remember { mutableStateOf("") }
    // Ligne wo correspondant au SN courant (lu une fois, calculés inclus) : base de la recherche TVA
    val woRow: Map<String, String> = remember(sn) {
        runCatching {
            val t = BaseSchema.all(context).firstOrNull { it.fields.any { f -> f.key && f.id == "f_c939b745" } }
                ?: return@runCatching emptyMap()
            BaseTable.all(context, t.id).firstOrNull { it.values["f_c939b745"] == sn }
                ?.let { ComputedFields.effectiveValues(t, it.values, context).filterValues { v -> v.isNotBlank() } }
                ?: emptyMap()
        }.getOrDefault(emptyMap())
    }
    // Override (OCR/brouillon) du token du modèle mappé vers un champ donné (par suffixe d'id)
    fun templateOverrideFor(vararg suffixes: String): String? {
        val at = templates.firstOrNull { it.id == selectedTemplateId } ?: return null
        val tok = at.tokens.firstOrNull { tk -> suffixes.any { sf -> at.mapping[tk].orEmpty().endsWith(sf) } } ?: return null
        return tokenOverrides[tok]?.takeIf { it.isNotBlank() }
    }
    val effClientName = templateOverrideFor("f_63bf46dd") ?: woRow["f_63bf46dd"] ?: clientName
    val effAddress = templateOverrideFor("f_b3c15efd", "f_e3e4bbf3") ?: woRow["f_b3c15efd"] ?: woRow["f_e3e4bbf3"] ?: address
    val hospitalName: String? = templateOverrideFor("f_2e4af831") ?: woRow["f_2e4af831"]?.takeIf { it.isNotBlank() }
    LaunchedEffect(effClientName) {
        val q = effClientName.trim()
        if (q.length < 3) return@LaunchedEffect
        if (vat.isNotBlank() && vat != lastAutoVat) return@LaunchedEffect
        kotlinx.coroutines.delay(900)
        if (q != effClientName.trim()) return@LaunchedEffect
        if (vat.isNotBlank() && vat != lastAutoVat) return@LaunchedEffect
        if (q == lastAutoName && vat.isNotBlank()) return@LaunchedEffect
        vatStatus = 3 to "Recherche de « $q »…"
        var m = withContext(Dispatchers.IO) { EntrepriseApi.search(q, effAddress.ifBlank { null }) }
        if (m == null) hospitalName?.let { hn ->
            if (!hn.equals(q, ignoreCase = true)) m = withContext(Dispatchers.IO) { EntrepriseApi.search(hn, effAddress.ifBlank { null }) }
        }
        lastAutoName = q
        if (m == null) { vatStatus = 2 to "Entreprise introuvable pour « $q »"; return@LaunchedEffect }
        if (vat.isBlank() || vat == lastAutoVat) {
            m.tva?.let { vat = it; lastAutoVat = it }
            if (siren.isBlank()) siren = m.siren
            if (siret.isBlank() || siret.take(9) != m.siren) siret = m.siret.ifBlank { siret }
            vatStatus = m.tva?.let { 1 to "✔ ${m.nom} — TVA $it (auto)" } ?: (0 to "✔ ${m.nom} — TVA introuvable")
        }
    }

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

    /** Valeurs des champs du modèle de base pour la ligne correspondant au SN courant (toutes les tables). */
    fun baseFieldValues(): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val key = sn.trim()
        if (key.isEmpty()) return out
        for (t in BaseSchema.all(context)) {
            val keyField = t.fields.firstOrNull { it.key } ?: continue
            val row = BaseTable.all(context, t.id).firstOrNull { it.values[keyField.id].equals(key, ignoreCase = true) } ?: continue
            for ((fid, v) in ComputedFields.effectiveValues(t, row.values, context)) v.takeIf { it.isNotBlank() }?.let { out["base:${t.id}:${fid}"] = it }
        }
        return out
    }

    var baseBump by remember { mutableStateOf(0) }

    /**
     * « Recâble » la table système « Scantout » sur le profil technicien actif :
     * technicien / matricule / email sont synchronisés depuis le profil (la TVA intracom et le téléphone restent manuels).
     * Appelée à la sélection d'un profil, à l'enregistrement d'un profil et avant chaque génération.
     */
    fun syncScantoutFromProfile(p: WoProfile?) {
        p ?: return
        syncScantoutRow(context, p)
        baseBump++
    }

    /**
     * Recherche en ligne (annuaire des entreprises, sans clé) des champs TVA dont l'option
     * "recherche auto" est cochée : source = champ configuré de la ligne (nom ou SIREN/SIRET).
     * Écrit la TVA trouvée dans la base (mémorisée) et retourne les valeurs override.
     * À appeler HORS thread principal.
     */
    suspend fun resolveVatLookups(): Pair<Map<String, String>, List<String>> {
        val overrides = mutableMapOf<String, String>()
        val logs = mutableListOf<String>()
        val key = sn.trim()
        if (key.isEmpty()) return overrides to logs
        for (t in BaseSchema.all(context)) {
            val vatFields = t.fields.filter { it.type == FieldType.VAT && it.lookup != null }
            if (vatFields.isEmpty()) continue
            val keyField = t.fields.firstOrNull { it.key } ?: continue
            var rows = BaseTable.all(context, t.id).toMutableList()
            val idx = rows.indexOfFirst { it.values[keyField.id].equals(key, ignoreCase = true) }
            if (idx < 0) continue
            var row = rows[idx]
            var dirty = false
            for (f in vatFields) {
                if (f.lookup.isNullOrBlank()) continue
                if (row.values[f.id]?.isNotBlank() == true) continue
                val src = row.values[f.lookup]?.trim().orEmpty()
                if (src.isBlank()) continue
                val match = EntrepriseApi.searchAuto(src)
                val tva = match?.tva
                if (tva.isNullOrBlank()) {
                    logs += "TVA introuvable pour « $src » (${f.label})"
                } else {
                    row = row.copy(values = row.values + (f.id to tva), updatedAt = System.currentTimeMillis())
                    rows[idx] = row
                    dirty = true
                    overrides["base:${t.id}:${f.id}"] = tva
                    logs += "TVA $tva remplie via « $src »"
                }
            }
            if (dirty) runCatching { BaseTable.saveAll(context, t.id, rows) }
        }
        return overrides to logs
    }

    /** Valeurs OCR issues de la capture source (ou du groupe sélectionné) et de l'arborescence sous-jacente. */
    fun ocrGroupValues(): Map<String, String> {
        val path = sourcePath
        val scope = suggestionScopeId ?: sourceGroupId
        if (path == null && scope == null) return mapOf("ocr_source" to "", "ocr_group" to "", "ocr_group_path" to "", "ocr_group_count" to "0")
        if (scope == OCR_ROOT) {
            val allGroups = com.ric.scantoutv5.GroupsStore.list(context)
            val byParent = allGroups.groupBy { it.parentId }
            val texts = mutableListOf<String>()
            var pages = 0
            fun walkAll(g: com.ric.scantoutv5.CaptureGroup) {
                pages += g.pages.size
                g.pages.forEach { p -> OcrSelectionStore.textOf(context, p)?.trim()?.takeIf { it.isNotBlank() }?.let { texts += it } }
                byParent[g.id].orEmpty().forEach(::walkAll)
            }
            allGroups.filter { it.parentId == null }.forEach(::walkAll)
            return mapOf(
                "ocr_source" to "",
                "ocr_group" to texts.joinToString("\n\n"),
                "ocr_group_path" to "Racine",
                "ocr_group_count" to pages.toString(),
            )
        }
        if (scope != null) {
            val allGroups = com.ric.scantoutv5.GroupsStore.list(context)
            val byId = allGroups.associateBy { it.id }
            val chain = mutableListOf<com.ric.scantoutv5.CaptureGroup>()
            var cur = byId[scope]; var guard = 0
            while (cur != null && guard++ < 100) { chain.add(0, cur); cur = cur.parentId?.let { byId[it] } }
            val texts = mutableListOf<String>()
            var pages = 0
            val byParent = allGroups.groupBy { it.parentId }
            fun walk(g: com.ric.scantoutv5.CaptureGroup) {
                pages += g.pages.size
                g.pages.forEach { p -> OcrSelectionStore.textOf(context, p)?.trim()?.takeIf { it.isNotBlank() }?.let { texts += it } }
                byParent[g.id].orEmpty().forEach(::walk)
            }
            chain.lastOrNull()?.let { walk(it) }
            return mapOf(
                "ocr_source" to "",
                "ocr_group" to texts.joinToString("\n\n"),
                "ocr_group_path" to chain.joinToString(" / ") { it.name },
                "ocr_group_count" to pages.toString(),
            )
        }
        val fileName = java.io.File(path!!).name
        val srcText = OcrSelectionStore.textOf(context, fileName)?.trim().orEmpty()
        val groups = com.ric.scantoutv5.GroupsStore.list(context)
        val byParent = groups.groupBy { it.parentId }
        var ownerChain: List<com.ric.scantoutv5.CaptureGroup>? = null
        fun find(g: com.ric.scantoutv5.CaptureGroup, chain: List<com.ric.scantoutv5.CaptureGroup>): Boolean {
            val c = chain + g
            if (fileName in g.pages) { ownerChain = c; return true }
            for (child in byParent[g.id].orEmpty()) if (find(child, c)) return true
            return false
        }
        groups.filter { it.parentId == null }.forEach { find(it, emptyList()) }
        val owner = ownerChain?.lastOrNull()
        val texts = mutableListOf<String>()
        var pages = 0
        if (owner != null) {
            fun walk(g: com.ric.scantoutv5.CaptureGroup) {
                pages += g.pages.size
                g.pages.forEach { p ->
                    OcrSelectionStore.textOf(context, p)?.trim()?.takeIf { it.isNotBlank() }?.let { texts += it }
                }
                byParent[g.id].orEmpty().forEach(::walk)
            }
            walk(owner)
        }
        return mapOf(
            "ocr_source" to srcText,
            "ocr_group" to texts.joinToString("\n\n"),
            "ocr_group_path" to (ownerChain?.joinToString(" / ") { it.name } ?: ""),
            "ocr_group_count" to pages.toString(),
        )
    }

    /** Mémos : évite de relire la base/OCR depuis le disque à chaque recomposition. */
    val baseValsMemo = remember(sn, baseBump) { baseFieldValues() }
    val ocrValsMemo = remember(sourcePath, suggestionScopeId) { ocrGroupValues() }

    fun templateValues(baseOverride: Map<String, String> = emptyMap()): Map<String, String> = mapOf(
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
        "prof_signature" to (selectedProfile?.name ?: technician),
        "date" to SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(Date()),
        "date_iso" to SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date()),
        "wo_numero" to ("WO-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.FRANCE).format(Date())),
    ) + clientExtra.mapKeys { MappingKeys.customKey(it.key) } + (baseValsMemo + baseOverride) + ocrValsMemo

    /** Recherche en ligne de la TVA du CLIENT. nameOnly = uniquement par nom (bouton ligne TVA) ; sinon SIREN d'abord si dispo. */
    /** Recherche en ligne de la TVA du CLIENT. nameOnly = uniquement par nom (bouton ligne TVA) ; sinon SIREN d'abord si dispo. */
    /** Contrôle du format + clé de la TVA FR : retourne (formatValide, cléValide, message). */
    fun vatCheck(v: String): Triple<Boolean, Boolean, String> {
        val clean = v.uppercase().filter { it.isLetterOrDigit() }
        if (!clean.startsWith("FR")) return Triple(false, false, "Doit commencer par FR")
        val rest = clean.removePrefix("FR")
        if (rest.length != 11) return Triple(false, false, "Format : FR + 2 caractères + SIREN (9 chiffres)")
        val key = rest.take(2); val sire = rest.drop(2)
        if (sire.any { !it.isDigit() }) return Triple(false, false, "SIREN invalide (9 chiffres)")
        val n = sire.toLong()
        if (key.all { it.isDigit() }) {
            val expect = (12 + 3 * (n % 97)) % 97
            val ok = expect == key.toLong()
            return Triple(true, ok, if (ok) "Clé valide (SIREN $sire)" else "Clé invalide — attendue FR${expect.toString().padStart(2, '0')}$sire")
        }
        // Clé alphanumérique : contrôle alphabet TVA FR (A=1..I=9, J=1..R=9, S=2..Z=9)
        fun letterVal(c: Char) = when {
            c in 'A'..'I' -> c - 'A' + 1; c in 'J'..'R' -> c - 'J' + 1; c in 'S'..'Z' -> c - 'S' + 2
            else -> -1
        }
        val kv = key.map { if (it.isDigit()) it - '0' else letterVal(it) }
        if (kv.any { it < 0 }) return Triple(false, false, "Clé alphanumérique invalide")
        val numStr = kv.joinToString("") + sire
        val ok = numStr.toLongOrNull()?.let { it % 97 == 0L } ?: false
        return Triple(true, ok, if (ok) "Clé valide (SIREN $sire)" else "Clé invalide")
    }

    fun runVatSearch(qRaw: String) {
        val q = qRaw.trim()
        if (q.isBlank()) { vatPickerResults = emptyList(); vatPickerSearching = false; return }
        vatPickerSearching = true
        scope.launch {
            vatBaseResults = withContext(Dispatchers.IO) {
                runCatching {
                    val t = BaseSchema.all(context).firstOrNull { tb -> tb.fields.any { it.key && it.id == "f_c939b745" } }
                        ?: return@runCatching emptyList()
                    val norm = q.lowercase()
                    val toks = norm.split(Regex("[^A-Za-z0-9]+")).filter { it.length >= 3 }
                    val digits = norm.filter { it.isDigit() }
                    BaseTable.all(context, t.id).mapNotNull { row ->
                        val v: Map<String, String> = row.values
                        val name = listOfNotNull(v["f_2e4af831"], v["f_63bf46dd"]).firstOrNull { it.isNotBlank() }?.trim() ?: return@mapNotNull null
                        val addr = v["f_b3c15efd"].orEmpty()
                        val tva = v["f_875f52c8"].orEmpty().trim()
                        if (tva.isBlank()) return@mapNotNull null // pas de ligne TVA vide suggérée depuis la base
                        val siren = v["f_siren"].orEmpty()
                        val siret = v["f_siret"].orEmpty()
                        var score = 0
                        if (digits.isNotBlank() && (siren.contains(digits) || siret.contains(digits) || tva.filter { ch -> ch.isDigit() }.contains(digits))) score += 10
                        val hay = (name + " " + addr).lowercase()
                        val addrLow = addr.lowercase()
                        for (k in toks) { if (hay.contains(k)) score += if (addrLow.contains(k)) 4 else 3 }
                        if (score <= 0) null
                        else EntrepriseMatch(name, siren, siret, tva.takeIf { it.isNotBlank() }, addr) to score
                    }.sortedByDescending { pair -> pair.second }
                     .distinctBy { (m, _) -> m.siret.ifBlank { m.siren }.ifBlank { m.nom.lowercase() } }
                     .take(5).map { pair -> pair.first }
                }.getOrDefault(emptyList())
            }
            var r = withContext(Dispatchers.IO) { EntrepriseApi.searchAll(q, effAddress.ifBlank { null }) }
            if (r.isEmpty() && hospitalName != null && !q.equals(hospitalName, ignoreCase = true)) {
                r = withContext(Dispatchers.IO) { EntrepriseApi.searchAll(hospitalName, effAddress.ifBlank { null }) }
            }
            vatPickerResults = r.distinctBy { it.siret.ifBlank { it.siren }.ifBlank { it.nom.lowercase() } }
            vatPickerSearching = false
        }
    }

    fun fillBaseField(fieldId: String, value: String) {
        if (sn.isBlank()) { toast = "SN absent — base non mise à jour"; return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val t = BaseSchema.all(context).firstOrNull { tb -> tb.fields.any { it.key && it.id == "f_c939b745" } }
                        ?: return@withContext false
                    BaseTable.upsertByKey(context, t, listOf(mapOf("f_c939b745" to sn, fieldId to value)))
                    true
                }.getOrDefault(false)
            }
            if (ok) baseBump++ else toast = "Base non mise à jour"
        }
    }

    fun openVatPicker() {
        vatPickerQuery = effClientName.ifBlank { effAddress.substringBefore(',') }.trim()
        vatPickerOpen = true
        vatPickerResults = null
        vatBaseResults = null
        runVatSearch(vatPickerQuery)
    }

    fun applyVatChoice(m: EntrepriseMatch, fromBase: Boolean = false) {
        val tva = m.tva ?: tvaFrFromSiren(m.siren)
        if (tva != null) { vat = tva; lastAutoVat = tva; lastAutoName = m.nom }
        siren = m.siren
        if (m.siret.isNotBlank()) siret = m.siret
        clientName = m.nom
        // Overrides modèle (token TVA / SIREN / SIRET / nom client)
        templates.firstOrNull { it.id == selectedTemplateId }?.let { at ->
            tokenOverrides = tokenOverrides.toMutableMap().apply {
                at.tokens.forEach { t2 ->
                    val src = at.mapping[t2].orEmpty()
                    if (src == "vat" || src.endsWith("f_875f52c8")) tva?.let { put(t2, it) }
                    else if (src == "siret" || src.endsWith("f_siret")) put(t2, m.siret)
                    else if (src == "siren" || src.endsWith("f_siren")) put(t2, m.siren)
                    else if (src == "clientName" || src.endsWith("f_63bf46dd")) put(t2, m.nom)
                }
            }
        }
        // Écriture dans la base (ligne wo du SN courant) : Customer / SIREN / SIRET / TVA
        val key = sn.trim()
        if (fromBase) {
            toast = "Valeurs appliquées depuis la base"
        } else if (key.isBlank()) {
            toast = "SN absent — base non mise à jour (TVA appliquée au document)"
        } else {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val t = BaseSchema.all(context).firstOrNull { tb -> tb.fields.any { it.key && it.id == "f_c939b745" } }
                            ?: return@withContext false
                        BaseTable.upsertByKey(context, t, listOf(mapOf(
                            "f_c939b745" to key,
                            "f_63bf46dd" to m.nom,
                            "f_siren" to m.siren,
                            "f_siret" to m.siret,
                            "f_875f52c8" to (tva ?: ""),
                        )))
                        true
                    }.getOrDefault(false)
                }
                if (ok) { baseBump++; toast = "Fiche wo mise à jour (nom, SIREN, SIRET, TVA)" } else toast = "Base non mise à jour (table wo introuvable)"
            }
        }
        vatStatus = 1 to "✔ ${m.nom} — TVA ${tva ?: "?"}"
        vatPickerOpen = false
    }

    fun lookupVatOnline(nameOnly: Boolean = false) {
        val effName = effClientName.trim()
        if (!nameOnly && siren.length != 9 && effName.isBlank()) {
            vatStatus = 2 to "Renseignez le nom du client ou son SIREN"
            return
        }
        if (nameOnly && effName.isBlank()) {
            vatStatus = 2 to "Renseignez d'abord le nom du client"
            return
        }
        vatStatus = 3 to if (nameOnly) "Recherche de « $effName »…" else "Vérification en ligne…"
        scope.launch {
            if (!nameOnly && siren.length == 9) {
                val t = tvaFrFromSiren(siren)
                if (t != null) vat = t
                val ok = t?.let { withContext(Dispatchers.IO) { viesCheck(siren) } }
                vatStatus = when {
                    t == null -> 2 to "SIREN invalide — TVA indéterminée"
                    ok == true -> 1 to "TVA $t — validée VIES ✓"
                    ok == false -> 2 to "TVA $t — absente de VIES"
                    else -> 0 to "TVA $t (VIES injoignable, non vérifiée)"
                }
            } else {
                var m = withContext(Dispatchers.IO) { EntrepriseApi.search(effName, if (nameOnly) null else effAddress.ifBlank { null }) }
                if (m == null && hospitalName != null && !hospitalName.equals(effName, true)) {
                    m = withContext(Dispatchers.IO) { EntrepriseApi.search(hospitalName, effAddress.ifBlank { null }) }
                }
                if (m == null) {
                    vatStatus = 2 to "Entreprise introuvable pour « $effName »"
                } else {
                    if (siren.isBlank()) siren = m.siren
                    if (siret.isBlank() || siret.take(9) != m.siren) siret = m.siret.ifBlank { siret }
                    val t = m.tva ?: tvaFrFromSiren(m.siren)
                    if (t != null) vat = t
                    val ok = t?.let { withContext(Dispatchers.IO) { viesCheck(it.filter { c -> c.isDigit() }.takeLast(9)) } }
                    vatStatus = when {
                        t == null -> 0 to "✔ ${m.nom} — SIRET ${m.siret} (TVA introuvable)"
                        ok == true -> 1 to "✔ ${m.nom} — TVA $t (VIES ✓)"
                        ok == false -> 2 to "✔ ${m.nom} — TVA $t (absente de VIES)"
                        else -> 0 to "✔ ${m.nom} — TVA $t"
                    }
                }
            }
        }
    }

    // --- Formulaire piloté par les jetons du modèle ---
    fun baseFieldLabelOf(src: String): String {
        val p = src.removePrefix("base:").split(":")
        if (!src.startsWith("base:") || p.size != 2) return ""
        val t = BaseSchema.table(context, p[0]) ?: return ""
        return (t.fields.find { it.id == p[1] }?.label ?: "").lowercase()
    }
    /** Source = champ TVA (direct "vat" ou champ base dont l'etiquette contient tva/vat, ex. « tvaauto »). */
    fun isVatLikeSrc(src: String): Boolean {
        if (src == "vat") return true
        val bf = baseFieldLabelOf(src)
        return bf.contains("tva") || bf.contains("vat")
    }
    fun tokenSrc(t: TemplateInfo, token: String) = t.mapping[token].orEmpty()
    fun tokenAutoValue(t: TemplateInfo, token: String): String {
        val src = tokenSrc(t, token)
        val v = if (src.isNotEmpty()) templateValues()[src] ?: "" else templateValues()[token] ?: ""
        // TVA : repli sur la TVA classique (resolue via client) si le champ mappe est vide (ex. machines.tvaauto jamais rempli)
        if (v.isBlank() && isVatLikeSrc(src) && vat.isNotBlank()) return vat
        return v
    }
    fun effectiveValues(t: TemplateInfo, baseOverride: Map<String, String> = emptyMap()): Map<String, String> {
        val out = templateValues(baseOverride).toMutableMap()
        for ((tok, v) in tokenOverrides) {
            val src = t.mapping[tok].orEmpty()
            out[if (src.isNotEmpty()) src else tok] = v
        }
        // TVA : si le champ mappe est vide mais la TVA client est connue, l'utiliser (evite une TVA vide dans le document)
        for (tok in t.tokens) {
            val src = t.mapping[tok].orEmpty()
            val key = src.ifEmpty { tok }
            if (isVatLikeSrc(src) && out[key].isNullOrBlank() && vat.isNotBlank()) out[key] = vat
        }
        return out
    }
    /** Valeur de la clé d'index du brouillon (draftKey du modèle, sinon SN). */
    fun draftGateValue(): String {
        val t = templates.firstOrNull { it.id == selectedTemplateId } ?: return sn
        val key = t.draftKey ?: return sn
        return tokenOverrides[key]?.takeIf { it.isNotBlank() } ?: tokenAutoValue(t, key)
    }

    fun saveDraftSnapshot(snap: String, updateState: Boolean = true) {
        // Brouillon uniquement si la clé configurée du modèle est renseignée (défaut : SN)
        val gateValue = draftGateValue()
        if (gateValue.isBlank()) return
        val gid = sourceGroupId ?: return
        val t = templates.firstOrNull { it.id == selectedTemplateId } ?: return
        val obj = org.json.JSONObject(snap)
        val fields = obj.keys().asSequence().associateWith { k -> obj.optString(k) }
        if (draftId == null) {
            val meaningful = fields.any { (k, v) -> if (k == "tokenOverrides") v.length > 2 else v.isNotBlank() }
            if (!meaningful) return // rien de saisi → pas de brouillon créé
        }
        val existing = draftId?.let { com.ric.scantoutv5.GroupsStore.draft(context, gid, it) }
        val gName = com.ric.scantoutv5.GroupsStore.byId(context, gid)?.name ?: "groupe"
        val name = existing?.name
            ?: pendingDraftIndex?.let { com.ric.scantoutv5.GroupsStore.draftNameFor(gName, t.name, it) }
            ?: com.ric.scantoutv5.GroupsStore.nextDraftName(context, gid, gName, t.id, t.name)
        val id = existing?.id ?: java.util.UUID.randomUUID().toString()
        val ok = com.ric.scantoutv5.GroupsStore.saveDraft(context, gid,
            com.ric.scantoutv5.DocDraft(
                id = id, name = name, templateId = t.id, templateName = t.name,
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                fields = fields,
                vatReview = !vatConfirmed,
            ))
        if (ok && updateState) { draftId = id; draftName = name }
    }

    val latestSnap = rememberUpdatedState(draftSnapshot)
    LaunchedEffect(draftSnapshot) {
        val snap = draftSnapshot ?: return@LaunchedEffect
        delay(700)
        saveDraftSnapshot(snap)
    }
    // Fermer l'écran sauvegarde immédiatement le brouillon (même si le debounce n'a pas encore tiré)
    DisposableEffect(Unit) {
        onDispose { latestSnap.value?.let { saveDraftSnapshot(it, updateState = false) } }
    }

    fun isBaseKeyField(src: String): Boolean {
        val p = src.removePrefix("base:").split(":")
        if (!src.startsWith("base:") || p.size != 2) return false
        return BaseSchema.table(context, p[0])?.fields?.find { it.id == p[1] }?.key == true
    }
    fun tokenHasAuto(t: TemplateInfo, token: String) = tokenAutoValue(t, token).isNotBlank()

    fun isLongTypeLabel(labelLower: String): Boolean =
        listOf("adresse", "desc", "note", "objet", "activit", "remarque", "comment").any { labelLower.contains(it) }

    fun completions(src: String, query: String): List<String> {
        val q = query.trim()
        val canonical: String? = when (src) {
            "sn", "modele", "matricule", "clientName", "address", "phone", "attention",
            "siren", "siret", "vat", "wStart", "wEnd", "contract" -> src
            else -> null
        }
        val out = mutableListOf<String>()
        if (canonical != null) out += sug(canonical, q)
        val fromBase: List<String> = if (src.startsWith("base:")) {
            val p = src.removePrefix("base:").split(":")
            val t = p.getOrNull(0)?.let { BaseSchema.table(context, it) }
            val fid = p.getOrNull(1)
            if (t != null && fid != null) BaseTable.all(context, t.id).mapNotNull { it.values[fid]?.trim() }.filter { it.isNotBlank() }.distinct() else emptyList()
        } else emptyList()
        if (fromBase.isNotEmpty()) {
            out += fromBase.filter { q.length < 2 || it.contains(q, ignoreCase = true) }.sorted()
        }
        if (isBaseKeyField(src) || src == "sn") out += snCandidates + sug("sn", q)
        if (src == "clientName") out += nameCandidates
        if (src.startsWith("ocr_")) {
            if (q.isBlank()) out += ocrTokens else out += ocrTokens.filter { it.contains(q, ignoreCase = true) }
        }
        return out.distinct().take(12)
    }

    fun signaturePngBytes(): ByteArray? =
        selectedProfile?.let { p ->
            if (p.signatureFile.isBlank()) null
            else File(context.filesDir, "signatures/${p.signatureFile}").takeIf { it.exists() }?.readBytes()
        }

    fun generateFromTemplateInner(t: TemplateInfo) {
        // Recherche en ligne (TVA auto) hors thread UI, puis génération
        scope.launch {
            val needsLookup = withContext(Dispatchers.IO) {
                BaseSchema.all(context).any { t2 -> t2.fields.any { it.type == FieldType.VAT && it.lookup != null } }
            }
            if (needsLookup) toast = "Recherche TVA en ligne…"
            withContext(Dispatchers.IO) { syncScantoutFromProfile(selectedProfile) }
            val (overrides, logs) = withContext(Dispatchers.IO) { resolveVatLookups() }
            if (overrides.isNotEmpty()) baseBump++
            val out = "${t.name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)}_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.FRANCE).format(Date())}.docx"
            val res = withContext(Dispatchers.IO) { TemplateStore.generate(context, t.id, effectiveValues(t, overrides), out, signaturePngBytes()) }
            if (res == null) { toast = "Erreur de génération du modèle"; return@launch }
            val vatNote = logs.filter { it.startsWith("TVA ") }.takeIf { it.isNotEmpty() }?.joinToString(" ; ")
            pendingDoc = res.file to t
            if (draftId != null && sourceGroupId != null) {
                com.ric.scantoutv5.GroupsStore.deleteDraft(context, sourceGroupId, draftId!!)
                draftId = null
                draftName = null
            }
            toast = listOfNotNull(
                vatNote,
                if (res.missing.isNotEmpty()) "Jetons non remplis : ${res.missing.joinToString(", ")}" else null,
            ).joinToString(" — ").ifBlank { "Document généré : $out" }
        }
    }

    fun generateFromTemplate(t: TemplateInfo) {
        if (t.required.isNotEmpty()) {
            requiredDraft = t.required.associateWith { tok -> tokenOverrides[tok] ?: tokenAutoValue(t, tok) }
            pendingRequired = t
            return
        }
        generateFromTemplateInner(t)
    }

    fun sanitizeName(raw: String): String =
        raw.trim().replace(Regex("[\\/:*?\"<>|]"), "_").trim().ifBlank { "document" }

    fun saveDocToDefault(file: java.io.File, displayName: String): Boolean = runCatching {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Scantout")
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val uri = context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
            context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
        } else {
            @Suppress("DEPRECATION")
            val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Scantout").apply { mkdirs() }
            file.copyTo(java.io.File(dir, displayName), overwrite = true); true
        }
    }.getOrDefault(false)

    fun saveDocToFolder(treeUri: String, file: java.io.File, displayName: String): Boolean = runCatching {
        val tree = android.net.Uri.parse(treeUri)
        val docId = android.provider.DocumentsContract.getTreeDocumentId(tree)
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        val target = android.provider.DocumentsContract.createDocument(
            context.contentResolver, parent,
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", displayName) ?: return@runCatching false
        context.contentResolver.openOutputStream(target)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
    }.getOrDefault(false)

    fun resolveNamePattern(pattern: String, t: TemplateInfo): String {
        val now = Date()
        val vars = mapOf(
            "client" to clientName, "adresse" to address, "sn" to sn, "modele" to modele,
            "matricule" to matricule, "technicien" to technician,
            "contrat" to contract, "siren" to siren, "siret" to siret, "tva" to vat,
            "date" to SimpleDateFormat("yyyyMMdd", Locale.FRANCE).format(now),
            "heure" to SimpleDateFormat("HHmm", Locale.FRANCE).format(now),
            "wo" to ("WO-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.FRANCE).format(now)),
        )
        var out = pattern
        for ((k, v) in vars) out = out.replace("{" + k + "}", v)
        if (keepModelPrefix) out = sanitizeName(t.name) + "-" + out
        return sanitizeName(out)
    }

    fun openInWord(file: java.io.File): Boolean {
        val uri = FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching { context.startActivity(intent); true }.getOrElse {
            toast = "Aucune appli de traitement de texte installée (Word, OnlyOffice, Docs…)"
            false
        }
    }

    fun sendDocToOneDrive(file: java.io.File): Boolean {
        if (context.packageManager.getLaunchIntentForPackage("com.microsoft.skydrive") == null) return false
        val uri = FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setPackage("com.microsoft.skydrive")
        }
        context.startActivity(intent)
        return true
    }

    fun shareDoc(file: java.io.File, title: String) {
        val uri = FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Partager $title"))
    }

    pendingRequired?.let { t ->
        AlertDialog(
            onDismissRequest = { pendingRequired = null },
            title = { Text("Champs obligatoires — ${t.name}") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text("Ces jetons doivent être complétés avant génération (* = obligatoire).",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                    t.required.forEach { tok ->
                        val src = t.mapping[tok].orEmpty()
                        val srcLabel = if (src.isBlank()) "non lié" else TemplateSources.label(context, src)
                        OutlinedTextField(
                            value = requiredDraft[tok].orEmpty(),
                            onValueChange = { v -> requiredDraft = requiredDraft + (tok to v) },
                            label = { Text("* {{$tok}} — $srcLabel", maxLines = 1) },
                            minLines = 1,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        tokenOverrides = tokenOverrides + requiredDraft
                        pendingRequired = null
                        generateFromTemplateInner(t)
                    },
                    enabled = requiredDraft.values.all { it.isNotBlank() },
                ) { Text("Générer") }
            },
            dismissButton = { TextButton(onClick = { pendingRequired = null }) { Text("Annuler") } }
        )
    }

    if (showImport) {
        ImportFlow(
            initialUris = pendingImportUris,
            onClose = { imported ->
                showImport = false
                pendingImportUris = null
                dbCount = baseRowCount(context)
                if (imported > 0) toast = "$imported fiche(s) importée(s) au total"
            }
        )
        return
    }

    if (showSchema) {
        BaseSchemaScreen(onClose = { showSchema = false })
        return
    }

    editingTemplateId?.let { tid ->
        TokenEditorScreen(
            templateId = tid,
            templateName = templates.firstOrNull { it.id == tid }?.name ?: "",
            onClose = { editingTemplateId = null; refreshTemplates() },
        )
        return
    }

    if (showSettings) {
        val baseTables = BaseSchema.all(context)
        val ocrRows = remember(ocrSyncTick) {
            baseTables.firstOrNull { it.auto }?.let { BaseTable.all(context, it.id).size } ?: 0
        }
        val importTarget = remember(ocrSyncTick) { prefs.getString("import_default_table_id", null) }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(modifier = Modifier.size(48.dp), onClick = { showSettings = false }) { Icon(androidx.compose.material.icons.Icons.Default.ArrowBack, contentDescription = "Retour") }
                Text("Réglages", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text("Base", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                SectionCard("Base de données ($dbCount lignes)") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Consulter et modifier les fiches, importer un fichier.", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { showSettings = false; showBase = true }) { Text("Ouvrir") }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Modèle de données (tables et champs)", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { showSettings = false; showSchema = true }) { Text("Gérer") }
                    }
                }
                Text("Modèle", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                SectionCard("Modèle par défaut") {
                    Text(templates.firstOrNull { it.id == defaultTemplateId }?.name ?: "Aucun (choisir via ⚙ dans la liste des modèles)",
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showSettings = false; showTemplates = true }, modifier = Modifier.fillMaxWidth()) { Text("Gérer / Nouveau modèle…", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        templates.firstOrNull { it.id == selectedTemplateId }?.let { t ->
                            OutlinedButton(onClick = { showSettings = false; editingTemplateId = t.id }, modifier = Modifier.fillMaxWidth()) { Text("Éditer « ${t.name.take(28)} »", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
                Text("OCR", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                SectionCard("Captures OCR") {
                    Text("$ocrRows capture(s) synchronisée(s) dans la base.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = {
                        BackgroundWork.submit("ocr-sync") {
                            val n = OcrCapturesSync.sync(context)
                            Handler(Looper.getMainLooper()).post {
                                AppToast.post("$n capture(s) synchronisée(s)")
                                ocrSyncTick++
                            }
                        }
                    }) { Text("Synchroniser maintenant") }
                }
                Text("Import", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                SectionCard("Table cible par défaut") {
                    Text("Table présélectionnée à l'ouverture de l'import. Les tables système et automatiques n'en sont jamais.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    // Même règle qu'à l'import : une table système/automatique n'est jamais une cible.
                    val importTargets = ImportTargets.of(baseTables)
                    if (importTargets.isEmpty()) {
                        Text("Aucune table libre : crée une table dans « Modèle de données » pour pouvoir importer.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    importTargets.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            RadioButton(selected = importTarget == t.id,
                                onClick = { prefs.edit().putString("import_default_table_id", t.id).apply(); ocrSyncTick++ })
                            Text(t.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        return
    }

    if (showTemplates) {
        TemplatesScreen(
            onClose = { showTemplates = false; refreshTemplates() },
            onGenerate = { t -> generateFromTemplate(t) },
        )
        return
    }

    if (showBase) {
        BaseScreen(
            onClose = { showBase = false; dbCount = baseRowCount(context) },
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
            if (selectedProfileId == saved.id) syncScantoutFromProfile(saved)
        }

        // ---- Éditeur de profil ----
        val ep = editingProfile
        if (ep != null) {
            val sigPath = if (ep.signatureFile.isNotBlank()) File(WoProfiles.sigDir(context), ep.signatureFile).takeIf { it.exists() } else null
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(modifier = Modifier.size(48.dp), onClick = { editingProfile = null; showProfiles = profiles.isEmpty().let { true } }) {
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
                IconButton(modifier = Modifier.size(48.dp), onClick = { showProfiles = false }) {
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
                                syncScantoutFromProfile(p)
                            }) { Text("Utiliser") }
                        }
                        IconButton(modifier = Modifier.size(48.dp), onClick = { editingProfile = p }) { Icon(androidx.compose.material.icons.Icons.Default.Edit, contentDescription = "Modifier") }
                        IconButton(modifier = Modifier.size(48.dp), onClick = { confirmDeleteProfile = p }) { Icon(androidx.compose.material.icons.Icons.Default.Delete, contentDescription = "Supprimer") }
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
            IconButton(modifier = Modifier.size(48.dp), onClick = onBack) {
                Icon(androidx.compose.material.icons.Icons.Default.ArrowBack, contentDescription = "Retour")
            }
            Text("Nouveau WO", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(modifier = Modifier.size(48.dp), onClick = { showSettings = true }) { Icon(Icons.Default.Settings, contentDescription = "Réglages") }
        }
        // ---- Modèle & Profil : compact, repliable ----
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(activeTemplate?.let { "Modèle : ${it.name}" } ?: "Modèle : aucun",
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(selectedProfile?.let { p -> listOf(p.name, p.role).filter { it.isNotBlank() }.joinToString(" · ") } ?: "Aucun profil",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(modifier = Modifier.size(48.dp), onClick = { modelProfileExpanded = !modelProfileExpanded }) {
                        Icon(
                            if (modelProfileExpanded) androidx.compose.material.icons.Icons.Default.KeyboardArrowUp else androidx.compose.material.icons.Icons.Default.KeyboardArrowDown,
                            contentDescription = if (modelProfileExpanded) "Réduire" else "Déployer",
                        )
                    }
                }
                if (modelProfileExpanded) {
                    Spacer(Modifier.height(6.dp))
                    Box {
                        OutlinedButton(onClick = { refreshTemplates(); templateMenuOpen = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(activeTemplate?.let { "Modèle : ${it.name}" } ?: "Modèle : aucun (formulaire complet)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
            DropdownMenu(expanded = templateMenuOpen, onDismissRequest = { templateMenuOpen = false }) {
                DropdownMenuItem(text = { Text("Aucun (formulaire complet)") }, onClick = { selectedTemplateId = null; templateMenuOpen = false })
                templates.forEach { t ->
                    val isDefault = t.id == defaultTemplateId
                    DropdownMenuItem(
                        text = { Text((if (isDefault) "★ " else "") + t.name, maxLines = 1) },
                        onClick = { selectedTemplateId = t.id; templateMenuOpen = false },
                        trailingIcon = {
                            IconButton(modifier = Modifier.size(48.dp), onClick = {
                                defaultTemplateId = if (isDefault) null else t.id
                                if (defaultTemplateId == null) prefs.edit().remove("default_template_id").apply()
                                else prefs.edit().putString("default_template_id", t.id).apply()
                            }) {
                                Icon(if (isDefault) androidx.compose.material.icons.Icons.Filled.Star else androidx.compose.material.icons.Icons.Default.StarBorder, contentDescription = "Modèle par défaut", tint = if (isDefault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    )
                }
                    }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            selectedProfile?.let { p -> listOf(p.name, p.role, p.email, p.matricule.takeIf { it.isNotBlank() }?.let { m -> "Mat. $m" }).filter { !it.isNullOrBlank() }.joinToString(" · ") }
                                ?: "Aucun profil — le WO partira sans signature",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(onClick = { showProfiles = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Profils…") }
                    }
                }
            }
        }
        if (vatInfoOpen) {
            val cur = vat.trim()
            val chk = vatCheck(cur)
            val baseInfo = remember(vatInfoOpen, baseBump, sn) {
                runCatching {
                    val t = BaseSchema.all(context).firstOrNull { tb -> tb.fields.any { it.key && it.id == "f_c939b745" } } ?: return@runCatching null
                    val rows = BaseTable.all(context, t.id)
                    val curRow = rows.firstOrNull { it.values["f_c939b745"] == sn }
                    val curVals = curRow?.let { ComputedFields.effectiveValues(t, it.values, context) } ?: emptyMap()
                    val norm = { str: String -> str.lowercase().filter { c -> c.isLetterOrDigit() } }
                    val mySiren = curVals["f_siren"].orEmpty().filter { it.isDigit() }
                    val mySiret = curVals["f_siret"].orEmpty().filter { it.isDigit() }
                    val myName = listOf(curVals["f_2e4af831"], curVals["f_63bf46dd"]).firstOrNull { !it.isNullOrBlank() }.orEmpty().let(norm)
                    // Champs « équivalents » : proposer la valeur d'un champ frère (ex. Hospital ↔ Customer)
                    val equiv = mapOf(
                        "f_63bf46dd" to listOf("f_63bf46dd", "f_2e4af831"),
                        "f_2e4af831" to listOf("f_2e4af831", "f_63bf46dd"),
                        "f_4de117fc" to listOf("f_4de117fc", "f_40a582fe"),
                        "f_40a582fe" to listOf("f_40a582fe", "f_4de117fc"),
                        "f_cb2a3fc0" to listOf("f_cb2a3fc0", "f_b0ec75b6"),
                        "f_b0ec75b6" to listOf("f_b0ec75b6", "f_cb2a3fc0"),
                        "f_e3e4bbf3" to listOf("f_e3e4bbf3", "f_addrline"),
                        "f_addrline" to listOf("f_addrline", "f_e3e4bbf3"),
                    )
                    val labelOf = t.fields.associate { it.id to it.label }
                    val suggestions = mutableListOf<Triple<FieldDef, String, String>>() // champ cible, valeur, note (×N · via …)
                    if (curRow != null) {
                        val donors = rows.filter { it.values["f_c939b745"] != sn }.mapNotNull { r ->
                            val rv = r.values
                            val dSiren = rv["f_siren"].orEmpty().filter { it.isDigit() }
                            val dSiret = rv["f_siret"].orEmpty().filter { it.isDigit() }
                            val dName = listOf(rv["f_2e4af831"], rv["f_63bf46dd"]).firstOrNull { !it.isNullOrBlank() }.orEmpty().let(norm)
                            val match = (mySiren.length >= 9 && dSiren == mySiren) || (mySiret.length >= 14 && dSiret == mySiret) ||
                                (myName.length >= 5 && dName.isNotBlank() && (dName == myName || dName.contains(myName) || myName.contains(dName)))
                            if (match) rv else null
                        }
                        for (f in t.fields) {
                            if (f.key) continue
                            if (f.type == FieldType.COMPUTED) continue
                            if (f.id == "f_875f52c8") continue // TVA : gérée par le sélecteur
                            if (!curVals[f.id].isNullOrBlank()) continue
                            val srcIds = equiv[f.id] ?: listOf(f.id)
                            val hits = mutableListOf<Pair<String, String>>() // valeur -> libellé source
                            for (d in donors) {
                                for (sid in srcIds) {
                                    val v = d[sid]?.trim().orEmpty()
                                    if (v.isNotBlank()) { hits += v to (labelOf[sid] ?: sid); break }
                                }
                            }
                            if (hits.isEmpty()) continue
                            val best = hits.map { it.first }.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
                            val n = hits.count { it.first == best }
                            val srcLabel = hits.first { it.first == best }.second
                            val via = if (srcLabel != f.label) " · via " + srcLabel else ""
                            suggestions += Triple(f, best, "×" + n + via)
                        }
                        suggestions.sortByDescending { it.third.removePrefix("×").substringBefore(" ").toIntOrNull() ?: 0 }
                    }
                    Pair(curVals, suggestions)
                }.getOrNull()
            }
            val curV = baseInfo?.first ?: emptyMap()
            val baseSiren = curV["f_siren"]; val baseSiret = curV["f_siret"]
            val baseTva = curV["f_875f52c8"]; val baseName = curV["f_2e4af831"] ?: curV["f_63bf46dd"]
            val baseAddr = curV["f_b3c15efd"]
            AlertDialog(
                onDismissRequest = { vatInfoOpen = false },
                title = { Text("Toutes les infos — TVA") },
                text = {
                    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                        @Composable fun line(k: String, v: String?) { Text(if (v.isNullOrBlank()) "$k — —" else "$k — $v", fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp)) }
                        Text(cur.ifBlank { "—" }, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 18.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(if (chk.first) (if (chk.second) "✓ " else "✗ ") + chk.third else chk.third,
                            fontSize = 13.sp, color = if (chk.first && chk.second) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(6.dp))
                        line("SIREN", siren.ifBlank { cur.filter { it.isDigit() }.takeLast(9).ifBlank { null } })
                        line("SIRET", siret)
                        line("Entreprise (base)", baseName)
                        line("Adresse (base)", baseAddr)
                        line("TVA en base", baseTva)
                        if (baseSiren != null || baseSiret != null) line("SIREN/SIRET base", listOfNotNull(baseSiren, baseSiret).joinToString(" / "))
                        line("Origine", if (vat.isNotBlank() && vat == lastAutoVat) "auto (recherche en ligne)" else if (vat.isNotBlank()) "manuelle" else "—")
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("VIES :", fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
                            when (val v = viesInfo) {
                                null -> TextButton(onClick = {
                                    scope.launch {
                                        val d = cur.filter(Char::isDigit).takeLast(9)
                                        viesInfo = withContext(Dispatchers.IO) { viesCheck(d) } .let { ok ->
                                            when (ok) { true -> "valide ✔"; false -> "absente ✗"; null -> "injoignable" }
                                        }
                                    }
                                }) { Text("Vérifier") }
                                else -> Text(v, fontSize = 13.sp)
                            }
                        }
                        val sugs = baseInfo?.second ?: emptyList()
                        if (baseInfo != null && sn.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            if (sugs.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Compléter depuis la base (${'$'}{sugs.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { sugs.forEach { (f, v, _) -> fillBaseField(f.id, v) } }) { Text("Tout remplir") }
                                }
                                sugs.forEach { (f, v, note) ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(f.label + "  (" + note + ")", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(v, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        TextButton(onClick = { fillBaseField(f.id, v) }) { Text("Remplir") }
                                    }
                                }
                            } else {
                                Text("Rien à compléter (ou aucun autre WO de ce client en base)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { vatInfoOpen = false }) { Text("Fermer") } },
            )
        }
        if (vatPickerOpen) {
            AlertDialog(
                onDismissRequest = { vatPickerOpen = false },
                title = { Text("Rechercher une société") },
                text = {
                    Column {
                        OutlinedTextField(
                            value = vatPickerQuery,
                            onValueChange = { vatPickerQuery = it },
                            label = { Text("Nom ou SIREN") },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(modifier = Modifier.size(48.dp), onClick = { runVatSearch(vatPickerQuery) }) {
                                    Icon(Icons.Default.Search, contentDescription = "Rechercher")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        when {
                            vatPickerSearching -> Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                                androidx.compose.material3.CircularProgressIndicator()
                            }
                            else -> {}
                        }
                        val baseHits = vatBaseResults.orEmpty()
                        if (baseHits.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Depuis la base", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            baseHits.forEach { m ->
                                androidx.compose.material3.TextButton(onClick = { applyVatChoice(m, fromBase = true) }, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(vertical = 2.dp).fillMaxWidth()) {
                                        Text(m.nom, maxLines = 2, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Start, modifier = Modifier.fillMaxWidth())
                                        Text("SIREN ${m.siren.ifBlank { "—" }}  ·  TVA ${m.tva ?: "—"}  · base", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (m.address.isNotBlank()) Text(m.address, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    }
                                }
                            }
                            if (vatPickerResults?.isNotEmpty() == true || vatPickerSearching) {
                                androidx.compose.material3.Divider(modifier = Modifier.padding(vertical = 4.dp))
                                Text("En ligne", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        when {
                            vatPickerResults == null -> Text("Recherche…", style = MaterialTheme.typography.bodySmall)
                            vatPickerResults!!.isEmpty() -> Text("Aucun résultat — modifie la recherche", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> LazyColumn(Modifier.heightIn(max = 380.dp)) {
                                items(vatPickerResults!!) { m ->
                                    val tva = m.tva ?: tvaFrFromSiren(m.siren)
                                    TextButton(onClick = { applyVatChoice(m) }, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(vertical = 2.dp)) {
                                            Text(m.nom, maxLines = 2, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Start, modifier = Modifier.fillMaxWidth())
                                            Text("SIREN ${m.siren}  ·  TVA ${tva ?: "—"}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (m.address.isNotBlank()) Text(m.address, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { vatPickerOpen = false }) { Text("Fermer") } },
            )
        }
        toast?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // ---- Aperçu du modèle = formulaire rempli dans la mise en page du document ----
            SectionCard(templates.firstOrNull { it.id == selectedTemplateId }?.let { "Aperçu — ${it.name}" } ?: "Aperçu du modèle") {
                if (sourceGroupId != null) {
                    val shownIdx = draftName?.let { Regex("_(\\d+)$").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: pendingDraftIndex
                    var idxMenu by remember { mutableStateOf(false) }
                    val draftInfoText = "Brouillon : " + (draftName ?: ("auto (dès " + (templates.firstOrNull { it.id == selectedTemplateId }?.draftKey ?: "SN") + " identifié)"))
                    var draftInfoOpen by remember { mutableStateOf(false) }
                            var formInfoOpen by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        Box {
                            IconButton(onClick = { draftInfoOpen = true }, modifier = Modifier.size(48.dp)) {
                                Text("ⓘ", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            androidx.compose.material3.DropdownMenu(expanded = draftInfoOpen, onDismissRequest = { draftInfoOpen = false }) {
                                Text(draftInfoText, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 300.dp), style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { formInfoOpen = true }, modifier = Modifier.size(48.dp)) {
                                Text("ⓘ", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            androidx.compose.material3.DropdownMenu(expanded = formInfoOpen, onDismissRequest = { formInfoOpen = false }) {
                                Text("Formulaire dans la mise en page du modèle. Vert = auto-rempli · orange = modifié · rouge = à compléter. « ▾ » = suggestions / valeur auto.", modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 300.dp), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = { idxMenu = true }, modifier = Modifier.height(30.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Text("n° " + (shownIdx?.toString()?.padStart(2, '0') ?: "auto") + " ▾", fontSize = 11.sp)
                        }
                        if (idxMenu) {
                            AlertDialog(onDismissRequest = { idxMenu = false }, title = { Text("N° de brouillon") },
                                text = {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(6),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.height(240.dp)) {
                                        items(30) { idx ->
                                            val n = idx + 1
                                            OutlinedButton(onClick = { applyDraftIndex(n); idxMenu = false }, contentPadding = PaddingValues(0.dp)) { Text("%02d".format(n)) }
                                        }
                                    }
                                },
                                confirmButton = { TextButton(onClick = { idxMenu = false }) { Text("Fermer") } })
                        }
                    }
                }
                val at = templates.firstOrNull { it.id == selectedTemplateId }
                if (at == null) {
                    Text("Sélectionnez un modèle ci-dessus pour voir son rendu ici.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val snTok = at.tokens.firstOrNull { tokenSrc -> tokenSrc == "sn" || isBaseKeyField(at.mapping[tokenSrc].orEmpty()) }
                    if (snTok != null && snCandidates.isNotEmpty()) {
                        Text("Jetons détectés dans le scan :", style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(4.dp))
                        com.ric.scantoutv5.SuggestionChips(
                            suggestions = snCandidates.take(8),
                            onPick = { t ->
                                tokenOverrides = tokenOverrides.toMutableMap().apply { put(snTok, t) }
                                sn = t
                            },
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    TemplateInlineForm(
                        context = context,
                        template = at,
                        valueOf = { t ->
                            val src = tokenSrc(at, t)
                            val over = tokenOverrides[t]
                            val auto = tokenAutoValue(at, t)
                            (over ?: auto) to (if (over != null) 1 else if (auto.isNotBlank()) 0 else 2)
                        },
                        onChange = { t, v ->
                            tokenOverrides = tokenOverrides.toMutableMap().apply { put(t, v) }
                            val src = tokenSrc(at, t)
                            if (src == "sn" || isBaseKeyField(src)) sn = v
                            // Propage l'édition inline vers l'état classique : la recherche auto TVA/SIREN s'en nourrit
                            when (src) {
                                "clientName" -> clientName = v
                                "address" -> address = v
                                "phone" -> phone = v
                                "attention" -> attention = v
                                "siren" -> siren = v.filter(Char::isDigit).take(9)
                                "siret" -> siret = v.filter(Char::isDigit).take(14)
                                "vat" -> { vat = v.uppercase().filter { c -> c.isLetterOrDigit() }.take(13); vatConfirmed = false }
                                "contract" -> contract = v
                                "modele" -> modele = v
                                "matricule" -> matricule = v
                            }
                        },
                        onReset = { t ->
                            tokenOverrides = tokenOverrides - t
                            val src = tokenSrc(at, t)
                            if (src == "sn" || isBaseKeyField(src)) sn = tokenAutoValue(at, t)
                        },
                        suggestionsFor = { t ->
                            val src = tokenSrc(at, t)
                            val v = tokenOverrides[t] ?: tokenAutoValue(at, t)
                            completions(src, v).filter { it.isNotBlank() && it != v }.distinct().take(12)
                        },
                        onVies = { t -> openVatPicker() },
                        onSirenSearch = { t -> openVatPicker() },
                        sourceOf = { t -> tokenSrc(at, t) },
                        isVatOf = { t -> val src = tokenSrc(at, t); val bf = baseFieldLabelOf(src); src == "vat" || bf.contains("tva") || bf.contains("vat") },
                        vatConfirmed = vatConfirmed,
                        onVatValidate = { if (vat.isBlank()) { AppToast.post("TVA vide — impossible de valider") } else { vatConfirmed = true; AppToast.post("TVA validee") } },
                        isSirenOf = { t -> val src = tokenSrc(at, t); val bf = baseFieldLabelOf(src); src == "siren" || src == "siret" || bf.contains("siren") || bf.contains("siret") },
                        onVatInfo = { vatInfoOpen = true; viesInfo = null },
                    scopeBar = scopeBar,
                    )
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

            }
            if (activeTemplate == null) {
            if (anyShow(listOf("sn", "modele", "matricule"))) SectionCard("Machine (cliché source)") {
                if (showKey("sn") && snCandidates.isNotEmpty()) {
                    Text("Jetons détectés dans le scan :", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(4.dp))
                    com.ric.scantoutv5.SuggestionChips(
                        suggestions = snCandidates.take(8),
                        onPick = { t -> sn = t; snTouched = true },
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (showKey("sn")) Field("SN", sn, { sn = it; snTouched = true }, placeholder = "S…", suggestions = sug("sn", sn), ocrChoices = snCandidates.ifEmpty { ocrTokens }, baseChoices = sug("sn", sn))
                Spacer(Modifier.height(8.dp))
                if (showKey("modele") && modeleCandidates.isNotEmpty()) {
                    com.ric.scantoutv5.SuggestionChips(
                        suggestions = modeleCandidates.take(8),
                        onPick = { t -> modele = t },
                    )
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
                    IconButton(modifier = Modifier.size(48.dp), onClick = { pickFile.launch("*/*") }) {
                        Icon(androidx.compose.material.icons.Icons.Default.FileUpload, contentDescription = "Charger un fichier (tableur ou document) pour assister le remplissage")
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (showKey("client_nom")) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Nom du client", clientName, { clientName = it }, modifier = Modifier.weight(1f), suggestions = sug("clientName", clientName), ocrChoices = (nameCandidates + ocrTokens).distinct(), baseChoices = sug("clientName", clientName))
                    OutlinedButton(onClick = { openVatPicker() }) { Text("Chercher société") }
                }
                if (showKey("client_nom")) Spacer(Modifier.height(8.dp))
                if (showKey("adresse")) Field("Adresse", address, { address = it }, singleLine = false, suggestions = sug("address", address), ocrChoices = ocrTokens, baseChoices = sug("address", address))
                if (showKey("adresse")) Spacer(Modifier.height(8.dp))
                if (showKey("telephone") || showKey("attention")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showKey("telephone")) Field("Téléphone", phone, { phone = it }, modifier = Modifier.weight(1f), suggestions = sug("phone", phone), ocrChoices = ocrTokens, baseChoices = sug("phone", phone))
                    if (showKey("attention")) Field("À l'attention de", attention, { attention = it }, modifier = Modifier.weight(1f), suggestions = sug("attention", attention), ocrChoices = ocrTokens, baseChoices = sug("attention", attention))
                }
                if (showKey("telephone") || showKey("attention")) Spacer(Modifier.height(8.dp))
                if (showKey("siren")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field("SIREN", siren, { siren = it.filter(Char::isDigit).take(9) }, modifier = Modifier.fillMaxWidth(), suggestions = sug("siren", siren), ocrChoices = ocrTokens.filter { t -> t.all { c -> c.isDigit() } }, baseChoices = sug("siren", siren))
                }
                if (showKey("siren")) Spacer(Modifier.height(8.dp))
                if (showKey("siret")) Field("SIRET", siret, { siret = it.filter(Char::isDigit).take(14) }, ocrChoices = ocrTokens.filter { t -> t.all { c -> c.isDigit() } }, baseChoices = sug("siret", siret))
                if (showKey("siret")) Spacer(Modifier.height(8.dp))
                val vatNorm = vat.uppercase().filter { it.isLetterOrDigit() }
                val vatPattern = Regex("^FR[0-9A-Z]{2}[0-9]{9}$")
                val vatFormatOk = vatPattern.matches(vatNorm)
                if (showKey("tva")) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field("N° TVA intracom", vat, { v -> vat = v.uppercase().filter { c -> c.isLetterOrDigit() }.take(13); vatConfirmed = false }, modifier = Modifier.weight(1f), ocrChoices = ocrTokens, baseChoices = sug("vat", vat))
                    OutlinedButton(onClick = { openVatPicker() }, enabled = clientName.isNotBlank() || siren.length == 9 || effClientName.isNotBlank()) { Text("Chercher TVA") }
                }
                if (showKey("tva")) {
                    val st = vatStatus
                    val (msg, col) = when {
                        st != null -> st.second to when (st.first) {
                            1 -> androidx.compose.ui.graphics.Color(0xFF2E7D32)
                            2 -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        vat.isBlank() -> "Format : FR + 2 caractères + 9 chiffres, ex. FR40123456789 — ou touchez « Chercher TVA » (nom du client)" to MaterialTheme.colorScheme.onSurfaceVariant
                        !vatFormatOk -> "Format attendu : FR + 2 caractères + 9 chiffres (ex. FR40123456789)" to MaterialTheme.colorScheme.error
                        else -> "Format correct — « Chercher TVA » pour compléter et vérifier (VIES)" to MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = col)
                    Spacer(Modifier.height(4.dp))
                    if (vatConfirmed) {
                        OutlinedButton(onClick = { vatConfirmed = false }, modifier = Modifier.height(30.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                            Text("TVA validée ✓", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFF2E7D32))
                        }
                    } else {
                        OutlinedButton(onClick = { if (vat.isNotBlank()) vatConfirmed = true }, modifier = Modifier.height(30.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp), border = androidx.compose.foundation.BorderStroke(1.5.dp, androidx.compose.ui.graphics.Color(0xFFD97706))) {
                            Text("⚠ TVA à revoir — toucher pour valider", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFFB45309))
                        }
                    }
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
                        dbCount = baseRowCount(context)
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
            Spacer(Modifier.height(24.dp))
        }
    }

    pendingDoc?.let { (doc, tpl) ->
        val values = effectiveValues(tpl)
        val missing = tpl.tokens.count { t -> (tpl.mapping[t]?.let { src -> values[src] }).isNullOrBlank() }
        AlertDialog(
            onDismissRequest = {
                prefs.edit().putString("out_name_pattern", namePattern).putBoolean("out_keep_model_prefix", keepModelPrefix).apply()
                TemplateStore.setOutPattern(context, tpl.id, namePattern)
                pendingDoc = null
            },
            title = { Text("Document généré") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    val missingTxt = if (missing > 0) " — $missing jeton(s) manquant(s)" else ""
                    OutlinedButton(onClick = { openInWord(doc) }, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        Text("Aperçu dans Word / OnlyOffice…$missingTxt")
                    }
                    Text("Nom du fichier", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(
                        value = namePattern, onValueChange = { namePattern = it },
                        singleLine = true, placeholder = { Text("WO-{date}-{heure}") },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Nom du fichier" },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), namePattern) })
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("client", "sn", "modele", "date", "heure", "wo", "matricule", "contrat").forEach { v ->
                            AssistChip(onClick = { namePattern += "{$v}" }, label = { Text("{$v}", fontSize = 11.sp) })
                        }
                        AssistChip(
                            onClick = { keepModelPrefix = !keepModelPrefix },
                            label = { Text(if (keepModelPrefix) "✓ Préfixe du modèle" else "Préfixe du modèle", fontSize = 11.sp) },
                        )
                    }
                    Text("→ " + resolveNamePattern(namePattern, tpl) + ".docx",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            com.ric.scantoutv5.PublishFolder.displayName(outDirUri)?.let { "Dossier : $it" }
                                ?: "Dossier : Téléchargements/Scantout (défaut)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                        )
                        Text(
                            "Réglages → Synchro",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = {
                        prefs.edit().putString("out_name_pattern", namePattern).putBoolean("out_keep_model_prefix", keepModelPrefix).apply()
                        TemplateStore.setOutPattern(context, tpl.id, namePattern)
                        val name = resolveNamePattern(namePattern, tpl) + ".docx"
                        val ok = outDirUri?.let { saveDocToFolder(it, doc, name) } ?: saveDocToDefault(doc, name)
                        toast = if (ok) "Enregistré : $name" else "Échec de l'enregistrement"
                        if (ok) pendingDoc = null
                    }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) { Text("Enregistrer") }
                    OutlinedButton(onClick = {
                        if (sendDocToOneDrive(doc)) pendingDoc = null else toast = "OneDrive n'est pas installé (com.microsoft.skydrive)"
                    }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) { Text("OneDrive") }
                    OutlinedButton(onClick = { shareDoc(doc, tpl.name); pendingDoc = null }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) { Text("Partager…") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = {
                prefs.edit().putString("out_name_pattern", namePattern).putBoolean("out_keep_model_prefix", keepModelPrefix).apply()
                TemplateStore.setOutPattern(context, tpl.id, namePattern)
                pendingDoc = null
            }) { Text("Fermer") } },
        )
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
