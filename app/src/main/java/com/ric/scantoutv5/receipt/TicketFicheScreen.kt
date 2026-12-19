package com.ric.scantoutv5.receipt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ric.scantoutv5.CaptureGroup
import com.ric.scantoutv5.CaptureNotes
import com.ric.scantoutv5.CapturesStore
import com.ric.scantoutv5.ForegroundPriority
import com.ric.scantoutv5.GroupsStore
import com.ric.scantoutv5.NdfAuto
import com.ric.scantoutv5.NdfDetectStore
import com.ric.scantoutv5.OcrSelectionStore
import com.ric.scantoutv5.StatutNdf
import com.ric.scantoutv5.TicketImageZoom
import com.ric.scantoutv5.TicketsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Fiche « note de frais » d'une capture ou d'un groupe de captures.
 *
 * Ouverte depuis une capture (point d'entrée `captureName`) ou depuis un groupe (`groupId`).
 * Affiche les champs de la fiche, les **totaux calculés** ([totauxTickets]) et une section
 * **notes dynamiques** (ajout/suppression de lignes, nom facultatif = [TicketChamp]).
 *
 * - Création : la fiche est écrite **automatiquement** par la détection post-capture
 *   ([NdfAuto]) avec le statut [`StatutFiche.EN_COURS`] ; cet écran ne sert plus à confirmer.
 * - Statut : affiché par fiche (« en cours » / « dispo ») ; fermer l'écran passe les fiches
 *   affichées à [`StatutFiche.DISPO`] ([NdfAuto.marquerDispo]) — c'est le contrôle humain.
 * - Pré-remplissage : si aucune fiche n'existe encore, elle est construite depuis l'OCR déjà
 *   stocké via [ticketFromRecord] ; jamais depuis un modèle de vision.
 * - Persistance : [TicketsStore] (atomique, clé = nom de fichier de la capture).
 * - Refus : la corbeille d'une fiche la supprime ([NdfAuto.refuser]) — la détection ne la
 *   recréera plus pour cette capture.
 * - **Aucun renommage** : cette fiche ne touche jamais au nom du fichier de capture.
 */
@Composable
fun TicketFicheScreen(
    onClose: () -> Unit,
    captureName: String? = null,
    groupId: String? = null,
) {
    val context = LocalContext.current
    // Fiche ouverte = priorité utilisateur : le fond (NDF, BackgroundWork) se met en pause
    // pendant que l'utilisateur contrôle la fiche (exigence Ric 10/12).
    ForegroundPriority("fiche")
    var loaded by remember { mutableStateOf(false) }
    var fiches by remember { mutableStateOf<Map<String, TicketFiche>>(emptyMap()) }
    // Notes dynamiques : elles n'appartiennent PAS à la fiche (tickets.json) mais à la capture,
    // stockées avec son OCR ([CaptureNotes]). Deux points d'édition (cet écran et la fiche
    // capture) sur la MÊME donnée — jamais deux copies.
    var champsParCapture by remember { mutableStateOf<Map<String, List<TicketChamp>>>(emptyMap()) }
    var champsDirty by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var dirty by remember { mutableStateOf(false) }
    var rotations by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var crops by remember { mutableStateOf<Map<String, FloatArray>>(emptyMap()) }
    var groupes by remember { mutableStateOf<List<CaptureGroup>>(emptyList()) }

    val names: List<String> = remember(captureName, groupId) {
        when {
            captureName != null -> listOf(captureName)
            groupId != null -> GroupsStore.byId(context, groupId)?.pages?.toList() ?: emptyList()
            else -> emptyList()
        }
    }

    suspend fun charger() {
        val result = withContext(Dispatchers.IO) {
            // Lectures GROUPÉES : un seul parse par store, jamais une lecture par capture.
            // Avant, chaque capture de la fiche relisait et re-parsait `tickets.json`,
            // `ndf_detect.json` et `ocr_selection.json` (N × 2 parses de ~70 Ko sur le S22) :
            // c'est ce qui allongeait l'attente avant l'affichage de la fiche d'un groupe.
            val existantes = TicketsStore.load(context)
            val etats = NdfDetectStore.load(context)
            val textes = OcrSelectionStore.allTexts(context)
            // Notes stockées avec l'OCR de la capture (une seule lecture pour tout l'écran).
            val notes = OcrSelectionStore.loadAllNotes(context).toMutableMap()
            val out = LinkedHashMap<String, TicketFiche>()
            val migrees = LinkedHashMap<String, TicketFiche>()
            names.forEach { name ->
                val existing = existantes[name]
                if (existing != null) {
                    // Migration one-shot : avant cette carte, les notes dynamiques étaient un
                    // champ de la fiche (`tickets.json`). Elles sont déplacées vers le store de
                    // la capture et retirées de la fiche — une seule source de vérité ensuite.
                    if (!notes.containsKey(name) && NotesCapture.aDuContenu(existing.champs)) {
                        // N'efface la note de la fiche qu'une fois l'écriture côté capture
                        // confirmée : sinon la note serait perdue des deux côtés.
                        if (OcrSelectionStore.saveNote(context, name, existing.champs)) {
                            notes[name] = existing.champs
                        }
                    }
                    if (existing.champs.isNotEmpty() && notes.containsKey(name)) {
                        migrees[name] = existing.copy(champs = emptyList())
                        out[name] = migrees[name]!!
                    } else {
                        out[name] = existing
                    }
                    return@forEach
                }
                // Détection héritée de NDF 4 (avant la création automatique) : on l'affiche, elle
                // sera écrite en « en cours » à la première sauvegarde/fermeture.
                val proposition = etats[name]?.takeIf { it.statut == StatutNdf.PROPOSITION }?.fiche
                val texte = textes[name]
                val record = texte?.takeIf { it.isNotBlank() }?.let { ReceiptParser.parse(it) }
                if (proposition != null) {
                    out[name] = proposition
                } else if (captureName != null || (record != null && record.categorie != Categorie.A_CLASSER)) {
                    // En mode groupe, on ne garde que les captures réellement NDF ; en mode
                    // capture on affiche toujours la fiche demandée (l'entrée n'est visible que
                    // si la capture est NDF).
                    out[name] = ticketFromRecord(record)
                }
            }
            if (migrees.isNotEmpty()) TicketsStore.putAll(context, migrees)
            // Image zoomable + suggestions par date : rotation/crop effectifs de la capture et
            // groupes (avec leur éventuelle référence WO).
            val groupes = GroupsStore.load(context)
            val rots = OcrSelectionStore.loadAllRotations(context)
            val cropsEff = OcrSelectionStore.loadAllEffectiveCrops(context)
            // Réf. externe : le n° de WO rattaché au groupe de la capture préremplit le champ
            // s'il est vide (jamais d'écrasement d'une saisie).
            var autoRef = false
            out.keys.toList().forEach { nm ->
                val f = out[nm] ?: return@forEach
                if (!f.refExterne.isNullOrBlank()) return@forEach
                val g = groupes.firstOrNull { nm in it.pages && !it.refWo.isNullOrBlank() }
                if (g?.refWo != null) {
                    out[nm] = f.copy(refExterne = g.refWo)
                    autoRef = true
                }
            }
            ChargeFiche(out, out.keys.associateWith { notes[it].orEmpty() }, rots, cropsEff, groupes, autoRef)
        }
        fiches = result.fiches
        champsParCapture = result.notes
        rotations = result.rotations
        crops = result.crops
        groupes = result.groupes
        if (result.autoRef) dirty = true
        expanded = when {
            captureName != null -> captureName
            else -> result.fiches.keys.firstOrNull()
        }
        loaded = true
    }

    LaunchedEffect(names) { charger() }

    fun persist() {
        val toWrite = fiches
        TicketsStore.putAll(context, toWrite)
        // Les notes vont au store de la capture (avec l'OCR), pas dans tickets.json.
        champsDirty.forEach { name -> CaptureNotes.save(context, name, champsParCapture[name].orEmpty()) }
        champsDirty = emptySet()
        dirty = false
    }

    /**
     * Fermeture = contrôle humain : les fiches affichées passent « en cours » → « dispo » (aucune
     * écriture pour une capture qui n'a pas de fiche). Aucune création de fiche ici.
     */
    fun close() {
        // Les notes vivent hors de la fiche (store de la capture) : une note modifiée doit être
        // enregistrée même si aucun champ de fiche n'a changé.
        if ((dirty || champsDirty.isNotEmpty()) && fiches.isNotEmpty()) persist()
        names.forEach { name -> runCatching { NdfAuto.marquerDispo(context, name) } }
        onClose()
    }

    BackHandler { close() }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { close() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text("Fiche NDF", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (captureName != null) captureName else "Groupe · ${names.size} capture(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { persist() }) {
                    Icon(Icons.Default.Save, contentDescription = "Enregistrer")
                }
            }
            HorizontalDivider()

            if (!loaded) {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }
            if (fiches.isEmpty()) {
                Text("Aucune capture NDF dans ce groupe.", Modifier.padding(24.dp))
                return@Column
            }

            val totaux = totauxTickets(fiches.values)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TotauxCard(totaux)
                fiches.keys.forEach { name ->
                    val fiche = fiches.getValue(name)
                    val ouvert = expanded == name
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            Modifier.weight(1f).clickable { expanded = if (ouvert) null else name },
                        ) {
                            Text(
                                listOfNotNull(
                                    fiche.date?.toString() ?: name,
                                    fiche.lieu,
                                    fiche.type,
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                fiche.ttc?.let { String.format(Locale.FRANCE, "%.2f €", it) } ?: "montant ?",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            // Statut de la fiche : « en cours » (créée automatiquement, pas encore
                            // relue) → « dispo » (relue, prête pour la note de frais).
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
                        // Refus manuel = suppression de la fiche : elle sort de `tickets.json` et la
                        // détection ne la recréera plus (mémorisé en REFUS par NdfAuto).
                        IconButton(onClick = {
                            fiches = fiches - name
                            NdfAuto.refuser(context, name)
                            if (expanded == name) expanded = null
                        }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Supprimer la fiche (refus)",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (names.size > 1) {
                            IconButton(onClick = { expanded = if (ouvert) null else name }) {
                                Icon(
                                    if (ouvert) Icons.Default.Close else Icons.Default.Edit,
                                    contentDescription = if (ouvert) "Replier" else "Modifier",
                                )
                            }
                        }
                    }
                    if (captureName != null || ouvert) {
                        key(name) {
                            // Image du ticket, zoomable au pincement dans la fiche.
                            TicketImageZoom(
                                captureName = name,
                                rotation = rotations[name] ?: 0,
                                crop = crops[name],
                            )
                            FicheEditor(
                                fiche = fiche,
                                champs = champsParCapture[name].orEmpty(),
                                onChampsChange = { nouveaux ->
                                    champsParCapture = champsParCapture + (name to nouveaux)
                                    champsDirty = champsDirty + name
                                },
                            ) { maj ->
                                fiches = fiches + (name to maj)
                                dirty = true
                            }
                            // Suggestions par date : en bas de fiche (après les champs essentiels),
                            // uniquement les groupes du même jour qui portent une réf. WO.
                            SuggestionsJour(
                                date = fiche.date,
                                groupes = groupes,
                                nomCapture = name,
                                onAppliquerRef = { ref ->
                                    fiches = fiches + (name to fiche.copy(refExterne = ref))
                                    dirty = true
                                },
                            )
                        }
                    }
                    HorizontalDivider()
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** Résumé des totaux calculés d'un ensemble de fiches. */
@Composable
private fun TotauxCard(t: TicketTotaux) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Totaux", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            TotalLigne("Tickets", t.nb.toString())
            TotalLigne("TTC", euros(t.ttc))
            TotalLigne("TVA", euros(t.tva))
            t.tvaParTaux.forEach { (taux, montant) -> TotalLigne("TVA ${pourcent(taux)}", euros(montant)) }
            TotalLigne("Carte", euros(t.carte))
            TotalLigne("Hors carte", euros(t.horsCarte))
            if (t.sansMontant > 0) TotalLigne("Sans montant", "${t.sansMontant}")
        }
    }
}

@Composable
private fun TotalLigne(label: String, valeur: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(120.dp))
        Text(valeur, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

/** Éditeur de tous les champs d'une fiche + notes dynamiques (notes = données de la capture). */
@Composable
private fun FicheEditor(
    fiche: TicketFiche,
    champs: List<TicketChamp>,
    onChampsChange: (List<TicketChamp>) -> Unit,
    onChange: (TicketFiche) -> Unit,
) {
    // États texte locaux pour les champs numériques/dates : permettent une saisie libre sans
    // perdre les caractères intermédiaires d'une valeur encore incomplète. Initialisés une seule
    // fois par composition (l'éditeur est encadré par key(captureName)), pas re-keyés sur la
    // valeur parsée — sinon une saisie partielle (date invalide) remettrait le champ à vide.
    var dateText by remember { mutableStateOf(fiche.date?.toString() ?: "") }
    var heureText by remember { mutableStateOf(fiche.heure?.toString() ?: "") }
    var ttcText by remember { mutableStateOf(fiche.ttc?.let { fmtNombre(it) } ?: "") }
    // Lignes TVA : même patron — texte local, liste alignée un-pour-un sur fiche.tvaParTaux et
    // remplacée en bloc à chaque frappe (suppression = removeAt, donc pas de décalage de texte).
    // Le numérique est re-parsé à chaque frappe (séparateur « , » ou « . » toléré) : « 1,40 »
    // reste « 1,40 » à l'écran. Taux vide/invalide => dernière valeur valide conservée ;
    // montant vide/invalide => null.
    val tvaRows = remember {
        mutableStateListOf<TvaUiRow>().also { list ->
            fiche.tvaParTaux.forEach { l ->
                list.add(TvaUiRow(l.taux, fmtNombre(l.taux), l.montant, l.montant?.let { fmtNombre(it) } ?: ""))
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = dateText,
                onValueChange = {
                    dateText = it
                    onChange(fiche.copy(date = it.trim().takeIf { s -> s.isNotEmpty() }?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull() }))
                },
                label = { Text("Date (AAAA-MM-JJ)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = heureText,
                onValueChange = {
                    heureText = it
                    onChange(fiche.copy(heure = it.trim().takeIf { s -> s.isNotEmpty() }?.let { s -> runCatching { LocalTime.parse(s) }.getOrNull() }))
                },
                label = { Text("Heure (HH:mm)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = fiche.lieu.orEmpty(),
            onValueChange = { onChange(fiche.copy(lieu = it.takeIf { v -> v.isNotBlank() })) },
            label = { Text("Lieu") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = fiche.ville.orEmpty(),
            onValueChange = { onChange(fiche.copy(ville = it.takeIf { v -> v.isNotBlank() })) },
            label = { Text("Ville") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = fiche.type.orEmpty(),
            onValueChange = { onChange(fiche.copy(type = it.takeIf { v -> v.isNotBlank() })) },
            label = { Text("Type") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ttcText,
            onValueChange = {
                ttcText = it
                onChange(fiche.copy(ttc = parseDouble(it)))
            },
            label = { Text("Montant TTC (€)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text("Paiement", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = fiche.carte == null, onClick = { onChange(fiche.copy(carte = null)) }, label = { Text("Non renseigné") })
            FilterChip(selected = fiche.carte == true, onClick = { onChange(fiche.copy(carte = true)) }, label = { Text("Carte") })
            FilterChip(selected = fiche.carte == false, onClick = { onChange(fiche.copy(carte = false)) }, label = { Text("Espèces") })
        }

        // TVA par taux : lignes éditables (taux % + montant).
        Text("TVA par taux", style = MaterialTheme.typography.labelMedium)
        fun publierTva() {
            onChange(fiche.copy(tvaParTaux = tvaRows.map { TicketsTva(taux = it.taux, montant = it.montant) }))
        }
        tvaRows.forEachIndexed { index, ligne ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = ligne.tauxText,
                    onValueChange = { v ->
                        tvaRows[index] = ligne.copy(taux = parseDouble(v) ?: ligne.taux, tauxText = v)
                        publierTva()
                    },
                    label = { Text("Taux %") }, singleLine = true, modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = ligne.montantText,
                    onValueChange = { v ->
                        tvaRows[index] = ligne.copy(montant = parseDouble(v), montantText = v)
                        publierTva()
                    },
                    label = { Text("Montant") }, singleLine = true, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    tvaRows.removeAt(index)
                    publierTva()
                }) {
                    Icon(Icons.Default.Delete, contentDescription = "Retirer la ligne TVA")
                }
            }
        }
        TextButton(onClick = {
            tvaRows.add(TvaUiRow(taux = 20.0, tauxText = "20", montant = null, montantText = ""))
            publierTva()
        }) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Ajouter une ligne TVA")
        }

        OutlinedTextField(
            value = fiche.refExterne.orEmpty(),
            onValueChange = { onChange(fiche.copy(refExterne = it.takeIf { v -> v.isNotBlank() })) },
            label = { Text("Référence externe") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = fiche.noteAnomalie.orEmpty(),
            onValueChange = { onChange(fiche.copy(noteAnomalie = it.takeIf { v -> v.isNotBlank() })) },
            label = { Text("Note d'anomalie") }, modifier = Modifier.fillMaxWidth(),
        )

        // Notes dynamiques de la capture : lignes nom facultatif + valeur libre. Stockées avec
        // l'OCR de la capture ([CaptureNotes]) : les mêmes lignes s'éditent depuis la fiche
        // capture, ce ne sont pas des copies.
        Text("Notes dynamiques", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Text(
            "Enregistrées avec la capture — visibles aussi dans la fiche capture et dans tous les exports.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        champs.forEachIndexed { index, champ ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = champ.nom.orEmpty(),
                    onValueChange = { v ->
                        onChampsChange(champs.toMutableList().also { it[index] = champ.copy(nom = v.takeIf { n -> n.isNotBlank() }) })
                    },
                    label = { Text("Nom (optionnel)") }, singleLine = true, modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = champ.valeur,
                    onValueChange = { v ->
                        onChampsChange(champs.toMutableList().also { it[index] = champ.copy(valeur = v) })
                    },
                    label = { Text("Valeur") }, singleLine = true, modifier = Modifier.weight(1.4f),
                )
                IconButton(onClick = { onChampsChange(champs.filterIndexed { i, _ -> i != index }) }) {
                    Icon(Icons.Default.Delete, contentDescription = "Retirer la ligne")
                }
            }
        }
        TextButton(onClick = { onChampsChange(champs + TicketChamp(nom = null, valeur = "")) }) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Ajouter une note")
        }
    }
}

private data class TvaUiRow(
    val taux: Double,
    val tauxText: String,
    val montant: Double?,
    val montantText: String,
)

private fun parseDouble(raw: String): Double? {
    val v = raw.trim().replace(',', '.').replace("\u00A0", "").replace(" ", "")
    if (v.isEmpty()) return null
    return v.toDoubleOrNull()?.takeIf { it.isFinite() }
}

private fun fmtNombre(x: Double): String =
    if (x == x.toLong().toDouble()) x.toLong().toString()
    else String.format(Locale.FRANCE, "%.2f", x)

/** Résultat groupé de [TicketFicheScreen] : fiches, notes dynamiques, image et groupes. */
private data class ChargeFiche(
    val fiches: Map<String, TicketFiche>,
    val notes: Map<String, List<TicketChamp>>,
    val rotations: Map<String, Int>,
    val crops: Map<String, FloatArray>,
    val groupes: List<CaptureGroup>,
    val autoRef: Boolean,
)

/**
 * Suggestions par date de la fiche NDF : les groupes qui contiennent au moins une capture à la
 * même date (le rapport WO importé est rattaché au groupe du jour). Les groupes qui portent une
 * référence WO passent devant ; un tap remplit « Référence externe ».
 */
@Composable
private fun SuggestionsJour(
    date: LocalDate?,
    groupes: List<CaptureGroup>,
    nomCapture: String?,
    onAppliquerRef: (String) -> Unit,
) {
    val context = LocalContext.current
    var cands by remember { mutableStateOf<List<SuggestionGroupe>>(emptyList()) }
    LaunchedEffect(date, groupes, nomCapture) {
        cands = if (date == null) emptyList() else withContext(Dispatchers.IO) {
            val fichesAll = TicketsStore.load(context)
            val dir = CapturesStore.scansDir(context)
            val exclu = groupes.firstOrNull { nomCapture != null && nomCapture in it.pages }?.id
            NdfSuggest.groupesDuJour(
                date = date,
                groupes = groupes.map { GroupeDate(it.id, it.name, it.refWo, it.pages) },
                dateDeCapture = { n ->
                    fichesAll[n]?.date ?: runCatching {
                        val f = File(dir, n)
                        if (f.isFile) Instant.ofEpochMilli(CapturesStore.photoTime(f))
                            .atZone(ZoneId.systemDefault()).toLocalDate() else null
                    }.getOrNull()
                },
                exclureId = exclu,
            )
        }
    }
    // Seuls les groupes porteurs d'une réf. WO sont proposés : un groupe sans rapport n'apporte
    // rien à la fiche (et sans candidat, rien ne s'affiche).
    val avecRef = cands.filter { it.refWo != null }
    if (date == null || avecRef.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Référence WO d'un groupe du $date",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
        avecRef.forEach { c ->
            val label = buildString {
                append(c.nom)
                append(" · ${c.nbCaptures} capture(s)")
                c.refWo?.let { append(" · $it") }
            }
            androidx.compose.material3.FilterChip(
                selected = false,
                onClick = { c.refWo?.let(onAppliquerRef) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

private fun euros(v: Double): String = String.format(Locale.FRANCE, "%.2f €", v)

private fun pourcent(v: Double): String = v.toString().replace('.', ',') + " %"
