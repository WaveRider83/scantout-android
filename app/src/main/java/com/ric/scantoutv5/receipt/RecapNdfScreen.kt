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
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.Share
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
 */
@Composable
fun RecapNdfScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var chargement by remember { mutableStateOf(true) }
    var entrees by remember { mutableStateOf<List<RecapEntree>>(emptyList()) }
    var rotations by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var crops by remember { mutableStateOf<Map<String, FloatArray>>(emptyMap()) }
    var reload by remember { mutableIntStateOf(0) }
    // Fiche NDF ouverte (nom de capture) / écran de classement OCR des captures.
    var ficheOuverte by remember { mutableStateOf<String?>(null) }
    var classement by remember { mutableStateOf(false) }
    var partageEnCours by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun partagerHtml() {
        if (partageEnCours || entrees.isEmpty()) return
        partageEnCours = true
        AppToast.post("Génération du HTML…")
        scope.launch {
            val out = withContext(Dispatchers.IO) { buildRecapHtml(context, entrees, rotations, crops) }
            partageEnCours = false
            if (out == null) {
                AppToast.post("Échec de la génération HTML")
                return@launch
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", out)
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/html"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(android.content.Intent.createChooser(intent, "Partager le récap NDF"))
        }
    }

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
    // Classement OCR des captures (écran historique) : accessible depuis cet écran, même jeu de
    // données, aucun second « monde » NDF.
    if (classement) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ReceiptScreen(onClose = { classement = false; reload++ })
        }
        return
    }

    BackHandler { onClose() }

    val totaux = remember(entrees) { RecapNdf.totaux(entrees) }
    val mois = remember(entrees) { RecapNdf.grouperParMois(entrees) }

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
                IconButton(onClick = { partagerHtml() }, enabled = !partageEnCours && entrees.isNotEmpty()) {
                    Icon(Icons.Default.Share, contentDescription = "Partager le récap en HTML")
                }
                IconButton(onClick = { classement = true }) {
                    Icon(Icons.Default.RequestQuote, contentDescription = "Analyse des captures")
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


/**
 * Génère le récap NDF en HTML autonome (mêmes sections par mois, mêmes images rendues
 * [recadrage + rotation] et notes dynamiques que le partage HTML des captures), écrit dans
 * cacheDir/update/recap-ndf.html et prêt à partager via FileProvider.
 */
private fun buildRecapHtml(
    context: android.content.Context,
    entrees: List<RecapEntree>,
    rotations: Map<String, Int>,
    crops: Map<String, FloatArray>,
): File? = runCatching {
    val dirScans = CapturesStore.scansDir(context)
    fun dataUri(nom: String): String? = runCatching {
        val b = loadRotatedBitmap(context, File(dirScans, nom), 1280, rotations[nom] ?: 0) ?: return@runCatching null
        val c = cropBitmap(b, crops[nom])
        val bytes = java.io.ByteArrayOutputStream()
        c.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bytes)
        if (c !== b) c.recycle()
        b.recycle()
        "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(bytes.toByteArray())
    }.getOrNull()
    val sections = RecapNdf.grouperParMois(entrees).map { rm ->
        HtmlSection(
            titre = RecapNdf.libelleMois(rm.mois),
            notes = null,
            captures = rm.entrees.map { e ->
                HtmlCapture(
                    nom = e.nom,
                    imageDataUri = dataUri(e.nom),
                    fiche = e.fiche,
                    notes = e.notes,
                    ocr = OcrSelectionStore.textOf(context, e.nom),
                )
            },
        )
    }
    val horodatage = java.text.SimpleDateFormat("dd/MM/yyyy à HH:mm", Locale.FRANCE).format(java.util.Date())
    val html = RecapHtml.render(
        titre = "Récap notes de frais",
        sections = sections,
        genereLe = "Généré le $horodatage",
    )
    val out = File(File(context.cacheDir, "update").apply { mkdirs() }, "recap-ndf.html")
    out.writeText(html, Charsets.UTF_8)
    out
}.getOrNull()
