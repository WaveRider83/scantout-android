package com.ric.scantoutv5.receipt

import com.ric.scantoutv5.theme.Couleur
import com.ric.scantoutv5.theme.Rayons

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ric.scantoutv5.CapturesStore
import com.ric.scantoutv5.OcrSelectionStore
import com.ric.scantoutv5.TicketsStore
import com.ric.scantoutv5.cropBitmap
import com.ric.scantoutv5.loadRotatedBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.ric.scantoutv5.AppToast
import com.ric.scantoutv5.NdfAuto
import com.ric.scantoutv5.Settings
import com.ric.scantoutv5.ShareFormatDialog
import com.ric.scantoutv5.ShareSection

/**
 * Récap NDF **in-app** (carte [NDF 9]) : Compose natif, **jamais de WebView**.
 *
 * Ordre chronologique groupé par mois (voir [RecapNdf] pour les règles : mois récent → ancien,
 * entrées croissantes dans le mois, « Sans date » en dernier). Chaque ligne montre l'image de la
 * capture **et** ses informations côte à côte (date/heure, lieu, ville, type, TTC, TVA par taux,
 * statut, notes dynamiques) ; un tap ouvre la fiche NDF de la capture.
 *
 * Totaux : un bloc global (toutes fiches) + un bloc par mois, chacun avec le détail **par taux de
 * TVA** ([TicketTotaux.tvaParTaux]). Les totaux sont ceux de [totauxTickets] — mêmes chiffres que
 * la fiche NDF et les exports.
 *
 * Source de vérité : `TicketsStore` (fiches) + `OcrSelectionStore` (notes de capture, rotations,
 * recadrages). Aucune analyse OCR n'est lancée ici, aucune fiche n'est créée ni renommée.
 *
 * L'ancien écran « Notes de frais » (classement OCR de toutes les captures) a été retiré
 * (retour Ric 21/12/2026) : ce récap est l'unique vue NDF. Les doublons de fiches sont signalés
 * par une bannière ([NdfDoublons]) et chaque titre de mois porte son bouton de partage.
 */
