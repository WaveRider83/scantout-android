package com.ric.scantoutv5.receipt

import com.ric.scantoutv5.theme.Rayons

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ric.scantoutv5.CaptureNotes
import com.ric.scantoutv5.CapturesStore
import com.ric.scantoutv5.CopyIconButton
import com.ric.scantoutv5.ForegroundPriority
import com.ric.scantoutv5.GroupsStore
import com.ric.scantoutv5.NdfAuto
import com.ric.scantoutv5.NdfDetectStore
import com.ric.scantoutv5.OcrSelectionStore
import com.ric.scantoutv5.StatutNdf
import com.ric.scantoutv5.TicketImageZoom
import com.ric.scantoutv5.TicketsStore
import com.ric.scantoutv5.WoRapport
import com.ric.scantoutv5.WoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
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
    var menuFiche by remember { mutableStateOf(false) }
    var rotations by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var crops by remember { mutableStateOf<Map<String, FloatArray>>(emptyMap()) }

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
            // Image zoomable : rotation/crop effectifs de la capture.
            val rots = OcrSelectionStore.loadAllRotations(context)
            val cropsEff = OcrSelectionStore.loadAllEffectiveCrops(context)
            // Réf. externe : liaison seule par la date d'intervention — un rapport WOFR déposé
            // pour cette date (unique) remplit le champ s'il est vide (jamais d'écrasement).
            val rapportsWo = WoStore.load(context)
            var autoRef = false
            out.keys.toList().forEach { nm ->
                val f = out[nm] ?: return@forEach
                if (!f.refExterne.isNullOrBlank()) return@forEach
                val ref = WoStore.refUnique(rapportsWo, f.date ?: NdfAuto.datePhoto(context, nm))
                if (ref != null) {
                    out[nm] = f.copy(refExterne = ref)
                    autoRef = true
                }
            }
            ChargeFiche(out, out.keys.associateWith { notes[it].orEmpty() }, rots, cropsEff, autoRef)
        }
        fiches = result.fiches
        champsParCapture = result.notes
        rotations = result.rotations
        crops = result.crops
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

    /** Choix explicite d'un WO proposé : référence remplie ET fiche sauvegardée tout de suite. */
    fun appliquerRef(name: String, wo: String) {
        val fiche = fiches[name] ?: return
        val next = fiches + (name to fiche.copy(refExterne = wo))
        fiches = next
        TicketsStore.putAll(context, next)
        champsDirty.forEach { n -> CaptureNotes.save(context, n, champsParCapture[n].orEmpty()) }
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
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { close() }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Fiche NDF",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (captureName != null) captureName else "Groupe · ${names.size} capture(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalButton(
                    onClick = { persist() },
                    enabled = dirty || champsDirty.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(40.dp),
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Enregistrer", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                if (captureName != null) {
                    Box {
                        IconButton(modifier = Modifier.size(48.dp), onClick = { menuFiche = true }) {
                            Icon(
                                Icons.Outlined.MoreVert,
                                contentDescription = "Options de la fiche NDF",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        DropdownMenu(expanded = menuFiche, onDismissRequest = { menuFiche = false }) {
                            DropdownMenuItem(
                                text = { Text("Supprimer la fiche (refus)") },
                                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                colors = MenuDefaults.itemColors(
                                    textColor = MaterialTheme.colorScheme.error,
                                    leadingIconColor = MaterialTheme.colorScheme.error,
                                ),
                                onClick = {
                                    menuFiche = false
                                    val nom = captureName
                                    fiches = fiches - nom
                                    NdfAuto.refuser(context, nom)
                                    onClose()
                                },
                            )
                        }
                    }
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
                Text(
                    "Aucun ticket dans ce groupe.",
                    Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            val totaux = totauxTickets(fiches.values)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TotauxCard(totaux)
                if (names.size > 1) {
                    // Mode groupe : une ligne par fiche (date · lieu · montant + statut), actions dans ⋮.
                    fiches.keys.forEach { name ->
                        val fiche = fiches.getValue(name)
                        val ouvert = expanded == name
                        var ligneMenu by remember(name) { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { expanded = if (ouvert) null else name }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    listOfNotNull(
                                        fiche.date?.toString() ?: name,
                                        fiche.lieu,
                                        fiche.ttc?.let { Formats.euros(it) } ?: "montant ?",
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                            Icon(
                                if (ouvert) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = if (ouvert) "Replier la fiche" else "Déplier la fiche",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Box {
                                IconButton(modifier = Modifier.size(48.dp), onClick = { ligneMenu = true }) {
                                    Icon(
                                        Icons.Outlined.MoreVert,
                                        contentDescription = "Actions sur la fiche",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                DropdownMenu(expanded = ligneMenu, onDismissRequest = { ligneMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(if (ouvert) "Replier" else "Modifier") },
                                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                        onClick = {
                                            ligneMenu = false
                                            expanded = if (ouvert) null else name
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Supprimer la fiche (refus)") },
                                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                        colors = MenuDefaults.itemColors(
                                            textColor = MaterialTheme.colorScheme.error,
                                            leadingIconColor = MaterialTheme.colorScheme.error,
                                        ),
                                        onClick = {
                                            ligneMenu = false
                                            fiches = fiches - name
                                            NdfAuto.refuser(context, name)
                                            if (expanded == name) expanded = null
                                        },
                                    )
                                }
                            }
                        }
                        if (ouvert) {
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
                                    onChoisirRef = { wo -> appliquerRef(name, wo) },
                                ) { maj ->
                                    fiches = fiches + (name to maj)
                                    dirty = true
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                } else {
                    // Mode capture : image + fiche directement (la suppression est dans l'en-tête).
                    fiches.forEach { (name, fiche) ->
                        key(name) {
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
                                onChoisirRef = { wo -> appliquerRef(name, wo) },
                            ) { maj ->
                                fiches = fiches + (name to maj)
                                dirty = true
                            }
                        }
                    }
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
        shape = Rayons.Card,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Totaux", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            TotalLigne("Tickets", t.nb.toString())
            TotalLigne("TTC", Formats.euros(t.ttc))
            TotalLigne("TVA", Formats.euros(t.tva))
            t.tvaParTaux.forEach { (taux, montant) -> TotalLigne("TVA ${pourcentFiche(taux)}", Formats.euros(montant)) }
            TotalLigne("Carte", Formats.euros(t.carte))
            TotalLigne("Hors carte", Formats.euros(t.horsCarte))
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

/** Carte de section de la fiche NDF : titre discret + contenu. */
@Composable
private fun CarteFiche(titre: String, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = Rayons.Card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                titre,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            content()
        }
    }
}

/** Éditeur des champs d'une fiche en 4 cartes : Identité, Montant, Référence WO, Notes. */
@Composable
private fun FicheEditor(
    fiche: TicketFiche,
    champs: List<TicketChamp>,
    onChampsChange: (List<TicketChamp>) -> Unit,
    onChoisirRef: (String) -> Unit = {},
    onChange: (TicketFiche) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var candidatsWo by remember { mutableStateOf<List<WoRapport>?>(null) }
    var infoWo by remember { mutableStateOf<String?>(null) }
    var tvaOuvert by remember { mutableStateOf(false) }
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
        // ── 1. Identité ────────────────────────────────────────────────────────────────
        CarteFiche("Identité") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dateText,
                    onValueChange = {
                        dateText = it
                        onChange(fiche.copy(date = it.trim().takeIf { s -> s.isNotEmpty() }?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull() }))
                    },
                    label = { Text("Date") },
                    placeholder = { Text("AAAA-MM-JJ") },
                    trailingIcon = copieSiVide(dateText, "Date"),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = heureText,
                    onValueChange = {
                        heureText = it
                        onChange(fiche.copy(heure = it.trim().takeIf { s -> s.isNotEmpty() }?.let { s -> runCatching { LocalTime.parse(s) }.getOrNull() }))
                    },
                    label = { Text("Heure") },
                    placeholder = { Text("HH:mm") },
                    trailingIcon = copieSiVide(heureText, "Heure"),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = fiche.lieu.orEmpty(),
                onValueChange = { onChange(fiche.copy(lieu = it.takeIf { v -> v.isNotBlank() })) },
                label = { Text("Lieu") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = copieSiVide(fiche.lieu.orEmpty(), "Lieu"),
            )
            OutlinedTextField(
                value = fiche.ville.orEmpty(),
                onValueChange = { onChange(fiche.copy(ville = it.takeIf { v -> v.isNotBlank() })) },
                label = { Text("Ville") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = copieSiVide(fiche.ville.orEmpty(), "Ville"),
            )
            OutlinedTextField(
                value = fiche.type.orEmpty(),
                onValueChange = { onChange(fiche.copy(type = it.takeIf { v -> v.isNotBlank() })) },
                label = { Text("Type") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = copieSiVide(fiche.type.orEmpty(), "Type"),
            )
        }

        // ── 2. Montant ─────────────────────────────────────────────────────────────────
        CarteFiche("Montant") {
            OutlinedTextField(
                value = ttcText,
                onValueChange = {
                    ttcText = it
                    onChange(fiche.copy(ttc = parseDouble(it)))
                },
                label = { Text("Montant TTC (€)") },
                trailingIcon = copieSiVide(ttcText, "Montant TTC"),
                textStyle = MaterialTheme.typography.titleMedium,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val paiement = listOf(
                "nd" to "Non renseigné",
                "carte" to "Carte",
                "especes" to "Espèces",
            )
            val selPaiement = when (fiche.carte) {
                null -> "nd"
                true -> "carte"
                false -> "especes"
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                paiement.forEachIndexed { i, (valeur, libelle) ->
                    SegmentedButton(
                        selected = selPaiement == valeur,
                        onClick = {
                            onChange(
                                fiche.copy(
                                    carte = when (valeur) {
                                        "carte" -> true
                                        "especes" -> false
                                        else -> null
                                    }
                                )
                            )
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = paiement.size),
                        icon = {},
                        label = { Text(libelle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            fun publierTva() {
                onChange(fiche.copy(tvaParTaux = tvaRows.map { TicketsTva(taux = it.taux, montant = it.montant) }))
            }
            // TVA par taux : repliable, badge = nombre de taux saisis.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { tvaOuvert = !tvaOuvert }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("TVA par taux", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (tvaRows.isNotEmpty()) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = Rayons.Pill) {
                        Text(
                            tvaRows.size.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Icon(
                    if (tvaOuvert) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (tvaOuvert) "Replier la TVA par taux" else "Déplier la TVA par taux",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (tvaOuvert) {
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
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Retirer la ligne TVA")
                        }
                    }
                }
                TextButton(onClick = {
                    tvaRows.add(TvaUiRow(taux = 20.0, tauxText = "20", montant = null, montantText = ""))
                    publierTva()
                }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Ajouter une ligne TVA")
                }
            }
        }

        // ── 3. Référence WO ───────────────────────────────────────────────────────────
        CarteFiche("Référence WO") {
            OutlinedTextField(
                value = fiche.refExterne.orEmpty(),
                onValueChange = { onChange(fiche.copy(refExterne = it.takeIf { v -> v.isNotBlank() })) },
                label = { Text("Réf. externe") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = copieSiVide(fiche.refExterne.orEmpty(), "Référence"),
            )
            val dateRef = fiche.date
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    enabled = dateRef != null,
                    onClick = {
                        infoWo = null
                        scope.launch {
                            val cands = withContext(Dispatchers.IO) {
                                runCatching { WoStore.candidats(WoStore.load(ctx), dateRef) }.getOrDefault(emptyList())
                            }
                            when {
                                cands.isEmpty() -> infoWo = "Aucun WOFR à cette date"
                                cands.size == 1 -> {
                                    onChoisirRef(cands[0].wo)
                                    Toast.makeText(ctx, "Référence liée : ${cands[0].wo}", Toast.LENGTH_SHORT).show()
                                }
                                else -> candidatsWo = cands
                            }
                        }
                    },
                ) {
                    Icon(Icons.Outlined.ManageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Lier un WO")
                }
                infoWo?.let { m ->
                    Text(
                        m,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        candidatsWo?.let { cands ->
            val rappel = listOfNotNull(
                listOfNotNull(fiche.date?.toString(), fiche.heure?.toString()).joinToString(" ").takeIf { it.isNotBlank() },
                fiche.lieu,
                fiche.ttc?.let { Formats.euros(it) },
            ).joinToString(" · ")
            AlertDialog(
                onDismissRequest = { candidatsWo = null },
                title = { Text("${cands.size} rapport(s) WO au ${fiche.date ?: "?"}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rappel.isNotBlank()) {
                            Text(rappel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                        cands.forEach { r ->
                            val ligne = listOfNotNull(
                                r.wo,
                                r.date ?: "date ?",
                                r.rapport?.let { "rapport $it" } ?: "rapport ?",
                                r.pdf,
                            ).joinToString(" · ")
                            Text(
                                ligne,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        candidatsWo = null
                                        onChoisirRef(r.wo)
                                        Toast.makeText(ctx, "Référence liée : ${r.wo}", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(vertical = 8.dp),
                            )
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { candidatsWo = null }) { Text("Annuler") } },
            )
        }

        // ── 4. Notes ───────────────────────────────────────────────────────────────────
        CarteFiche("Notes") {
            OutlinedTextField(
                value = fiche.noteAnomalie.orEmpty(),
                onValueChange = { onChange(fiche.copy(noteAnomalie = it.takeIf { v -> v.isNotBlank() })) },
                label = { Text("Note d'anomalie") }, modifier = Modifier.fillMaxWidth(),
                trailingIcon = copieSiVide(fiche.noteAnomalie.orEmpty(), "Note d'anomalie"),
            )

            // Notes dynamiques de la capture : lignes nom facultatif + valeur libre. Stockées avec
            // l'OCR de la capture ([CaptureNotes]) : les mêmes lignes s'éditent depuis la fiche
            // capture, ce ne sont pas des copies.
            Text("Notes dynamiques", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(
                "Enregistrées avec la capture, visibles dans tous les exports.",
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
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Retirer la ligne")
                    }
                }
            }
            TextButton(onClick = { onChampsChange(champs + TicketChamp(nom = null, valeur = "")) }) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Ajouter une note")
            }
        }
    }
}

/**
 * Bouton copie compact (40 dp / icône 18 dp) accroché à droite d'un champ NDF quand sa valeur est
 * non vide — discret, il ne prend pas le focus du champ et copie exactement le texte affiché
 * (date ISO `AAAA-MM-JJ`, heure `HH:mm`, texte saisi).
 */
@Composable
private fun copieSiVide(valeur: String, champ: String): (@Composable () -> Unit) {
    return {
        if (valeur.isNotBlank()) {
            CopyIconButton(text = valeur, label = "Copier $champ", buttonSize = 40.dp, iconSize = 18.dp)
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

/** Rendu historique de la fiche ticket : un décimale fixe (« 20,0 % »), à ne pas aligner sur [Formats.pourcent] sans validation Ric. */
private fun pourcentFiche(v: Double): String = v.toString().replace('.', ',') + " %"

/** Résultat groupé de [TicketFicheScreen] : fiches, notes dynamiques et image. */
private data class ChargeFiche(
    val fiches: Map<String, TicketFiche>,
    val notes: Map<String, List<TicketChamp>>,
    val rotations: Map<String, Int>,
    val crops: Map<String, FloatArray>,
    val autoRef: Boolean,
)
