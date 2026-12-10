package com.ric.scantoutv5.receipt

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ric.scantoutv5.CapturesStore
import com.ric.scantoutv5.OcrEngine
import com.ric.scantoutv5.OcrSelectionStore
import com.ric.scantoutv5.TicketsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Écran « Notes de frais » : liste des captures, classées par [ReceiptParser] à partir du texte
 * OCR déjà stocké (`ocr_selection.json`). Aucun modèle ajouté : on relit l'OCR existant, et si une
 * capture n'en a pas encore, le bouton « Analyser » lance le même [OcrEngine] que le reste de l'app.
 *
 * Le parseur est du Kotlin pur ; cet écran est la seule pièce Android du package `receipt`.
 */
@Composable
fun ReceiptScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lignes by remember { mutableStateOf<List<LigneNdf>>(emptyList()) }
    var chargement by remember { mutableStateOf(true) }
    var analyseEnCours by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<LigneNdf?>(null) }

    suspend fun charger(f: File, fiche: TicketFiche?): LigneNdf {
        val texte = OcrSelectionStore.textOf(context, f.name)?.takeIf { it.isNotBlank() }
        return LigneNdf(f, f.name, texte?.let { ReceiptParser.parse(it) }, texte, fiche)
    }

    LaunchedEffect(Unit) {
        // Une seule lecture de `tickets.json` pour tout l'écran (jamais une lecture par ligne) :
        // chaque ligne affiche le statut de sa fiche NDF (« en cours » / « dispo »).
        val paires = withContext(Dispatchers.IO) {
            CapturesStore.list(context).sortedByDescending { CapturesStore.photoTime(it) } to TicketsStore.load(context)
        }
        val (fichiers, fiches) = paires
        lignes = fichiers.map { f -> withContext(Dispatchers.Default) { charger(f, fiches[f.name]) } }
        chargement = false
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text("Notes de frais", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "Classement automatique des captures (OCR local, sans modèle)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()

            if (chargement) {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }
            if (lignes.isEmpty()) {
                Text("Aucune capture.", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }

            LazyColumn(Modifier.fillMaxSize()) {
                items(lignes, key = { it.nom }) { ligne ->
                    LigneRow(
                        ligne = ligne,
                        analyseEnCours = analyseEnCours == ligne.nom,
                        onClick = { detail = ligne },
                        onAnalyser = {
                            analyseEnCours = ligne.nom
                            scope.launch {
                                val maj = withContext(Dispatchers.IO) { ocrEtParse(context, ligne.fichier, ligne.fiche) }
                                analyseEnCours = null
                                if (maj != null) {
                                    lignes = lignes.map { if (it.nom == maj.nom) maj else it }
                                    detail = maj
                                }
                            }
                        },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    detail?.let { ligne ->
        DetailDialog(
            ligne = ligne,
            onClose = { detail = null },
            onCorrectionMontant = { correction ->
                val record = ligne.record ?: return@DetailDialog
                val maj = ligne.copy(record = record.copy(montantTtc = correction))
                lignes = lignes.map { if (it.nom == maj.nom) maj else it }
                detail = maj
            },
        )
    }
}

/** Une capture + son résultat de parsing (`null` = pas encore d'OCR) + sa fiche NDF éventuelle. */
private data class LigneNdf(
    val fichier: File,
    val nom: String,
    val record: ReceiptRecord?,
    val texte: String?,
    val fiche: TicketFiche?,
)

/** OCR à la volée (même moteur que le reste de l'app), puis parse. Retourne null si illisible. */
private suspend fun ocrEtParse(context: android.content.Context, f: File, fiche: TicketFiche?): LigneNdf? {
    val bmp = withContext(Dispatchers.IO) { bitmapRedresse(context, f) } ?: return null
    val zones = OcrEngine.recognize(bmp, withBarcodes = false)
    val texte = zones.joinToString("\n") { it.text }.trim()
    if (texte.isBlank()) return null
    OcrSelectionStore.saveText(context, f.name, texte)
    return LigneNdf(f, f.name, ReceiptParser.parse(texte), texte, fiche)
}

private fun bitmapRedresse(context: android.content.Context, f: File): android.graphics.Bitmap? {
    val bmp = CapturesStore.decodeBitmap(f, 1600) ?: return null
    val deg = ((OcrSelectionStore.loadRotation(context, f.name) % 360) + 360) % 360
    if (deg == 0) return bmp
    val matrix = android.graphics.Matrix().apply { postRotate(deg.toFloat()) }
    return android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        ?: bmp
}

@Composable
private fun LigneRow(
    ligne: LigneNdf,
    analyseEnCours: Boolean,
    onClick: () -> Unit,
    onAnalyser: () -> Unit,
) {
    val r = ligne.record
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = r != null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (r != null) "${dateOuTiret(r)}  ${heureOuTiret(r)}  ${r.type}" else ligne.nom,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                when {
                    r == null -> "pas d'OCR enregistré"
                    else -> listOfNotNull(r.lieu ?: "lieu inconnu", r.ville, montantOuTiret(r.montantTtc))
                        .joinToString(" · ")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        // Statut de la fiche NDF de cette capture (« en cours » : créée automatiquement, pas encore
        // relue ; « dispo » : relue). Absent = aucune fiche.
        ligne.fiche?.let { f ->
            Text(
                if (f.statut == StatutFiche.EN_COURS) "NDF en cours" else "NDF dispo",
                style = MaterialTheme.typography.labelSmall,
                color = if (f.statut == StatutFiche.EN_COURS) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(6.dp))
        }
        when {
            analyseEnCours -> CircularProgressIndicator(Modifier.width(18.dp), strokeWidth = 2.dp)
            r == null -> TextButton(onClick = onAnalyser) { Text("Analyser") }
            r.confiance == Confiance.A_VERIFIER -> Text(
                "à vérifier",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            else -> Text(r.categorie.name.lowercase(Locale.FRENCH), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun DetailDialog(
    ligne: LigneNdf,
    onClose: () -> Unit,
    onCorrectionMontant: (Double) -> Unit,
) {
    val r = ligne.record ?: return
    var reference by remember(ligne.nom) { mutableStateOf(r.referenceExterne.orEmpty()) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(r.lieu ?: "Ticket non classé") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Champ("Date", dateOuTiret(r) + (r.heure?.let { "  " + heureOuTiret(r) } ?: ""))
                Champ("Mois", r.mois?.toString() ?: "—")
                Champ("Type", r.type)
                Champ("Catégorie", r.categorie.name)
                r.sousType?.let { Champ("Créneau", it.name) }
                Champ("Ville", r.ville ?: "—")
                Champ("Montant TTC", montantOuTiret(r.montantTtc))
                if (r.tvaParTaux.isEmpty()) {
                    Champ("TVA", "aucun taux avec % trouvé")
                } else {
                    r.tvaParTaux.forEach { Champ("TVA " + pourcent(it.taux), montantOuTiret(it.montant)) }
                }
                Champ("Paiement", r.paiement?.name ?: "—")
                Champ("Confiance", r.confiance.name)
                Champ("Ligne d'origine", r.lieuBrut.ifBlank { "—" })

                if (r.alternativesMontant.isNotEmpty()) {
                    Text(
                        "Autres montants classés",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        r.alternativesMontant.forEach { alt ->
                            TextButton(onClick = { onCorrectionMontant(alt) }) {
                                Text(montantOuTiret(alt))
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = reference,
                    onValueChange = { reference = it },
                    label = { Text("Référence externe (manuelle)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )

                Text(
                    "Texte OCR",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Text(
                    ligne.texte.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
    )
}

@Composable
private fun Champ(label: String, valeur: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp),
        )
        Text(valeur, style = MaterialTheme.typography.bodySmall)
    }
}

private fun dateOuTiret(r: ReceiptRecord): String = r.date?.toString() ?: "date ?"
private fun heureOuTiret(r: ReceiptRecord): String = r.heure?.let { String.format(Locale.FRANCE, "%02d:%02d", it.hour, it.minute) } ?: "--:--"
private fun montantOuTiret(v: Double?): String = v?.let { String.format(Locale.FRANCE, "%.2f €", it) } ?: "—"
private fun pourcent(v: Double): String = v.toString().replace('.', ',') + " %"