@Composable
fun RecapNdfScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var chargement by remember { mutableStateOf(true) }
    var entrees by remember { mutableStateOf<List<RecapEntree>>(emptyList()) }
    var rotations by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var crops by remember { mutableStateOf<Map<String, FloatArray>>(emptyMap()) }
    var reload by remember { mutableIntStateOf(0) }
    // Fiche NDF ouverte (nom de capture) / import WO / partage d'un mois / gestion des doublons.
    var ficheOuverte by remember { mutableStateOf<String?>(null) }
    var importerWo by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var moisPartage by remember { mutableStateOf<RecapMois?>(null) }
    var doublonsOuverts by remember { mutableStateOf(false) }
    var purgerEnCours by remember { mutableStateOf(false) }
    var confirmerPurge by remember { mutableStateOf(false) }
    var menuOuvert by remember { mutableStateOf(false) }
    var moisMenu by remember { mutableStateOf<String?>(null) }
    // Mois dépliés : mémorisés dans Settings.expandedGroups sous des clés « ndf:<mois> » (les
    // identifiants de groupes de l'Historique ne sont jamais touchés) ; repliés par défaut.
    var moisOuverts by remember {
        mutableStateOf(
            Settings.expandedGroups(context)
                .filter { it.startsWith("ndf:") }
                .map { it.removePrefix("ndf:") }
                .toSet()
        )
    }
    fun basculerMois(cle: String) {
        val ids = Settings.expandedGroups(context)
        val next = if (cle in moisOuverts) moisOuverts - cle else moisOuverts + cle
        moisOuverts = next
        Settings.setExpandedGroups(
            context,
            ids.filter { !it.startsWith("ndf:") }.toSet() + next.map { "ndf:$it" },
        )
    }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reload) {
        chargement = true
        val charge = withContext(Dispatchers.IO) {
            val fiches = TicketsStore.load(context)
            val notes = OcrSelectionStore.loadAllNotes(context)
            val rots = OcrSelectionStore.loadAllRotations(context)
            val cropsEff = OcrSelectionStore.loadAllEffectiveCrops(context)
            val dir = CapturesStore.scansDir(context)
            // Une fiche sans fichier capture (suppression manquante) ne doit ni s'afficher ni
            // compter dans les totaux : c'est le disque qui fait foi.
            val list = fiches.entries.mapNotNull { e ->
                if (File(dir, e.key).isFile) RecapEntree(e.key, e.value, notes[e.key].orEmpty()) else null
            }
            RecapChargee(list, rots, cropsEff)
        }
        entrees = charge.entrees
        rotations = charge.rotations
        crops = charge.crops
        chargement = false
    }

    ficheOuverte?.let { nom ->
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            TicketFicheScreen(
                captureName = nom,
                onClose = { ficheOuverte = null; reload++ },
            )
        }
        return
    }
    // Import d'un rapport WO (PDF d'intervention) : le n° alimente la réf. externe des NDF du jour.
    if (importerWo) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            com.ric.scantoutv5.WoImportScreen(initialUri = null, onClose = { importerWo = false; reload++ })
        }
        return
    }

    BackHandler { onClose() }

    if (confirmerPurge) {
        AlertDialog(
            onDismissRequest = { confirmerPurge = false },
            title = { Text("Re-analyser la bibliothèque ?") },
            text = {
                Text(
                    "Les fiches hors classifieur strict (date + montant) sont supprimées — backup tickets.json horodaté avant."
                )
            },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                    confirmerPurge = false
                    purgerEnCours = true
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { com.ric.scantoutv5.NdfPurge.reanalyser(context) }
                        purgerEnCours = false
                        AppToast.post("Nettoyage : ${res.supprimees} fiche(s) supprimée(s), ${res.conservees} conservée(s)" +
                            (res.backup?.let { " — backup $it" } ?: ""))
                        reload++
                    }
                }) { Text("Purger") }
            },
            dismissButton = { TextButton(onClick = { confirmerPurge = false }) { Text("Annuler") } },
        )
    }

    if (showShare) {
        val dirScans = CapturesStore.scansDir(context)
        val shareSections = RecapNdf.grouperParMois(entrees).map { rm ->
            val fichiers = rm.entrees.mapNotNull { e -> File(dirScans, e.nom).takeIf { it.isFile } }
            com.ric.scantoutv5.ShareSection(
                RecapNdf.libelleMois(rm.mois),
                "${rm.entrees.size} fiche(s) · ${Formats.euros(RecapNdf.totaux(rm.entrees).ttc)} TTC",
                fichiers,
            )
        }
        ShareFormatDialog(
            files = shareSections.flatMap { it.files },
            sectionsOverride = shareSections,
            onDismiss = { showShare = false },
        )
    }

    // Partage limité à un mois (bouton sur le titre du mois) : même dialogue que le partage
    // global, une seule section.
    moisPartage?.let { rm ->
        val dirScans = CapturesStore.scansDir(context)
        val fichiers = rm.entrees.mapNotNull { e -> File(dirScans, e.nom).takeIf { it.isFile } }
        ShareFormatDialog(
            files = fichiers,
            sectionsOverride = listOf(
                ShareSection(
                    RecapNdf.libelleMois(rm.mois),
                    "${rm.entrees.size} fiche(s) · ${Formats.euros(rm.totaux().ttc)} TTC",
                    fichiers,
                ),
            ),
            onDismiss = { moisPartage = null },
        )
    }

    val totaux = remember(entrees) { RecapNdf.totaux(entrees) }
    val mois = remember(entrees) { RecapNdf.grouperParMois(entrees) }
    val groupesDoublons = remember(entrees) {
        NdfDoublons.doublons(entrees.associate { it.nom to it.fiche })
    }

    if (doublonsOuverts) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            DoublonsNdfEcran(
                groupes = groupesDoublons,
                onClose = { doublonsOuverts = false },
                onResolu = { reload++ },
            )
        }
        return
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Notes de frais",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (chargement) "Chargement…" else "${totaux.nb} fiches · ${Formats.euros(totaux.ttc)} TTC",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalButton(
                    onClick = { showShare = true },
                    enabled = entrees.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(40.dp),
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Partager", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                Box {
                    IconButton(modifier = Modifier.size(48.dp), onClick = { menuOuvert = true }) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "Options du récap NDF",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    DropdownMenu(expanded = menuOuvert, onDismissRequest = { menuOuvert = false }) {
                        DropdownMenuItem(
                            text = { Text("Importer un rapport WO") },
                            leadingIcon = { Icon(Icons.Outlined.UploadFile, contentDescription = null) },
                            onClick = { menuOuvert = false; importerWo = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Re-analyser la bibliothèque") },
                            leadingIcon = {
                                if (purgerEnCours) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Outlined.CleaningServices, contentDescription = null)
                                }
                            },
                            enabled = !purgerEnCours && entrees.isNotEmpty(),
                            onClick = { menuOuvert = false; confirmerPurge = true },
                        )
                        if (groupesDoublons.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("Gérer les doublons (${groupesDoublons.sumOf { it.captures.size - 1 }})") },
                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                                onClick = { menuOuvert = false; doublonsOuverts = true },
                            )
                        }
                    }
                }
            }
            HorizontalDivider()

            if (chargement) {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }
            if (entrees.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp),
                    )
                    Text("Aucune fiche", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Capture un ticket : la fiche se crée toute seule.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }

            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "totaux-globaux") {
                    TotauxHero(totaux)
                }
                if (groupesDoublons.isNotEmpty()) {
                    item(key = "doublons") {
                        BanniereDoublons(groupesDoublons) { doublonsOuverts = true }
                    }
                }
                mois.forEach { rm ->
                    val cleMois = rm.mois?.toString() ?: "sans-date"
                    val ouvert = cleMois in moisOuverts
                    item(key = "mois-$cleMois") {
                        val tm = rm.totaux()
                        Column {
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp)
                                    .clickable { basculerMois(cleMois) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${RecapNdf.libelleMois(rm.mois)} · ${rm.entrees.size} " +
                                        (if (rm.entrees.size > 1) "fiches" else "fiche") +
                                        " · ${Formats.euros(tm.ttc)} TTC",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    if (ouvert) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = if (ouvert) "Replier ${RecapNdf.libelleMois(rm.mois)}"
                                        else "Déplier ${RecapNdf.libelleMois(rm.mois)}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Box {
                                    IconButton(modifier = Modifier.size(48.dp), onClick = { moisMenu = cleMois }) {
                                        Icon(
                                            Icons.Outlined.MoreVert,
                                            contentDescription = "Options du mois ${RecapNdf.libelleMois(rm.mois)}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = moisMenu == cleMois,
                                        onDismissRequest = { moisMenu = null },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Partager ${RecapNdf.libelleMois(rm.mois)}") },
                                            leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                                            onClick = { moisMenu = null; moisPartage = rm },
                                        )
                                    }
                                }
                            }
                            if (ouvert) {
                                val htMois = tm.ttc - tm.tva
                                Text(
                                    "HT ${Formats.euros(htMois)} · TVA ${Formats.euros(tm.tva)} · " +
                                        "Carte ${Formats.euros(tm.carte)} · Hors carte ${Formats.euros(tm.horsCarte)}" +
                                        (if (tm.sansMontant > 0) " · ${tm.sansMontant} sans montant" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 16.dp, end = 12.dp, bottom = 4.dp),
                                )
                            }
                        }
                    }
                    if (ouvert) {
                        items(rm.entrees, key = { it.nom }) { e ->
                            LigneRecap(
                                entree = e,
                                rotation = rotations[e.nom] ?: 0,
                                crop = crops[e.nom],
                                onOpen = { ficheOuverte = e.nom },
                            )
                            HorizontalDivider(Modifier.padding(start = 78.dp, end = 12.dp))
                        }
                    }
                }
                item(key = "bas") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/** Résultat du chargement hors thread principal (évite une lecture disque par ligne). */
