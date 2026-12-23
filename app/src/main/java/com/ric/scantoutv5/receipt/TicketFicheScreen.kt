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
import androidx.compose.material.icons.outlined.PictureAsPdf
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
import com.ric.scantoutv5.WoFolderScan
import com.ric.scantoutv5.WoPdfDialog
import com.ric.scantoutv5.WoRapport
import com.ric.scantoutv5.WoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    // Index WOFR chargé à l'ouverture (rempli par charger()) : sert à afficher la ligne du
    // rapport lié et à ouvrir son PDF. Rechargé après chaque résolution (jamais rescanné ici).
    var rapportsWo by remember { mutableStateOf<List<WoRapport>>(emptyList()) }
    // Références posées AUTOMATIQUEMENT par l'app (état local, pas dans le modèle de données) :
    // elles peuvent suivre un changement de date/heure ; une référence saisie à la main ne l'est
    // pas et n'est jamais écrasée.
    var refsAuto by remember { mutableStateOf<Set<String>>(emptySet()) }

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
            // Avant de résoudre, le dossier source WOFR choisi est rafraîchi tout seul (scan
            // index seul, PDF inchangés sautés) : un rapport arrivé dans le dossier est pris
            // en compte sans passer par Réglages › Rapports WO.
            runCatching { WoFolderScan.rafraichirAuto(context) }
            val rapportsWo = WoStore.load(context)
            val autoRefs = HashSet<String>()
            out.keys.toList().forEach { nm ->
                val f = out[nm] ?: return@forEach
                if (!f.refExterne.isNullOrBlank()) return@forEach
                val ref = WoStore.choisirPourFiche(
                    rapportsWo,
                    f.date ?: NdfAuto.datePhoto(context, nm),
                    f.heure,
                )?.wo
                if (ref != null) {
                    out[nm] = f.copy(refExterne = ref)
                    autoRefs.add(nm)
                }
            }
            ChargeFiche(out, out.keys.associateWith { notes[it].orEmpty() }, rots, cropsEff, rapportsWo, autoRefs)
        }
        fiches = result.fiches
        champsParCapture = result.notes
        rotations = result.rotations
        crops = result.crops
        rapportsWo = result.rapports
        refsAuto = result.refsAuto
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
        // Choix explicite (Rechercher, Choisir, ligne) = référence MANUELLE : la résolution
        // automatique sur changement de date/heure ne doit plus l'écraser.
        refsAuto = refsAuto - name
        TicketsStore.putAll(context, next)
        champsDirty.forEach { n -> CaptureNotes.save(context, n, champsParCapture[n].orEmpty()) }
        champsDirty = emptySet()
        dirty = false
    }

    /**
     * Référence posée par la résolution AUTOMATIQUE (changement de date/heure) : remplacée dans
     * l'état local sans écriture immédiate (la fiche passera « dirty », enregistrée par le bouton
     * Enregistrer ou à la fermeture) et marquée auto pour pouvoir suivre un nouveau changement.
     * [wo] `null` = aucun rapport ne correspond à la nouvelle date/heure : la référence auto
     * précédente (qui pointerait vers une autre date) est effacée et repasse non-auto.
     */
    fun appliquerRefAuto(name: String, wo: String?) {
        val cur = fiches[name] ?: return
        if (wo == null) {
            if (cur.refExterne != null) {
                fiches = fiches + (name to cur.copy(refExterne = null))
                dirty = true
            }
            refsAuto = refsAuto - name
            return
        }
        if (cur.refExterne == wo) return
        fiches = fiches + (name to cur.copy(refExterne = wo))
        refsAuto = refsAuto + name
        dirty = true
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
                                        if (fiche.date != null) Formats.dateHeure(fiche) else name,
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
                                    rapports = rapportsWo,
                                    onRapportsChange = { rapportsWo = it },
                                    refAuto = name in refsAuto,
                                    onRefAutoChange = { auto ->
                                        refsAuto = if (auto) refsAuto + name else refsAuto - name
                                    },
                                    onRefAuto = { wo -> appliquerRefAuto(name, wo) },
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
                                rapports = rapportsWo,
                                onRapportsChange = { rapportsWo = it },
                                refAuto = name in refsAuto,
                                onRefAutoChange = { auto ->
                                    refsAuto = if (auto) refsAuto + name else refsAuto - name
                                },
                                onRefAuto = { wo -> appliquerRefAuto(name, wo) },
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
    // Index WOFR remonté dans la fiche (source unique `rapportsWo`) : l'éditeur ne garde pas de
    // copie locale, il relit donc toujours le dernier index chargé par le parent (charger()).
    rapports: List<WoRapport>,
    onRapportsChange: (List<WoRapport>) -> Unit,
    refAuto: Boolean,
    onRefAutoChange: (Boolean) -> Unit,
    onRefAuto: (String?) -> Unit,
    onChampsChange: (List<TicketChamp>) -> Unit,
    onChoisirRef: (String) -> Unit = {},
    onChange: (TicketFiche) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var infoWo by remember { mutableStateOf<String?>(null) }
    var rechercheWo by remember { mutableStateOf(false) }
    var tvaOuvert by remember { mutableStateOf(false) }
    var apercuWo by remember { mutableStateOf<WoRapport?>(null) }
    var choixWo by remember { mutableStateOf(false) }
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

    // Recherche automatique WOFR : relancée (débouncée ~400 ms) quand la DATE ou l'HEURE de la
    // fiche change (saisie dans les champs Identité ou champs re-remplis par l'OCR). Jamais à
    // l'ouverture (charger() a déjà résolu), jamais sur une référence manuelle, et SANS scan du
    // dossier WOFR (index seul) : le scan reste à l'ouverture et au bouton « Rechercher ».
    val cleDateHeure = fiche.date to fiche.heure
    var cleResolue by remember { mutableStateOf(cleDateHeure) }
    LaunchedEffect(cleDateHeure, fiche.refExterne, refAuto) {
        if (cleDateHeure == cleResolue) return@LaunchedEffect
        cleResolue = cleDateHeure
        if (!WoStore.peutEcraserRef(fiche.refExterne, refAuto)) return@LaunchedEffect
        val dateCible = fiche.date ?: return@LaunchedEffect
        val heureCible = fiche.heure
        delay(400)
        val rap = withContext(Dispatchers.IO) {
            runCatching { WoStore.load(ctx) }.getOrDefault(emptyList())
        }
        onRapportsChange(rap)
        val trouve = WoStore.choisirPourFiche(rap, dateCible, heureCible)
        if (trouve != null) {
            if (trouve.wo != fiche.refExterne) onRefAuto(trouve.wo)
        } else if (refAuto) {
            // Nouvelle date/heure sans rapport correspondant : la réf auto précédente pointe vers
            // une autre date -> effacée. Une réf manuelle (refAuto=false) n'atteint jamais ce cas.
            onRefAuto(null)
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
                onValueChange = {
                    // Saisie à la main = référence manuelle : la résolution automatique sur
                    // changement de date/heure ne l'écrasera jamais.
                    onRefAutoChange(false)
                    onChange(fiche.copy(refExterne = it.takeIf { v -> v.isNotBlank() }))
                },
                label = { Text("Réf. externe") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = copieSiVide(fiche.refExterne.orEmpty(), "Référence"),
            )
            val dateRef = fiche.date
            // Rapport de l'index dont le n° WO correspond à la référence (manuelle ou auto) :
            // absent de l'index → pas de ligne PDF, le champ reste seul.
            val rapportLie = WoStore.rapportPourRef(rapports, fiche.refExterne)
            if (rapportLie != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    // Ligne cliquable : n° WO · date · n° de rapport, ouvre l'aperçu du PDF.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).clickable { apercuWo = rapportLie }.padding(vertical = 6.dp),
                    ) {
                        Icon(
                            Icons.Outlined.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Rapport : " + listOfNotNull(
                                rapportLie.wo,
                                rapportLie.date,
                                rapportLie.rapport?.let { "n° $it" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    // Bouton explicite « Voir le PDF » (même aperçu que la ligne), description
                    // accessible « Voir le PDF <WO> ».
                    TextButton(onClick = { apercuWo = rapportLie }) {
                        Icon(
                            Icons.Outlined.PictureAsPdf,
                            contentDescription = "Voir le PDF ${rapportLie.wo}",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Voir le PDF")
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    enabled = dateRef != null && !rechercheWo,
                    onClick = {
                        infoWo = null
                        rechercheWo = true
                        val heureRef = fiche.heure
                        scope.launch {
                            // Recherche auto : le dossier WOFR est d'abord rafraîchi (index seul),
                            // puis date + heure du ticket choisissent le rapport le plus proche
                            // (même jour : heure de début la plus proche ; sinon jour le plus
                            // proche dans la fenêtre courte). 1 proposition, pas de liste.
                            val res = withContext(Dispatchers.IO) {
                                runCatching { WoFolderScan.rafraichirAuto(ctx) }
                                val rap = runCatching { WoStore.load(ctx) }.getOrDefault(emptyList())
                                rap to runCatching { WoStore.choisirPourFiche(rap, dateRef, heureRef) }.getOrNull()
                            }
                            rechercheWo = false
                            onRapportsChange(res.first)
                            val trouve = res.second
                            when {
                                trouve != null -> {
                                    onChoisirRef(trouve.wo)
                                    Toast.makeText(
                                        ctx,
                                        "Référence liée : ${trouve.wo}" +
                                            (trouve.date?.let { " (${it}${trouve.heure?.let { h -> " $h" } ?: ""})" } ?: ""),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                res.first.isEmpty() -> infoWo =
                                    "Aucun rapport WOFR indexé — Réglages › Notes de frais › Rapports WO."
                                else -> infoWo =
                                    "Aucun WOFR trouvé (ni ce jour ni à moins de ${WoStore.ECART_MAX_JOURS} jours)."
                            }
                        }
                    },
                ) {
                    Icon(Icons.Outlined.ManageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (rechercheWo) "Recherche…" else "Rechercher")
                }
                // Plusieurs rapports WOFR le même jour : choisirPourFiche propose le plus proche
                // par l'heure ; « Choisir » ouvre la liste des candidats du jour pour en prendre un autre.
                val candidatsJour = WoStore.candidats(rapports, dateRef)
                if (candidatsJour.size > 1) {
                    TextButton(onClick = { choixWo = true }) { Text("Choisir") }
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

    // Plusieurs rapports WOFR le même jour : liste des candidats du jour (n° WO · heure · n° de
    // rapport) — le choix remplace la référence (choix manuel, persisté tout de suite).
    if (choixWo) {
        val candidats = WoStore.candidats(rapports, fiche.date)
        AlertDialog(
            onDismissRequest = { choixWo = false },
            title = { Text("Rapports WOFR du ${fiche.date}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    candidats.forEach { r ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                choixWo = false
                                onChoisirRef(r.wo)
                            }.padding(vertical = 8.dp),
                        ) {
                            Icon(
                                Icons.Outlined.PictureAsPdf,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                listOfNotNull(r.wo, r.heure, r.rapport?.let { "n° $it" }).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choixWo = false }) { Text("Fermer") }
            },
        )
    }

    // Aperçu plein écran du PDF du rapport lié (même aperçu que la fiche groupe).
    apercuWo?.let { r -> WoPdfDialog(rapport = r, onDismiss = { apercuWo = null }) }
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
    val rapports: List<WoRapport>,
    val refsAuto: Set<String>,
) {
    val autoRef: Boolean get() = refsAuto.isNotEmpty()
}
