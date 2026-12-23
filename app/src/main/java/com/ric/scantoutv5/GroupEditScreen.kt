package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Rayons

import com.ric.scantoutv5.theme.Couleur

import androidx.compose.foundation.shape.CircleShape
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PostAdd
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.horizontalScroll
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.ClipData
import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.ric.scantoutv5.wo.BaseSchema
import com.ric.scantoutv5.wo.BaseTable
import com.ric.scantoutv5.wo.DataRoles
import com.ric.scantoutv5.wo.FicheMachine
import com.ric.scantoutv5.wo.FichesMachines
import com.ric.scantoutv5.receipt.NdfName
import com.ric.scantoutv5.receipt.texteEstNdf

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
    // Import image ou PDF directement dans le groupe ouvert (ajout immédiat, pas de sélecteur
    // de groupe) : OpenDocument accepte image/* ET application/pdf ; un PDF est rendu page par
    // page (1 page = 1 capture JPEG, [PdfImport]).
    val importUiScope = rememberCoroutineScope()
    var importEnCours by remember { mutableStateOf(false) }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && !importEnCours) {
            importEnCours = true
            // Import dans le scope applicatif : même si l'écran se ferme pendant le rendu du
            // PDF, les pages sont créées PUIS rattachées au groupe — jamais de page orpheline
            // dans scans/. Seule la partie UI (rechargement de l'écran) repasse par le scope de
            // l'écran, donc sans effet s'il est déjà parti.
            PdfImport.importScope.launch {
                try {
                    val files: List<File>? = if (PdfImport.estPdf(context, uri)) {
                        AppToast.post("Import du PDF…")
                        PdfImport.importer(context, uri)
                    } else {
                        CapturesStore.importFromUri(context, uri)?.let { listOf(it) }
                    }
                    if (files.isNullOrEmpty()) {
                        AppToast.post("Import impossible : fichier illisible ou PDF sans page")
                        return@launch
                    }
                    files.forEach { GroupsStore.addPage(context, groupId, it.name) }
                    val gname = GroupsStore.byId(context, groupId)?.name ?: "groupe"
                    val n = files.size
                    AppToast.post(
                        if (n > 1) "$n pages ajoutées à « $gname »" else "1 page ajoutée à « $gname »",
                    )
                    postImportProcessing(context, files)
                    importUiScope.launch { reload++ }
                } finally {
                    importUiScope.launch { importEnCours = false }
                }
            }
        }
    }
    // Fiche NDF du groupe : visible si au moins une capture est reconnue NDF (fiche existante ou
    // OCR classé en ticket). Aucune analyse n'est relancée ici.
    var showFiche by remember { mutableStateOf(false) }
    // [NdfAuto.revision] change dès qu'une fiche ou un renommage auto arrive (actualisation en
    // fond) : le groupe est relu pour que la liste des captures suive les nouveaux noms.
    val revisionNdf = NdfAuto.revision
    val group = remember(reload, revisionNdf) { GroupsStore.byId(context, groupId) }
    // Captures du groupe, dans l'ordre choisi : sans elles, la fiche capture ouverte depuis ici
    // n'aurait aucune voisine et le balayage d'une page à l'autre n'aurait rien à parcourir.
    val pages = remember(group?.id, group?.pages, reload) {
        val dir = CapturesStore.scansDir(context)
        val files = group?.pages?.map { java.io.File(dir, it) }?.filter { it.exists() }.orEmpty()
        when (Settings.orderMode(context)) {
            Settings.ORDER_DATE_ASC -> files.sortedBy { CapturesStore.photoTime(it) }
            Settings.ORDER_DATE_DESC -> files.sortedByDescending { CapturesStore.photoTime(it) }
            Settings.ORDER_NAME -> files.sortedBy { it.name.lowercase() }
            Settings.ORDER_TYPE -> {
                val types = CaptureTypeStore.load(context)
                files.sortedWith(compareBy({ types[it.name]?.ordinal ?: 99 }, { -CapturesStore.photoTime(it) }))
            }
            else -> files
        }
    }
    openCapture?.let { cap ->
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            CaptureDetail(
                file = cap,
                siblings = pages,
                onSelect = { openCapture = it },
                onBack = { openCapture = null; reload++ },
                onRenamed = { nf ->
                // Renommage + propagation déjà faites par CaptureRename (point unique).
                    openCapture = nf
                    reload++
                },
            )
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
        var menuHeader by remember { mutableStateOf(false) }
        // Proposition d'actualisation intelligente à la coche NDF (nombre de captures du sous-arbre).
        var propActualisation by remember { mutableStateOf<Int?>(null) }
        // Analyse NDF explicite (bouton du groupe NDF) : progression globale + état du bouton.
        var analyseNdfEnCours by remember { mutableStateOf(false) }
        val actualisationScope = rememberCoroutineScope()
        var showModel by remember { mutableStateOf(false) }
        var snRev by remember { mutableIntStateOf(0) }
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
        // Groupe déclaré « notes de frais » : lui-même ou un ancêtre (héritage parentId).
        val ndfHerite = remember(group.id, group.parentId, reload) {
            group.parentId?.let { pid -> GroupsStore.estNdf(context, pid) } ?: false
        }
        var ndfGroupe by remember(group.id, reload) { mutableStateOf(group.ndf) }
        val groupEstNdf = remember(badgesNdf, ndfGroupe, ndfHerite) {
            ndfGroupe || ndfHerite || badgesNdf.values.any { it != BadgeNdf.AUCUN }
        }
        // Contrôle POST-HOC, lecture seule : captures détectées NDF dont le nom ne suit pas
        // AAAA-MM-JJ_LIEU. Aucun renommage automatique — le badge ne fait que signaler.
        val nbNomsHorsFormat = remember(captures, badgesNdf) {
            captures.count { f ->
                badgesNdf[f.name]?.let { it != BadgeNdf.AUCUN } == true && !NdfName.estNomNdf(f.name)
            }
        }
        if (showModel) {
            FicheModelSheet(
                modelId = FicheModelStore.DEFAULT_GROUP_ID,
                onDismiss = { showModel = false },
                onChanged = { snRev++ },
            )
        }
        Column(Modifier.fillMaxSize().imePadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            ) {
                IconButton(modifier = Modifier.size(48.dp), onClick = { flushSave.value(); onClose() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour") }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Groupe",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        name.trim().ifEmpty { group.name },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // État de synchronisation du groupe ouvert (remplace le bouton « Synchroniser ce
                // groupe », décision Ric 18/12) : simple voyant, sans action.
                GroupSyncIcon(group = group, name = name, notes = notes)
                // Import image / PDF dans ce groupe (bouton dédié dans la barre d'en-tête).
                IconButton(
                    modifier = Modifier.size(48.dp),
                    onClick = { importLauncher.launch(arrayOf("image/*", "application/pdf")) },
                ) {
                    Icon(
                        Icons.Outlined.AddPhotoAlternate,
                        contentDescription = "Importer une image ou un PDF",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                FilledTonalButton(
                    onClick = { showShare = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(40.dp),
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Partager", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                Box {
                    IconButton(modifier = Modifier.size(48.dp), onClick = { menuHeader = true }) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "Options du groupe",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    DropdownMenu(expanded = menuHeader, onDismissRequest = { menuHeader = false }) {
                        if (groupEstNdf) {
                            DropdownMenuItem(
                                text = { Text("Fiche NDF") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = null) },
                                onClick = { menuHeader = false; showFiche = true },
                            )
                        }
                        onCreateDocument?.let { act ->
                            DropdownMenuItem(
                                text = { Text("Créer un document") },
                                leadingIcon = { Icon(Icons.Outlined.PostAdd, contentDescription = null) },
                                onClick = { menuHeader = false; act(groupId) },
                            )
                        }
                        onOpenTemplates?.let { act ->
                            DropdownMenuItem(
                                text = { Text("Modèles") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Article, contentDescription = null) },
                                onClick = { menuHeader = false; act() },
                            )
                        }
                        onOpenBase?.let { act ->
                            DropdownMenuItem(
                                text = { Text("Base locale") },
                                leadingIcon = { Icon(Icons.Outlined.TableChart, contentDescription = null) },
                                onClick = { menuHeader = false; act() },
                            )
                        }
                    }
                }
            }
            // ── Identité de la fiche : SN et champs du modèle, calculés une fois ───────────────
            // Le SN est lu EN UN SEUL POINT (SnDetect) : la fiche, les cartes de groupe, la liste
            // des captures et le renommage donnent désormais le même numéro — et seulement un
            // numéro dont la FORME existe dans la base.
            val gmodel = remember(snRev) { FicheModelStore.byId(context, FicheModelStore.DEFAULT_GROUP_ID) }
            val linkedSn = remember(group.id, snRev) { SnLinkStore.snOf(context, group.id) }
            val detectedSn = remember(group.id, snRev, ocrTexts) {
                if (linkedSn != null) null else SnDetect.votes(context, group.pages.map { ocrTexts[it] })
            }
            // Ne lit le nom et les notes que si rien d'autre n'a donné de SN : sinon on relirait la
            // base à chaque frappe dans le champ « Nom du groupe ».
            val nameSn = if (linkedSn == null && detectedSn?.sn == null) {
                remember(group.id, name, notes, snRev) {
                    SnDetect.fromText(context, name) ?: SnDetect.fromText(context, notes)
                }
            } else null
            val ficheSn = linkedSn ?: detectedSn?.sn ?: nameSn
            // La table des machines n'a pas de nom imposé : « wo » chez l'un, « IB » chez l'autre.
            // On la reconnaît à la FORME de ses numéros de série, pas à son intitulé.
            val machineHit = remember(snRev) {
                runCatching {
                    val tables = BaseSchema.all(context)
                    DataRoles.machineTable(tables) { id ->
                        BaseTable.all(context, id).map { it.values }
                    }
                }.getOrNull()
            }
            val ficheClient = remember(ficheSn, snRev) {
                val sn = ficheSn ?: return@remember null
                runCatching { FichesMachines.findBySn(context, sn) }.getOrNull() ?: machineHit?.let { h ->
                    // Même numéro, table désignée par les données : la ligne existe, elle n'est
                    // simplement pas dans la table que le mappage historique connaît.
                    BaseTable.all(context, h.tableId)
                        .firstOrNull { r -> r.values[h.fieldId]?.trim().equals(sn.trim(), true) }
                        ?.values?.get(h.fieldId)
                        ?.let { FicheMachine(sn = it, extra = mapOf("__table" to h.tableLabel)) }
                }
            }
            val primaryLabel = gmodel?.fields?.firstOrNull { it.source == gmodel.primary }?.label
                ?: "SN / N° de série"
            val linkedAuto = remember(group.id, snRev) { SnLinkStore.linkOf(context, group.id)?.auto == true }
            // Sans table de machines, l'absence d'une ligne ne prouve RIEN sur le numéro.
            val machineTable = remember(snRev) {
                runCatching { FichesMachines.hasMachineTable(context) }.getOrDefault(false) || machineHit != null
            }
            // Liaison automatique : un SN détecté par vote concordant vaut pour TOUT le groupe, y
            // compris les captures qui n'ont rien lu. Sans cela chaque groupe restait à valider à
            // la main et ses captures gardaient des numéros différents.
            LaunchedEffect(group.id, detectedSn?.sn) {
                val s = detectedSn?.sn
                if (s != null && SnLinkStore.snOf(context, group.id) == null) {
                    SnLinkStore.link(context, group.id, s, auto = true)
                    snRev++
                }
            }
            // ── Rapport WOFR rattaché au groupe (par SN + date du groupe, liaison persistée) ──
            var woRev by remember { mutableIntStateOf(0) }
            var woLie by remember { mutableStateOf<WoRapport?>(null) }
            var woRetire by remember { mutableStateOf(false) }
            var woPicker by remember { mutableStateOf(false) }
            var woApercu by remember { mutableStateOf<WoRapport?>(null) }
            // Pourquoi aucun rapport : sans ligne visible, un index vide ou un SN non lié passait
            // pour une panne (d'autant plus gênant sans adb pour lire wo_reports.json).
            var woRaison by remember { mutableStateOf<String?>(null) }
            val woScope = rememberCoroutineScope()
            var woRecherche by remember { mutableStateOf(false) }
            var woMessage by remember { mutableStateOf<String?>(null) }
            // Recherche automatique WOFR : SN d'abord (même résolution que la ligne Rapport), puis
            // à défaut la date du groupe (comme la réf externe NDF) — un seul rapport ce jour-là
            // est rattaché, plusieurs ouvrent la liste, aucun le dit.
            fun rechercherWofrAuto() {
                if (woRecherche) return
                woRecherche = true
                woMessage = null
                woScope.launch {
                    val res: Triple<String, WoRapport?, Boolean> = withContext(Dispatchers.IO) {
                        val rapports = runCatching { WoStore.load(context) }.getOrDefault(emptyList())
                        if (rapports.isEmpty()) {
                            Triple("Aucun rapport WOFR indexé — Réglages › Notes de frais › Rapports WO.", null, false)
                        } else {
                            // rapportDuGroupe fait déjà la détection auto (SN puis rapport unique du jour).
                            val trouve = runCatching { WoStore.rapportDuGroupe(context, group.id, ficheSn) }.getOrNull()
                            if (trouve != null) {
                                Triple("Rapport ${trouve.wo} trouvé.", trouve, false)
                            } else {
                                val date = runCatching { WoStore.dateGroupe(context, group.id) }.getOrNull()
                                val duJour = runCatching { WoStore.duJour(rapports, date) }.getOrDefault(emptyList())
                                when {
                                    duJour.size > 1 ->
                                        Triple("${duJour.size} rapports WOFR datés du $date — choisis-en un.", null, true)
                                    date == null -> Triple("Date du groupe introuvable.", null, false)
                                    else -> Triple("Aucun rapport WOFR daté du $date.", null, false)
                                }
                            }
                        }
                    }
                    woRecherche = false
                    val (msg, trouve, versPicker) = res
                    if (trouve != null) {
                        woRev++
                    } else {
                        woMessage = msg
                        if (versPicker) woPicker = true
                    }
                }
            }
            LaunchedEffect(group.id, ficheSn, snRev, woRev, reload) {
                val etat = withContext(Dispatchers.IO) {
                    val rapports = runCatching { WoStore.load(context) }.getOrDefault(emptyList())
                    val trouve = runCatching { WoStore.rapportDuGroupe(context, group.id, ficheSn) }.getOrNull()
                    val lien = runCatching { WoLinkStore.linkOf(context, group.id) }.getOrNull()
                    // Retrait explicite : l'entrée « wo vide » est conservée pour ne pas re-résoudre
                    // par SN, et l'UI garde une porte de sortie (bouton « Choisir »).
                    val vide = trouve == null && lien?.wo?.isBlank() == true
                    val raison: String? = when {
                        trouve != null || vide -> null
                        rapports.isEmpty() -> "aucun rapport indexé — Réglages › Notes de frais › Rapports WO"
                        lien != null && !lien.auto && lien.wo.isNotBlank() ->
                            if (rapports.none { it.wo.equals(lien.wo, ignoreCase = true) }) {
                                "rapport ${lien.wo} absent de l'index — rescanne le dossier"
                            } else null
                        else -> {
                            val sn = ficheSn?.takeIf { it.isNotBlank() }
                                ?: runCatching { WoStore.snGroupe(context, group.id) }.getOrNull()
                            val date = runCatching { WoStore.dateGroupe(context, group.id) }.getOrNull()
                            val duJour = runCatching { WoStore.duJour(rapports, date) }.getOrDefault(emptyList())
                            when {
                                duJour.size > 1 -> "${duJour.size} rapports WOFR datés du $date — choisis-en un"
                                sn == null && date == null -> "SN du groupe non lié"
                                sn != null && date != null -> "aucun rapport pour le SN $sn ni pour le $date"
                                sn != null -> "aucun rapport pour le SN $sn"
                                date != null -> "aucun rapport WOFR daté du $date"
                                else -> "aucun rapport trouvé"
                            }
                        }
                    }
                    Triple(trouve, vide, raison)
                }
                woLie = etat.first
                woRetire = etat.second
                woRaison = etat.third
            }
            // Les AUTRES numéros lus dans le groupe ne sont pas des erreurs : ce sont les
            // sous-objets (une machine, son lecteur, son onduleur…), chacun avec ses pages.
            val snPages = remember(group.id, ocrTexts, snRev) {
                val m = LinkedHashMap<String, MutableList<String>>()
                for (p in group.pages) {
                    SnDetect.fromText(context, ocrTexts[p])?.let { s -> m.getOrPut(s) { mutableListOf() }.add(p) }
                }
                m
            }
            val subObjects = snPages.filterKeys { it != ficheSn }
            // Règle d'accueil des autres numéros : elle vient du MODÈLE de fiche (paramétrable),
            // jamais du code. Sans règle, l'app ne propose rien et n'écrit rien dans la base.
            val subRule = remember(snRev) {
                FicheModelStore.byId(context, FicheModelStore.DEFAULT_GROUP_ID)?.sub
            }
            val subTableLabel = remember(subRule, snRev) {
                subRule?.let { r -> com.ric.scantoutv5.wo.BaseSchema.table(context, r.tableId)?.label }
            }
            // Un numéro absent de la table des machines peut être un SN d'un autre constructeur :
            // s'il existe dans une autre table, c'est une piste à montrer, pas un numéro faux.
            val otherTables = remember(ficheSn, ficheClient, snRev) {
                if (ficheSn == null || ficheClient != null) emptyList()
                else SnDetect.tablesWith(context, ficheSn)
            }
            var lookup by remember(group.id) { mutableStateOf<SnLookup.Result?>(null) }
            // Texte OCR de TOUTES les pages du groupe : base des suggestions du champ lié.
            val groupOcr = remember(ocrTexts, group.pages) {
                group.pages.mapNotNull { p -> ocrTexts[p]?.takeIf { it.isNotBlank() } }.joinToString("\n")
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // ── Nom + Notes ───────────────────────────────────────────────────────────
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
                    "Créé le ${SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(group.createdAt))} · ${group.pages.size} page(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // ── N° de série ───────────────────────────────────────────────────────────
                Text(
                    "N° de série",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // ── Champ principal : le SN, EN HAUT, TOUJOURS ────────────────────────────
                // Même sans lecture, la ligne existe : un champ qui disparaît laisse croire qu'il
                // n'est pas dans le modèle, alors qu'il attend simplement un numéro.
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = when {
                        ficheSn == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ficheClient != null -> Couleur.success.copy(alpha = 0.14f)
                        else -> Couleur.warning.copy(alpha = 0.16f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                .background(
                                    when {
                                        ficheSn == null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        ficheClient != null -> Couleur.success
                                        else -> Couleur.warning
                                    }
                                )
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(primaryLabel, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                ficheSn ?: "Non lu",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (ficheSn != null) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (ficheSn == null) MaterialTheme.colorScheme.onSurfaceVariant
                                        else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                        Text(
                            when {
                                ficheSn == null -> "aucune lecture"
                                ficheClient != null -> if (linkedAuto) "lié auto · en base" else "en base"
                                !machineTable -> if (linkedSn != null) "lié" else "lu"
                                linkedSn != null -> "lié · absent de la base"
                                else -> "lu · absent de la base"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                ficheSn == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                ficheClient != null -> Couleur.success
                                else -> Couleur.warning
                            },
                        )
                    }
                }
                // ── Rapport WOFR rattaché (une ligne : n° WO · date · n° de rapport) ──────────
                woLie?.let { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        // Numéro WOFR trouvé + date + n° de rapport en une ligne ; un clic ouvre
                        // l'aperçu du PDF (source relue à l'ouverture, jamais un chemin deviné).
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).clickable { woApercu = r }.padding(vertical = 6.dp),
                        ) {
                            Icon(
                                Icons.Outlined.PictureAsPdf,
                                contentDescription = "Voir le PDF ${r.wo}",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Rapport : " + listOfNotNull(
                                    r.wo,
                                    r.date,
                                    r.rapport?.let { "n° $it" },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        TextButton(onClick = { woPicker = true }) { Text("Changer") }
                        TextButton(onClick = {
                            runCatching { WoLinkStore.retirer(context, group.id) }
                            woRev++
                        }) { Text("Retirer") }
                    }
                }
                if (woLie == null && woRetire) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Rapport : aucun (retiré)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { woPicker = true }) { Text("Choisir") }
                    }
                }
                if (woLie == null && !woRetire && woRaison != null) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            "Rapport WOFR : aucun" + (woRaison?.let { " — $it" } ?: ""),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { rechercherWofrAuto() }, enabled = !woRecherche) {
                                Text(if (woRecherche) "Recherche…" else "Rechercher")
                            }
                            TextButton(onClick = { woPicker = true }) { Text("Choisir") }
                        }
                        woMessage?.let { m ->
                            Text(
                                m,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                // ── Rechercher par (champ lié) + suggestions — même bloc que la fiche capture ──
                // Le champ lié est mémorisé PAR GROUPE sous la clé « grp:<id> » : le choix de la
                // fiche capture du même groupe (clé = id du groupe) n'est pas écrasé.
                val lk = FicheLookupBlock(
                    model = gmodel,
                    persistKey = FicheLookupKeys.groupe(group.id),
                    resetKey = group.id,
                    suggestKey = group.id,
                    ocrKey = groupOcr,
                    ocrText = { groupOcr },
                    sn = linkedSn,
                    rev = reload + snRev,
                    freeKey = group.id,
                    groupValues = {
                        val gv = ArrayList<String>()
                        linkedSn?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                        detectedSn?.sn?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                        group.name.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                        notes.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                        runCatching { TicketsStore.load(context) }.getOrDefault(emptyMap())
                            .filterKeys { it in group.pages.toSet() }
                            .values.forEach { f ->
                                f.date?.toString()?.let { gv.add(it) }
                                f.lieu?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                                f.ville?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                                f.refExterne?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                                f.champs.forEach { c -> c.valeur.takeIf { it.isNotBlank() }?.let { gv.add(it) } }
                            }
                        gv
                    },
                )
                // Enregistrement retrouvé par le champ lié : on propose de le lier (jamais en
                // douce) et on montre ses champs du modèle groupe comme sur la fiche capture.
                lk.hit?.let { hit ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Machine retrouvée : SN ${hit.sn}" +
                                hit.name.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Couleur.success,
                            modifier = Modifier.weight(1f),
                        )
                        if (linkedSn != hit.sn) {
                            TextButton(onClick = {
                                SnLinkStore.link(context, group.id, hit.sn, auto = false)
                                snRev++
                            }) { Text("Lier") }
                        }
                    }
                    // Déjà la machine liée : « Champs de la fiche » les rend plus bas, sans doublon.
                    if (hit.sn != ficheSn) FicheShownRows(lk.shown)
                }
                // ── Choix du SN : c'est l'utilisateur qui tranche ─────────────────────────
                // Le vote propose, il ne décide pas. Tous les numéros lus dans le groupe sont
                // cliquables, y compris ceux que la base ne connaît pas (affichés « SN inconnu »),
                // et une saisie manuelle reste possible.
                var snPicker by remember(group.id) { mutableStateOf(false) }
                var snManual by remember(group.id) { mutableStateOf("") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { snPicker = true }) {
                        Text(if (linkedSn == null) "Choisir le SN" else "Changer de SN")
                    }
                    if (linkedSn != null) {
                        TextButton(onClick = {
                            SnLinkStore.unlink(context, group.id)
                            snRev++
                        }) { Text("Délier") }
                    }
                    // Toujours disponible : retrouve la MACHINE par ce qu'on sait d'elle (nom du
                    // groupe, notes) quand la lecture OCR ne donne rien — ou donne un doute.
                    TextButton(onClick = {
                        lookup = runCatching {
                            val tabs = SnDetect.tables(context)
                            var res: SnLookup.Result = SnLookup.Result.None
                            for (tab in tabs) {
                                val keyId = tab.fields.firstOrNull { it.key }?.id ?: "sn"
                                val rows = com.ric.scantoutv5.wo.BaseTable.all(context, tab.id).map { it.values }
                                if (rows.isEmpty()) continue
                                res = SnLookup.findByTexts(rows, keyId, listOf(name, notes))
                                if (res !is SnLookup.Result.None) break
                            }
                            res
                        }.getOrDefault(SnLookup.Result.None)
                    }) { Text("Rechercher dans la base") }
                }
                if (snPicker) {
                    // Candidats = tous les numéros réellement lus dans les pages, le plus lu en
                    // premier, plus celui du nom/notes. Aucun n'est écarté pour cause de format :
                    // un numéro absent de la base est signalé, pas supprimé.
                    val candidates = remember(group.id, ocrTexts, snRev, name, notes) {
                        val m = LinkedHashMap<String, Int>()
                        for (p in group.pages) {
                            SnDetect.fromText(context, ocrTexts[p])?.let { s -> m[s] = (m[s] ?: 0) + 1 }
                        }
                        (SnDetect.fromText(context, name) ?: SnDetect.fromText(context, notes))
                            ?.let { s -> if (s !in m) m[s] = 0 }
                        m.entries.sortedByDescending { it.value }.map { it.key to it.value }
                    }
                    AlertDialog(
                        onDismissRequest = { snPicker = false },
                        title = { Text("SN du groupe") },
                        text = {
                            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                                Text(
                                    "Le numéro choisi vaut pour TOUTES les captures du groupe.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (candidates.isEmpty()) {
                                    Text(
                                        "Aucun numéro lu dans ce groupe — saisis-le à la main.",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(vertical = 10.dp),
                                    )
                                }
                                candidates.forEach { (cand, n) ->
                                    val inBase = remember(cand) {
                                        runCatching { com.ric.scantoutv5.wo.FichesMachines.findBySn(context, cand) }
                                            .getOrNull() != null
                                    }
                                    val selected = cand == ficheSn
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                                else MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            SnLinkStore.link(context, group.id, cand, auto = false)
                                            snRev++
                                            snPicker = false
                                        },
                                    ) {
                                        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                            Text(
                                                cand, style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                            Text(
                                                (if (n > 0) "$n page(s) · " else "nom du groupe · ") +
                                                    if (inBase) "en base"
                                                    else if (!machineTable) "hors base"
                                                    else "absent de la base",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (inBase) Couleur.success else Couleur.warning,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = snManual,
                                    onValueChange = { snManual = it },
                                    singleLine = true,
                                    label = { Text("Saisir un numéro") },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                TextButton(
                                    enabled = snManual.isNotBlank(),
                                    onClick = {
                                        SnLinkStore.link(context, group.id, snManual.trim(), auto = false)
                                        snRev++
                                        snManual = ""
                                        snPicker = false
                                    },
                                ) { Text("Lier ce numéro") }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { snPicker = false }) { Text("Fermer") }
                        },
                    )
                }
                if (woPicker) {
                    // Changement manuel du rapport WOFR du groupe : rapports du même SN d'abord
                    // (le plus récent en tête), puis les autres — aucun n'est imposé.
                    val snRef = woLie?.sn ?: ficheSn
                    val tous = remember(woPicker, woRev) { runCatching { WoStore.load(context) }.getOrDefault(emptyList()) }
                    val tries = remember(tous, snRef) {
                        tous.sortedWith(
                            compareBy<WoRapport> { if (WoReport.memeSn(it.sn, snRef)) 0 else 1 }
                                .thenByDescending { it.date ?: "" }
                                .thenBy { it.wo }
                        )
                    }
                    AlertDialog(
                        onDismissRequest = { woPicker = false },
                        title = { Text("Rapport WOFR du groupe") },
                        text = {
                            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                                if (tries.isEmpty()) {
                                    Text(
                                        "Aucun rapport WOFR indexé — Réglages › Notes de frais › Rapports WO.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                tries.forEach { r ->
                                    val meme = WoReport.memeSn(r.sn, snRef)
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            runCatching { WoLinkStore.link(context, group.id, r.wo, auto = false) }
                                            woRev++
                                            woPicker = false
                                        },
                                    ) {
                                        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                            Text(r.wo, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                listOfNotNull(
                                                    r.date,
                                                    r.rapport?.let { "rapport $it" },
                                                    r.sn?.let { "SN $it" },
                                                    if (meme) "même SN" else null,
                                                ).joinToString(" · ").ifBlank { "date inconnue" },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (meme) Couleur.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { woPicker = false }) { Text("Fermer") }
                        },
                    )
                }
                woApercu?.let { r ->
                    WoPdfDialog(rapport = r, onDismiss = { woApercu = null })
                }
                when (val lk = lookup) {
                    is SnLookup.Result.Found -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Machine retrouvée : SN ${lk.sn} (${lk.score} indices)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Couleur.success, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            SnLinkStore.link(context, group.id, lk.sn)
                            snRev++
                            lookup = null
                        }) { Text("Lier") }
                    }
                    is SnLookup.Result.Ambiguous -> Text(
                        "Plusieurs machines correspondent : ${lk.candidates.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Couleur.warning,
                    )
                    else -> {}
                }
                if (otherTables.isNotEmpty()) {
                    Text(
                        "Ce numéro existe dans : " + otherTables.joinToString(", ") { it.label },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF64B5F6),
                    )
                }
                if (subObjects.isNotEmpty()) {
                    Text(
                        "Autres numéros lus dans ce groupe",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    subObjects.forEach { (subSn, pages) ->
                        // Trois états : le produit n'est pas en base, il y est mais sans lien vers
                        // cette machine, ou il y est déjà rattaché. Le GTIN de l'étiquette tranche,
                        // pas le numéro lu — il n'est pas la clé de cette table.
                        val qr = pages.firstOrNull()?.let { p -> ocrTexts[p] }
                        val etat = subRule?.let { r -> SubStore.status(context, r, subSn, qr, ficheSn) }
                            ?: SubStore.Status.ABSENT
                        val connu = etat == SubStore.Status.LINKED
                        val cible = subRule?.takeIf { !connu && subTableLabel != null }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(subSn, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                    Text(
                                        when {
                                            connu -> "${pages.size} page(s) · en base"
                                            etat == SubStore.Status.UNLINKED && cible != null ->
                                                "${pages.size} page(s) · en base, non liée à cette machine"
                                            cible != null -> "${pages.size} page(s) · à enregistrer"
                                            else -> "${pages.size} page(s) · hors base"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                when {
                                    // Déjà en base : rien à enregistrer, rien à cliquer.
                                    connu -> Unit
                                    // Table d'accueil définie dans le modèle : le numéro y entre,
                                    // relié à la machine du groupe. Aucun nom de table en dur ici.
                                    cible != null -> TextButton(onClick = {
                                        // L'étiquette de la sonde (QR GS1) est dans l'OCR de sa page :
                                        // c'est là que se lit le GTIN qui l'identifie. Ce que le QR ne
                                        // porte pas se cherche sur la capture juste avant / juste après.
                                        val qr = pages.firstOrNull()?.let { p -> ocrTexts[p] }
                                        val around = pages.flatMap { p ->
                                            val i = captures.indexOfFirst { it.name == p }
                                            if (i < 0) emptyList() else listOfNotNull(
                                                captures.getOrNull(i - 1)?.name,
                                                captures.getOrNull(i + 1)?.name,
                                            )
                                        }.distinct().filter { it !in pages }
                                            .mapNotNull { ocrTexts[it] }
                                        val err = SubStore.add(context, cible, subSn, qr, ficheSn, around)
                                        snRev++
                                        AppToast.post(
                                            err ?: "$subSn enregistré dans ${subTableLabel ?: cible.tableId}",
                                        )
                                    }) { Text("Enregistrer") }
                                    // Aucune règle : on ne devine pas, la ligne reste un constat.
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
                // ── Champs de la fiche ────────────────────────────────────────────────────
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Champs de la fiche", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showModel = true }) { Text("Modèle…") }
                }
                FicheFieldsSection(model = gmodel, groupId = group.id, sn = ficheSn, client = ficheClient)
                // Groupe de notes de frais : toute capture du groupe devient NDF d'office (fiche
                // auto + nom AAAA-MM-JJ_VILLE). Un sous-groupe hérite du parent (case verrouillée).
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = ndfHerite || ndfGroupe,
                        enabled = !ndfHerite,
                        onCheckedChange = { checked ->
                            ndfGroupe = checked
                            GroupsStore.setNdf(context, group.id, checked)
                            reload++
                            // La coche n'écrit que le drapeau : l'actualisation des captures déjà
                            // présentes est PROPOSÉE (jamais lancée en douce), seulement sur un
                            // groupe qui contient au moins une capture (sous-arbre compris).
                            if (checked && !ndfHerite) {
                                val appCtx = context.applicationContext
                                val gid = group.id
                                actualisationScope.launch {
                                    val n = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        val g = GroupsStore.byId(appCtx, gid) ?: return@withContext 0
                                        val dir = CapturesStore.scansDir(appCtx)
                                        val pages = (g.pages + GroupsStore.subtree(appCtx, gid).flatMap { it.second.pages }).distinct()
                                        pages.count { File(dir, it).isFile }
                                    }
                                    if (n > 0) propActualisation = n
                                }
                            }
                        },
                        modifier = Modifier.semantics { contentDescription = "Groupe NDF" },
                    )
                    Column(Modifier.weight(1f)) {
                        Text("Groupe NDF", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (ndfHerite) "Hérité du groupe parent : chaque capture devient une NDF."
                            else "Chaque capture du groupe devient une NDF (fiche auto, nom AAAA-MM-JJ_VILLE).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Groupe NDF (déclaré ou hérité, y compris déjà coché à l'ouverture) : bouton
                // d'analyse explicite pour relancer OCR date + lieu, fiche NDF et renommage des
                // noms automatiques — fonctionne quel que soit le mode Détection (y compris OFF).
                if (ndfHerite || ndfGroupe) {
                    OutlinedButton(
                        onClick = {
                            if (!analyseNdfEnCours) {
                                analyseNdfEnCours = true
                                NdfAuto.lancerActualisationGroupe(context.applicationContext, group.id) {
                                    analyseNdfEnCours = false
                                    reload++
                                }
                            }
                        },
                        enabled = !analyseNdfEnCours,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                            .semantics { contentDescription = "Analyser les captures NDF (date + lieu)" },
                    ) {
                        Text(
                            if (analyseNdfEnCours) "Analyse des captures en cours…"
                            else "Analyser les captures (date + lieu) → noms",
                        )
                    }
                }
                // ── Apparence ─────────────────────────────────────────────────────────────
                Text(
                    "Apparence",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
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
                                        val sn = SnDetect.fromText(context, text).orEmpty()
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
                // Batch OCR mutualisé : lecture + OCR + sauvegarde + renommage + typage de capture.
                // mode "onlyNew" = captures jamais analysées ; "all" = celles sans texte OCR.
                val runBatchOcr: (String) -> Unit = { mode ->
                    batchMode = mode
                    batchRunning = true
                    batchScope.launch {
                        var done = 0
                        val todo = if (mode == "onlyNew") {
                            captures.filter { OcrSelectionStore.loadText(context, it.name) == null && OcrSelectionStore.load(context, it.name).isEmpty() }
                        } else {
                            captures.filter { OcrSelectionStore.loadText(context, it.name) == null }
                        }
                        if (todo.isEmpty()) {
                            batchRunning = false
                            AppToast.post(if (mode == "all") "Toutes les captures sont déjà validées ✓" else "Rien à analyser")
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
                                        CaptureTypeStore.put(context, f.name, com.ric.scantoutv5.receipt.CaptureTypeClassifier.classer(text))
                                        AutoRename.maybeRename(context, f)
                                    }
                                }
                                done++
                            }
                        }
                        batchProgress = ""
                        batchRunning = false
                        reload++
                        AppToast.post(if (mode == "onlyNew") "OCR auto ($done nouvelle(s) capture(s))" else "OCR auto : $done capture(s) traitée(s)")
                    }
                }
                val startOnlyNewBatch: () -> Unit = { runBatchOcr("onlyNew") }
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
                        onClick = { runBatchOcr("all") }) {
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
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "$neverAnalyzed capture(s) jamais analysée(s)",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = startOnlyNewBatch) { Text("Analyser") }
                            IconButton(modifier = Modifier.size(48.dp), onClick = { bannerDismissed = true }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Ignorer", modifier = Modifier.size(18.dp))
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
                    val sn = SnDetect.fromText(context, text).orEmpty()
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
        propActualisation?.let { n ->
            AlertDialog(
                onDismissRequest = { propActualisation = null },
                title = { Text("Actualisation intelligente") },
                text = {
                    Text("Actualisation intelligente — $n capture(s) : OCR date + lieu, fiche NDF, renommage des noms auto.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        propActualisation = null
                        analyseNdfEnCours = true
                        NdfAuto.lancerActualisationGroupe(context.applicationContext, group.id) {
                            analyseNdfEnCours = false
                            reload++
                        }
                    }) { Text("Actualiser") }
                },
                dismissButton = {
                    TextButton(onClick = { propActualisation = null }) { Text("Non merci") }
                },
            )
        }
        if (showShare) {
            val sub = GroupsStore.subtree(context, group.id).map { it.second }
            val tree = listOf(group) + sub
            val files = tree.flatMap { it.pages.map { p -> File(scansDir, p) } }.filter { it.exists() }
            // Une seule cible : ce groupe. `plansFor` étend déjà la portée à ses sous-groupes ;
            // les énumérer ferait passer le partage pour un lot multi-groupes, donc un dossier
            // par groupe dans l'archive au lieu du contenu du groupe à sa racine.
            ShareFormatDialog(files, listOf(group.id)) { showShare = false }
        }
    }
}

/**
 * Champs du modèle, une ligne compacte par champ RENSEIGNÉ.
 *
 * Le SN (champ principal) est déjà affiché en haut : il n'est pas répété ici. Les champs venus
 * d'une AUTRE table (import SEF, IB…) sont résolus par la ligne qui porte le SN de la fiche —
 * sans quoi ils étaient ajoutés au modèle mais invisibles, ce qui faisait croire que « l'ajout
 * de champs ne fonctionne pas ».
 */
@Composable
private fun FicheFieldsSection(
    model: FicheModelStore.Model?,
    groupId: String,
    sn: String?,
    client: com.ric.scantoutv5.wo.FicheMachine?,
) {
    if (model == null) return
    val ctx = LocalContext.current
    var freeRev by remember(groupId) { mutableStateOf(0) }
    val free = remember(groupId, freeRev) { FicheFreeValues.of(ctx, groupId) }
    val values = remember(model, sn, client, free) {
        val hints = model.fields.mapNotNull { it.table?.takeIf { t -> t.isNotBlank() } }.distinct()
        val tables = if (hints.isEmpty()) emptyList() else SnDetect.tables(ctx)
        val rows = if (hints.isEmpty()) emptyMap() else SnDetect.rowsFor(ctx, hints)
        FicheValues.resolve(model, client, sn, tables, rows, free)
    }
    val kindOf = { src: String -> model.fields.firstOrNull { it.source == src }?.kind }
    // Les champs libres sont TOUJOURS rendus, même vides : c'est là qu'on saisit leur valeur.
    val freeFields = model.fields.filter { it.kind == FicheModelStore.KIND_FREE }
    val shown = values.filter {
        it.source != "sn" && it.text != null && kindOf(it.source) != FicheModelStore.KIND_FREE
    }
    val missing = values.count {
        it.source != "sn" && it.text == null && kindOf(it.source) != FicheModelStore.KIND_FREE
    }
    if (shown.isEmpty() && missing == 0 && freeFields.isEmpty()) return
    Surface(
        shape = MaterialTheme.shapes.small,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            shown.forEach { v ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        v.label, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(0.42f),
                    )
                    Text(
                        v.text.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(0.58f),
                    )
                }
            }
            // Champs libres : la valeur appartient au groupe, elle se saisit ici et s'enregistre
            // à la sortie du champ — sans attendre la fermeture de l'écran.
            freeFields.forEach { f ->
                var draft by remember(groupId, f.source) { mutableStateOf(free[f.source].orEmpty()) }
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        // Écrit immédiatement : le champ ne doit pas dépendre d'un « enregistrer »
                        // que personne ne verrait, ni être réinitialisé à chaque frappe.
                        FicheFreeValues.set(ctx, groupId, f.source, it)
                    },
                    label = { Text(f.label) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (missing > 0) {
                Text(
                    "$missing champ(s) du modèle sans valeur pour cette machine",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
            .clip(Rayons.Card)
            .border(
                if (selected) 3.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else Color(0x33FFFFFF),
                Rayons.Card
            )
            .clickable(onClick = onPick)
    ) {
        if (bmp != null) Image(bmp, contentDescription = f.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}