private data class RecapChargee(
    val entrees: List<RecapEntree>,
    val rotations: Map<String, Int>,
    val crops: Map<String, FloatArray>,
)

/** Une fiche du récap : vignette 56 dp, 2 lignes (Lieu · Type / date · montant), chevron. */
@Composable
internal fun LigneRecap(
    entree: RecapEntree,
    rotation: Int,
    crop: FloatArray?,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val fiche = entree.fiche
    val file = remember(entree.nom) { File(CapturesStore.scansDir(context), entree.nom) }
    val notes = remember(entree.notes) { NotesCapture.lignes(entree.notes) }
    val titre = listOfNotNull(fiche.lieu ?: entree.nom, fiche.type?.takeIf { it.isNotBlank() }).joinToString(" · ")
    val sousTitre = buildString {
        append(Formats.dateHeure(fiche))
        append(" · ")
        append(fiche.ttc?.let { Formats.euros(it) } ?: "montant ?")
        if (fiche.statut == StatutFiche.EN_COURS) append(" · en cours")
    }
    val notesTexte = listOfNotNull(
        notes.joinToString(" · ").takeIf { it.isNotBlank() },
        fiche.noteAnomalie?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Vignette(context = context, file = file, rotation = rotation, crop = crop)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                titre,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                sousTitre,
                style = MaterialTheme.typography.labelSmall,
                color = if (fiche.statut == StatutFiche.EN_COURS) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // Notes dynamiques / anomalie : simple repère (le détail s'ouvre dans la fiche).
        if (notesTexte.isNotEmpty()) {
            Icon(
                Icons.Outlined.StickyNote2,
                contentDescription = "Notes : $notesTexte",
                tint = Couleur.accent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Vignette de la capture : dérivé d'affichage, orientation EXIF, rotation mémorisée + recadrage. */
@Composable
private fun Vignette(
    context: android.content.Context,
    file: File,
    rotation: Int,
    crop: FloatArray?,
) {
    val bmp by produceState<android.graphics.Bitmap?>(initialValue = null, file.name) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val b = loadRotatedBitmap(context, file, 320, rotation) ?: return@runCatching null
                val c = cropBitmap(b, crop)
                if (c !== b) b.recycle()
                c
            }.getOrNull()
        }
    }
    Box(
        Modifier.size(width = 56.dp, height = 56.dp)
            .clip(Rayons.Small)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        bmp?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Carte Totaux héro : TTC en headlineSmall, ligne secondaire HT · TVA, paiement derrière « Détail ». */
@Composable
internal fun TotauxHero(t: TicketTotaux) {
    var detail by remember { mutableStateOf(false) }
    val ht = t.ttc - t.tva
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = Rayons.Card,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "TTC",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        Formats.euros(t.ttc),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "HT ${Formats.euros(ht)} · TVA ${Formats.euros(t.tva)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = { detail = !detail }) {
                    Text(if (detail) "Réduire" else "Détail", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (detail) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                TotalLigne("Tickets", t.nb.toString())
                t.tvaParTaux.forEach { (taux, montant) ->
                    TotalLigne("TVA ${Formats.pourcent(taux)}", Formats.euros(montant))
                }
                TotalLigne("Carte", Formats.euros(t.carte))
                TotalLigne("Hors carte", Formats.euros(t.horsCarte))
                if (t.sansMontant > 0) TotalLigne("Sans montant", "${t.sansMontant}")
            }
        }
    }
}

@Composable
private fun TotalLigne(label: String, valeur: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(130.dp),
        )
        Text(valeur, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

// ------------------------------------------------------------------ doublons NDF

/** Bannière discrète signalant les fiches NDF en double ; un tap ouvre la gestion des doublons. */
@Composable
internal fun BanniereDoublons(groupes: List<GroupeDoublon>, onOpen: () -> Unit) {
    if (groupes.isEmpty()) return
    val n = groupes.sumOf { it.captures.size - 1 }
    Surface(
        color = Couleur.warning.copy(alpha = 0.14f),
        shape = Rayons.Card,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onOpen),
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = Couleur.warning,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (n > 1) "$n doublons possibles" else "1 doublon possible",
                style = MaterialTheme.typography.bodyMedium,
                color = Couleur.warning,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text("Voir ›", style = MaterialTheme.typography.labelMedium, color = Couleur.warning)
        }
    }
}

