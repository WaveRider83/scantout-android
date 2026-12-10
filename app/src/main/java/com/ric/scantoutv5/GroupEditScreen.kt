package com.ric.scantoutv5

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.widget.Toast
import kotlinx.coroutines.launch
import android.content.ClipData
import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.ric.scantoutv5.wo.WoClients
import com.ric.scantoutv5.receipt.NdfName
import com.ric.scantoutv5.receipt.texteEstNdf

private val snToken = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]")

private fun snOf(text: String): String =
    snToken.findAll(text).map { it.value.trim('-', '_', '.', '/') }
        .firstOrNull { it.length in 5..20 && it.any(Char::isLetter) && it.any(Char::isDigit) } ?: ""

/** Fiche d'un groupe de captures : nom + notes libres éditables. */
@Composable
fun GroupEditScreen(
    groupId: String,
    onClose: () -> Unit,
    onCreateDocument: ((String) -> Unit)? = null,
    onOpenTemplates: (() -> Unit)? = null,
    onOpenBase: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val flushSave = remember { mutableStateOf<() -> Unit>({}) }
    BackHandler { flushSave.value(); onClose() }
    var reload by remember { mutableIntStateOf(0) }
    var openCapture by remember { mutableStateOf<java.io.File?>(null) }
    // Fiche NDF du groupe : visible si au moins une capture est reconnue NDF (fiche existante ou
    // OCR classé en ticket). Aucune analyse n'est relancée ici.
    var showFiche by remember { mutableStateOf(false) }
    val group = remember(reload) { GroupsStore.byId(context, groupId) }
    openCapture?.let { cap ->
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            CaptureDetail(file = cap, onBack = { openCapture = null; reload++ }, onRenamed = { nf ->
                // Renommage + propagation déjà faites par CaptureRename (point unique).
                openCapture = nf
                reload++
            })
        }
        return
    }
    if (showFiche) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            // Fiche NDF du groupe (NDF 10) : totaux, récap groupé par mois et renommage en lot
            // PROPOSÉ — l'édition des fiches se fait via son crayon (TicketFicheScreen groupId).
            com.ric.scantoutv5.receipt.FicheGroupeNdfScreen(groupId = groupId, onClose = { showFiche = false; reload++ })
        }
        return
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (group == null) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text("Groupe introuvable")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onClose) { Text("Fermer") }
            }
            return@Surface
        }
        var name by remember { mutableStateOf(group.name) }
        var notes by remember { mutableStateOf(group.notes) }
        val scansDir = remember { CapturesStore.scansDir(context) }
        // Calculs lourds (EXIF, OCR, re-parse groups.json) hors thread principal :
        // l'UI s'affiche immédiatement, l'état se remplit dès que l'IO a fini.
        var captures by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
        var validated by remember { mutableStateOf<List<Pair<java.io.File, String>>>(emptyList()) }
        var allSuggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
        var neverAnalyzed by remember { mutableIntStateOf(0) }
        var ocrTexts by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
        var calcLoading by remember { mutableStateOf(true) }
        // Recalcul des suggestions : la clé porte sur les VALEURS RELUES DU STORE (group.id +
        // nom + notes + pages) et sur `reload`, incrémenté à CHAQUE écriture qui peut changer
        // les sources (OCR, renommage auto des pages, enregistrement auto du nom/notes). Sans
        // ça, la liste restait celle du premier calcul — « figée » — alors que l'OCR et les
        // taps sur les chips modifiaient justement ses entrées (texte des pages, notes).
        LaunchedEffect(group.id, group.name, group.notes, group.pages, reload) {
            calcLoading = true
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val caps = group.pages.map { java.io.File(scansDir, it) }.filter { it.exists() }
                    .sortedBy { runCatching { CapturesStore.photoTime(it) }.getOrDefault(Long.MAX_VALUE) }
                val texts = caps.associate { f -> f.name to OcrSelectionStore.loadText(context, f.name) }
                val val_ = caps.mapNotNull { f ->
                    texts[f.name]?.takeIf { it.isNotBlank() }?.let { f to it }
                }
                val sugg = Suggestions.default(context, files = caps, groupIds = listOf(group.id), includeGlobal = false)
                    .distinctBy { it.text.uppercase() }
                val na = caps.count { texts[it.name] == null && OcrSelectionStore.load(context, it.name).isEmpty() }
                Triple(caps, val_, Triple(texts, sugg, na))
            }
            captures = result.first
            validated = result.second
            ocrTexts = result.third.first
            allSuggestions = result.third.second
            neverAnalyzed = result.third.third
            calcLoading = false
        }
        var batchRunning by remember { mutableStateOf(false) }
        var batchMode by remember { mutableStateOf("all") }
        var bannerDismissed by remember { mutableStateOf(false) }
        var batchProgress by remember { mutableStateOf("") }
        val batchScope = androidx.compose.runtime.rememberCoroutineScope()
        var coverSel by remember { mutableStateOf(group.cover) }
        var showShare by remember { mutableStateOf(false) }
        var textSel by remember { mutableStateOf(group.textPage) }
        var showCoverPicker by remember { mutableStateOf(false) }
        var showTextPicker by remember { mutableStateOf(false) }
        // Enregistrement auto (comme la fiche capture) : debounce 700 ms sur nom/notes + flush à la fermeture
        fun persistIfChanged(showToast: Boolean): Boolean {
            val cur = GroupsStore.byId(context, group.id) ?: return false
            var changed = false
            val cleanName = name.trim()
            if (cleanName.isNotEmpty() && cleanName != cur.name) { GroupsStore.rename(context, group.id, cleanName); changed = true }
            if (notes != cur.notes) { GroupsStore.setNotes(context, group.id, notes); changed = true }
            if (changed) {
                if (showToast) AppToast.post("Enregistrement auto", saveIcon = true)
                // Les noms/notes sont une SOURCE des suggestions : on force la relecture du
                // groupe depuis le store et le recalcul de la liste (sinon elle reste figée
                // après un tap sur une chip, qui n'écrit que dans les notes).
                reload++
            }
            return changed
        }
        LaunchedEffect(name, notes) {
            kotlinx.coroutines.delay(700)
            persistIfChanged(showToast = true)
        }
        SideEffect { flushSave.value = { persistIfChanged(showToast = false) } }
        // Badges NDF (détection post-capture) : une seule lecture des stores pour tout le groupe,
        // calculée hors du thread principal (NdfAuto.rememberBadges).
        // Un refus explicite ne réaffiche jamais de fiche (NdfAuto.badge/badges).
        val badgesNdf = NdfAuto.rememberBadges(context, group.pages, ocrTexts, version = reload)
        val groupEstNdf = remember(badgesNdf) { badgesNdf.values.any { it != BadgeNdf.AUCUN } }
        // Contrôle POST-HOC, lecture seule : captures détectées NDF dont le nom ne suit pas
        // AAAA-MM-JJ_LIEU. Aucun renommage automatique — le badge ne fait que signaler.
        val nbNomsHorsFormat = remember(captures, badgesNdf) {
            captures.count { f ->
                badgesNdf[f.name]?.let { it != BadgeNdf.AUCUN } == true && !NdfName.estNomNdf(f.name)
            }
        }
        Column(Modifier.fillMaxSize().imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                IconButton(modifier = Modifier.size(48.dp), onClick = { flushSave.value(); onClose() }) { Icon(Icons.Default.ArrowBack, contentDescription = "Retour") }
                Text("Fiche groupe", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                IconButton(modifier = Modifier.size(48.dp), onClick = { showShare = true }) { Icon(Icons.Default.Share, contentDescription = "Partager le groupe") }
                if (groupEstNdf) {
                    IconButton(modifier = Modifier.size(48.dp), onClick = { showFiche = true }) { Icon(Icons.Default.Description, contentDescription = "Fiche NDF du groupe") }
                }
                onCreateDocument?.let { act ->
                    IconButton(modifier = Modifier.size(48.dp), onClick = { act(groupId) }) { Icon(Icons.Default.Description, contentDescription = "Créer un document pour ce groupe") }
                }
                onOpenTemplates?.let { act ->
                    IconButton(modifier = Modifier.size(48.dp), onClick = act) { Icon(Icons.Default.ViewAgenda, contentDescription = "Modèles de documents") }
                }
                onOpenBase?.let { act ->
                    IconButton(modifier = Modifier.size(48.dp), onClick = act) { Icon(Icons.Default.Storage, contentDescription = "Base locale") }
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Créé le ${SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(group.createdAt))} · ${group.pages.size} page(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Nom du groupe") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), name) })
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it },
                    label = { Text("Notes") },
                    placeholder = { Text("Ex. machine, client, consignes…") },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Notes" }, minLines = 5, maxLines = 12,
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), notes) })
                if (calcLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) else SuggestionChips(allSuggestions, modifier = Modifier.fillMaxWidth(), rememberKey = "notes", onPick = { tok ->
                    notes = if (notes.isBlank()) tok else if (notes.contains(tok)) notes else notes.trimEnd() + "\n" + tok
                })
                Text(
                    "Personnalisation",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
                // Photo de couverture
                val effCover = GroupsStore.effectiveCover(group.copy(cover = coverSel), scansDir)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    val coverFile = effCover?.let { File(scansDir, it) }
                    val cBmp = remember(coverFile?.absolutePath) {
                        coverFile?.let { f -> loadRotatedBitmap(context, f, 256, OcrSelectionStore.loadRotation(context, f.name))?.asImageBitmap() }
                    }
                    Box(Modifier.size(64.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        if (cBmp != null) {
                            Image(cBmp, contentDescription = "Couverture", contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text("?", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Photo de couverture", style = MaterialTheme.typography.bodyMedium)
                        Text(coverSel?.let { "Choisie : $it" } ?: "Par défaut (la plus ancienne)",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { showCoverPicker = true }) { Text("Choisir…") }
                }
                // Texte OCR de référence
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Texte OCR de référence", style = MaterialTheme.typography.bodyMedium)
                        Text(textSel ?: "Aucun — le groupe n'a pas de texte attitré",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { showTextPicker = true }) { Text(if (textSel == null) "Choisir…" else "Modifier…") }
                }
                textSel?.let { tp ->
                    val refText = remember(tp) { OcrSelectionStore.loadText(context, tp) }
                    Surface(tonalElevation = 1.dp, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp)) {
                            Text("Aperçu du texte retenu — $tp", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                            Text(refText?.take(240) ?: "(page sans texte validé)",
                                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
                if (showCoverPicker) {
                    AlertDialog(
                        onDismissRequest = { showCoverPicker = false },
                        title = { Text("Photo de couverture") },
                        text = {
                            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                TextButton(onClick = { GroupsStore.setCover(context, group.id, null); coverSel = null; showCoverPicker = false }) {
                                    Text("Par défaut (la plus ancienne)")
                                }
                                Text("Pages du groupe", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                                captures.chunked(4).forEach { row ->
                                    Row {
                                        row.forEach { f ->
                                            CoverPickCell(f, effCover) { GroupsStore.setCover(context, group.id, f.name); coverSel = f.name; showCoverPicker = false }
                                        }
                                    }
                                }
                                GroupsStore.subtree(context, group.id).forEach { (path, sg) ->
                                    val subFiles = remember(sg.id, sg.pages) {
                                        sg.pages.map { File(scansDir, it) }.filter { it.exists() }
                                            .sortedBy { runCatching { CapturesStore.photoTime(it) }.getOrDefault(Long.MAX_VALUE) }
                                    }
                                    if (subFiles.isNotEmpty()) {
                                        Text("Sous-groupe : $path", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                                        subFiles.chunked(4).forEach { row ->
                                            Row {
                                                row.forEach { f ->
                                                    CoverPickCell(f, effCover) { GroupsStore.setCover(context, group.id, f.name); coverSel = f.name; showCoverPicker = false }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showCoverPicker = false }) { Text("Fermer") } }
                    )
                }
                if (showTextPicker) {
                    AlertDialog(
                        onDismissRequest = { showTextPicker = false },
                        title = { Text("Texte OCR de référence") },
                        text = {
                            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                TextButton(onClick = { GroupsStore.setTextPage(context, group.id, null); textSel = null; showTextPicker = false }) {
                                    Text("Aucun")
                                }
                                if (validated.isEmpty()) {
                                    Text("Aucune capture du groupe n'a de texte OCR validé.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    validated.forEach { (f, text) ->
                                        val sn = snOf(text)
                                        Surface(
                                            tonalElevation = 1.dp,
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable {
                                                GroupsStore.setTextPage(context, group.id, f.name); textSel = f.name; showTextPicker = false
                                            }
                                        ) {
                                            Column(Modifier.padding(8.dp)) {
                                                Text(f.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                                if (sn.isNotBlank()) Text("SN : $sn", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                Text(text.take(140).replace("\n", " "), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { showTextPicker = false }) { Text("Fermer") } }
                    )
                }

                // neverAnalyzed calculé en arrière-plan (voir LaunchedEffect)
                val startOnlyNewBatch: () -> Unit = {
                    batchMode = "onlyNew"
                    batchRunning = true
                    batchScope.launch {
                        var done = 0
                        val todo = captures.filter { OcrSelectionStore.loadText(context, it.name) == null && OcrSelectionStore.load(context, it.name).isEmpty() }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            for (f in todo) {
                                batchProgress = "OCR ${done + 1}/${todo.size}…"
                                runCatching {
                                    val rot = OcrSelectionStore.loadRotation(context, f.name)
                                    val bmp = loadRotatedBitmap(context, f, 1600, rot) ?: return@runCatching
                                    val zones = OcrEngine.recognize(bmp, Settings.barcodesEnabled(context))
                                    val text = zones.joinToString("\n") { it.text }.trim()
                                    if (text.isNotBlank()) {
                                        OcrSelectionStore.save(context, f.name, zones.map { it.text })
                                        OcrSelectionStore.saveText(context, f.name, text)
                                        AutoRename.maybeRename(context, f)
                                    }
                                }
                                done++
                            }
                        }
                        batchProgress = ""
                        batchRunning = false
                        reload++
                        AppToast.post("OCR auto ($done nouvelle(s) capture(s))")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    // En-tête compact : une seule ligne, jamais de retour à la ligne
                    Text(
                        buildAnnotatedString {
                            append("Captures ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("${captures.size}") }
                            append(" · ")
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) {
                                append("${validated.size} validées")
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = !batchRunning && neverAnalyzed > 0,
                        onClick = startOnlyNewBatch,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    ) {
                        Text(
                            if (batchRunning && batchMode == "onlyNew") (batchProgress.ifBlank { "OCR…" }) else "Non analysées ($neverAnalyzed)",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    TextButton(
                        enabled = !batchRunning && captures.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        onClick = {
                        batchMode = "all"
                        batchRunning = true
                        batchScope.launch {
                            var done = 0
                            val todo = captures.filter { OcrSelectionStore.loadText(context, it.name) == null }
                            if (todo.isEmpty()) {
                                batchRunning = false
                                AppToast.post("Toutes les captures sont déjà validées ✓")
                                return@launch
                            }
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                for (f in todo) {
                                    batchProgress = "OCR ${done + 1}/${todo.size}…"
                                    runCatching {
                                        val rot = OcrSelectionStore.loadRotation(context, f.name)
                                        val bmp = loadRotatedBitmap(context, f, 1600, rot) ?: return@runCatching
                                        val zones = OcrEngine.recognize(bmp, Settings.barcodesEnabled(context))
                                        val text = zones.joinToString("\n") { it.text }.trim()
                                        if (text.isNotBlank()) {
                                            OcrSelectionStore.save(context, f.name, zones.map { it.text })
                                            OcrSelectionStore.saveText(context, f.name, text)
                                            AutoRename.maybeRename(context, f)
                                        }
                                    }
                                    done++
                                }
                            }
                            batchProgress = ""
                            batchRunning = false
                            reload++
                            AppToast.post("OCR auto : $done capture(s) traitée(s)")
                        }
                    }) {
                        Text(
                            if (batchRunning && batchMode == "all") (batchProgress.ifBlank { "OCR…" }) else "Tout valider",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                if (batchRunning) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (nbNomsHorsFormat > 0 && !batchRunning) {
                    // Contrôle lecture seule : on liste, on ne renomme pas.
                    Text(
                        "$nbNomsHorsFormat capture(s) NDF au nom hors format AAAA-MM-JJ_LIEU",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    )
                }
                if (neverAnalyzed > 0 && !bannerDismissed && !batchRunning) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "$neverAnalyzed capture(s) jamais analysée(s)",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = startOnlyNewBatch) { Text("Analyser") }
                            IconButton(modifier = Modifier.size(48.dp), onClick = { bannerDismissed = true }) {
                                Icon(Icons.Default.Close, contentDescription = "Ignorer", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (captures.isEmpty() && calcLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (captures.isEmpty()) {
                    Text(
                        "Aucune capture dans ce groupe.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                captures.forEach { f ->
                    val text = ocrTexts[f.name]?.takeIf { it.isNotBlank() }
                    val sn = text?.let { snOf(it) }.orEmpty()
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth().clickable { openCapture = f }
                    ) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                f.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (badgesNdf[f.name]?.let { it != BadgeNdf.AUCUN } == true && !NdfName.estNomNdf(f.name)) {
                                Text(
                                    "Nom hors format NDF (AAAA-MM-JJ_LIEU)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            if (sn.isNotBlank()) {
                                Text(
                                    "SN : $sn",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (text != null) {
                                Text(
                                    text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 4
                                )
                            } else {
                                Text(
                                    "Texte OCR non validé",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
        if (showShare) {
            val sub = GroupsStore.subtree(context, group.id).map { it.second }
            val tree = listOf(group) + sub
            val files = tree.flatMap { it.pages.map { p -> File(scansDir, p) } }.filter { it.exists() }
            ShareFormatDialog(files, tree.map { it.id }) { showShare = false }
        }
    }
}

@Composable
private fun CoverPickCell(f: File, effCover: String?, onPick: () -> Unit) {
    val context = LocalContext.current
    val bmp = remember(f.absolutePath) {
        loadRotatedBitmap(context, f, 192, OcrSelectionStore.loadRotation(context, f.name))?.asImageBitmap()
    }
    val selected = (effCover == f.name)
    Box(
        Modifier
            .padding(3.dp)
            .size(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(
                if (selected) 3.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else Color(0x33FFFFFF),
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onPick)
    ) {
        if (bmp != null) Image(bmp, contentDescription = f.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}
