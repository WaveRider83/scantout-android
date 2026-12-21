package com.ric.scantoutv5.receipt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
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
import java.util.Locale
import com.ric.scantoutv5.AppToast
import com.ric.scantoutv5.NdfAuto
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
                    "Les fiches NDF qui ne correspondent plus au classifieur strict (date + montant) seront supprimées. " +
                        "Un backup tickets.json horodaté est écrit avant toute suppression. Le type de capture (photo / étiquette / ticket / document) est recalculé pour toutes les captures OCR."
                )
            },
            confirmButton = {
                TextButton(onClick = {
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
                "${rm.entrees.size} fiche(s) · ${euros(RecapNdf.totaux(rm.entrees).ttc)} TTC",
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
                    "${rm.entrees.size} fiche(s) · ${euros(rm.totaux().ttc)} TTC",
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
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text("Récap notes de frais", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (chargement) "Chargement…" else "${totaux.nb} fiche(s) · ${euros(totaux.ttc)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { importerWo = true }) {
                    Icon(Icons.Default.UploadFile, contentDescription = "Importer un rapport WO (PDF)")
                }
                IconButton(onClick = { confirmerPurge = true }, enabled = !purgerEnCours && entrees.isNotEmpty()) {
                    if (purgerEnCours) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Re-analyser la bibliothèque (purger les fausses fiches)")
                    }
                }
                IconButton(onClick = { showShare = true }, enabled = entrees.isNotEmpty()) {
                    Icon(Icons.Default.Share, contentDescription = "Partager le récap (format au choix)")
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
                Text(
                    "Aucune fiche NDF. Les fiches sont créées automatiquement après capture (mode Notes de frais).",
                    Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            LazyColumn(Modifier.fillMaxSize()) {
                if (groupesDoublons.isNotEmpty()) {
                    item(key = "doublons") {
                        BanniereDoublons(groupesDoublons) { doublonsOuverts = true }
                    }
                }
                item(key = "totaux-globaux") {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        TotauxCard(titre = "Total du récap", t = totaux, detailPaiement = true)
                    }
                }
                mois.forEach { rm ->
                    item(key = "mois-${rm.mois ?: "sans-date"}") {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                RecapNdf.libelleMois(rm.mois),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${rm.entrees.size} fiche(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            IconButton(
                                onClick = { moisPartage = rm },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    Icons.Default.Share,
                                    contentDescription = "Partager ${RecapNdf.libelleMois(rm.mois)}",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        TotauxCard(titre = "Totaux du mois", t = rm.totaux(), detailPaiement = false)
                    }
                    items(rm.entrees, key = { it.nom }) { e ->
                        LigneRecap(
                            entree = e,
                            rotation = rotations[e.nom] ?: 0,
                            crop = crops[e.nom],
                            onOpen = { ficheOuverte = e.nom },
                        )
                        HorizontalDivider(Modifier.padding(start = 108.dp, end = 12.dp))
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

/** Une fiche du récap : vignette à gauche, informations à droite. */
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

    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Vignette(context = context, file = file, rotation = rotation, crop = crop)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    dateHeure(fiche),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (fiche.statut == StatutFiche.EN_COURS) "en cours" else "dispo",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (fiche.statut == StatutFiche.EN_COURS) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
            Text(
                fiche.lieu ?: entree.nom,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sousTitre = listOfNotNull(fiche.ville, fiche.type).filter { it.isNotBlank() }.joinToString(" · ")
            if (sousTitre.isNotEmpty()) {
                Text(
                    sousTitre,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                fiche.ttc?.let { euros(it) } ?: "montant ?",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (fiche.tvaParTaux.isNotEmpty()) {
                Text(
                    fiche.tvaParTaux.joinToString(" · ") { "TVA ${pourcent(it.taux)} : ${euros(it.montant)}" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Notes dynamiques de la capture (mêmes données que la fiche et les exports).
            if (notes.isNotEmpty()) {
                Text(
                    notes.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            fiche.noteAnomalie?.takeIf { it.isNotBlank() }?.let {
                Text(
                    "⚠ $it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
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
        Modifier.size(width = 86.dp, height = 112.dp)
            .clip(RoundedCornerShape(6.dp))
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

/** Bloc de totaux : TTC, TVA, **détail par taux de TVA**, et (option) carte / hors carte. */
@Composable
internal fun TotauxCard(titre: String, t: TicketTotaux, detailPaiement: Boolean) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titre, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            TotalLigne("Tickets", t.nb.toString())
            TotalLigne("TTC", euros(t.ttc))
            TotalLigne("TVA", euros(t.tva))
            t.tvaParTaux.forEach { (taux, montant) -> TotalLigne("TVA ${pourcent(taux)}", euros(montant)) }
            if (detailPaiement) {
                TotalLigne("Carte", euros(t.carte))
                TotalLigne("Hors carte", euros(t.horsCarte))
            }
            if (t.sansMontant > 0) TotalLigne("Sans montant", "${t.sansMontant}")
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

private fun dateHeure(fiche: TicketFiche): String {
    val date = fiche.date?.let { String.format(Locale.FRANCE, "%02d/%02d/%04d", it.dayOfMonth, it.monthValue, it.year) }
        ?: "date ?"
    val heure = fiche.heure?.let { String.format(Locale.FRANCE, "%02d:%02d", it.hour, it.minute) }
    return if (heure != null) "$date · $heure" else date
}

private fun euros(v: Double?): String = v?.let { String.format(Locale.FRANCE, "%.2f €", it) } ?: "—"

private fun pourcent(v: Double): String =
    (if (v == v.toLong().toDouble()) v.toLong().toString() else String.format(Locale.FRANCE, "%.1f", v)) + " %"

// ------------------------------------------------------------------ doublons NDF

/** Bannière discrète signalant les fiches NDF en double ; un tap ouvre la gestion des doublons. */
@Composable
internal fun BanniereDoublons(groupes: List<GroupeDoublon>, onOpen: () -> Unit) {
    if (groupes.isEmpty()) return
    val n = groupes.sumOf { it.captures.size - 1 }
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onOpen),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "$n doublon(s) NDF",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    "Même date · montant · lieu ou même référence — toucher pour fusionner ou supprimer.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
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
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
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
                        shape = RoundedCornerShape(10.dp),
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
                                        dateHeure(f),
                                        f.lieu?.takeIf { it.isNotBlank() },
                                        f.ttc?.let { euros(it) },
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
                                "${dateHeure(f)} · ${f.ttc?.let { euros(it) } ?: "montant ?"}",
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