private enum class ActionDoublon { FUSIONNER, SUPPRIMER }

/**
 * Écran « Doublons NDF » : liste chaque groupe de fiches en double (raison, captures avec nom,
 * date·heure, lieu, TTC, réf., statut) et propose **Fusionner** (complète la fiche gardée avec
 * les champs vides des autres) ou **Supprimer les fiches en double** (ne garde qu'une fiche).
 *
 * Ce qui est écrit : la fiche conservée est mise à jour, les autres fiches sortent de
 * `tickets.json` (`.bak` automatique par [TicketsStore]) et ces captures sont marquées
 * `REFUS` ([NdfAuto.refuser]) pour qu'aucune analyse/partage ne recrée de fiche. **Aucune image
 * n'est supprimée du disque** et aucune capture n'est retirée de son groupe.
 */
@Composable
internal fun DoublonsNdfEcran(
    groupes: List<GroupeDoublon>,
    onClose: () -> Unit,
    onResolu: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pair<GroupeDoublon, ActionDoublon>?>(null) }
    BackHandler { onClose() }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text("Doublons NDF", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "${groupes.size} groupe(s) · aucune image supprimée du disque",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
            if (groupes.isEmpty()) {
                Text(
                    "Aucun doublon NDF.",
                    Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(groupes, key = { it.cle }) { g ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = Rayons.Card,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                if (g.raison == RaisonDoublon.REFERENCE) "Même référence externe"
                                else "Même date, montant et lieu",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            g.captures.forEach { (nom, f) ->
                                Column {
                                    Text(
                                        nom,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val detail = listOfNotNull(
                                        Formats.dateHeure(f),
                                        f.lieu?.takeIf { it.isNotBlank() },
                                        f.ttc?.let { Formats.euros(it) },
                                        f.refExterne?.takeIf { it.isNotBlank() }?.let { "réf. $it" },
                                        if (f.statut == StatutFiche.EN_COURS) "en cours" else "dispo",
                                    ).joinToString(" · ")
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { pending = g to ActionDoublon.FUSIONNER }) {
                                    Text("Fusionner")
                                }
                                TextButton(onClick = { pending = g to ActionDoublon.SUPPRIMER }) {
                                    Text("Supprimer les fiches en double")
                                }
                            }
                        }
                    }
                }
                item(key = "bas") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
    pending?.let { (groupe, action) ->
        ConfirmationDoublon(
            groupe = groupe,
            action = action,
            onDismiss = { pending = null },
            onConfirmer = { gardee ->
                pending = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val autres = groupe.captures.filter { it.first != gardee }.map { it.second }
                            if (action == ActionDoublon.FUSIONNER) {
                                val actuelle = TicketsStore.load(context)
                                val base = actuelle[gardee] ?: groupe.captures.first { it.first == gardee }.second
                                TicketsStore.put(context, gardee, NdfDoublons.fusionner(base, autres))
                            }
                            // Capture conservée, image intacte ; les autres captures sont refusées :
                            // leur fiche sort de `tickets.json` et la détection ne la recrée plus.
                            groupe.captures.filter { it.first != gardee }.forEach { (nom, _) ->
                                NdfAuto.refuser(context, nom)
                            }
                            true
                        }.getOrDefault(false)
                    }
                    AppToast.post(if (ok) "Doublon résolu" else "Échec — doublon non résolu")
                    onResolu()
                }
            },
        )
    }
}

@Composable
private fun ConfirmationDoublon(
    groupe: GroupeDoublon,
    action: ActionDoublon,
    onDismiss: () -> Unit,
    onConfirmer: (String) -> Unit,
) {
    var gardee by remember(groupe.cle) { mutableStateOf(groupe.captures.first().first) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (action == ActionDoublon.FUSIONNER) "Fusionner les fiches ?"
                else "Supprimer les fiches en double ?"
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (action == ActionDoublon.FUSIONNER)
                        "La fiche conservée est complétée par les champs vides des autres ; elle garde son statut et ses notes. Les autres fiches sont supprimées."
                    else
                        "Une seule fiche est conservée ; les autres fiches sont supprimées."
                )
                Text("Fiche conservée :", style = MaterialTheme.typography.labelMedium)
                groupe.captures.forEach { (nom, f) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { gardee = nom },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = gardee == nom, onClick = { gardee = nom })
                        Column(Modifier.weight(1f)) {
                            Text(
                                nom,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${Formats.dateHeure(f)} · ${f.ttc?.let { Formats.euros(it) } ?: "montant ?"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    "Aucune image n'est supprimée du disque ; les captures en trop sont marquées refusées. Backup tickets.json (.bak) écrit avant modification.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirmer(gardee) }) {
                Text(if (action == ActionDoublon.FUSIONNER) "Fusionner" else "Supprimer")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

