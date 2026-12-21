package com.ric.scantoutv5.receipt

import com.ric.scantoutv5.theme.Rayons

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.ric.scantoutv5.AppToast
import com.ric.scantoutv5.CaptureRename
import com.ric.scantoutv5.CapturesStore
import com.ric.scantoutv5.GroupsStore
import com.ric.scantoutv5.NdfAuto
import com.ric.scantoutv5.NdfDetectStore
import com.ric.scantoutv5.OcrSelectionStore
import com.ric.scantoutv5.ShareFormatDialog
import com.ric.scantoutv5.ShareSection
import com.ric.scantoutv5.StatutNdf
import com.ric.scantoutv5.TicketsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * **Fiche NDF d'un groupe de captures** (carte [NDF 10]) — écran Compose, jamais de WebView.
 *
 * Périmètre : les captures **du groupe** ([com.ric.scantoutv5.GroupsStore.CaptureGroup.pages],
 * mêmes pages que la fiche de groupe et que les totaux) qui relèvent de la NDF
 * ([NdfGroupe.perimetre] : fiche persistée, ou OCR classé ticket, refus exclus).
 *
 * Trois blocs, tous en lecture sur les mêmes stores (`tickets.json`, `ocr_selection.json`,
 * `ndf_detect.json`) :
 * 1. **Totaux du groupe** — [totauxTickets] sur les fiches du groupe (TTC, TVA, TVA par taux,
 *    carte / hors carte, sans montant).
 * 2. **Renommage en lot, PROPOSÉ** — une proposition `AAAA-MM-JJ_LIEU` par capture, calculée par
 *    [NdfGroupe.propositions] + [NdfName]. Rien n'est renommé automatiquement : chaque capture se
 *    coche, le bouton n'agit que sur la sélection, après confirmation. L'application passe par
 *    [CaptureRename.rename] (point unique : fichier, dérivé `scans_opt`, `groups.json`,
 *    `tickets.json`, `ocr_selection.json`, index) — la fiche NDF, les notes et le recadrage
 *    suivent le fichier.
 * 3. **Récap groupé** — les mêmes entrées que le récap global ([RecapNdf.grouperParMois] : mois
 *    récent → ancien, entrées chronologiques, « Sans date » en dernier) + totaux par mois. Un tap
 *    ouvre la fiche NDF de la capture.
 *
 * Le crayon de l'en-tête ouvre l'éditeur des fiches du groupe ([TicketFicheScreen] en mode
 * `groupId`) : c'est là que s'éditent/changent de statut **toutes** les fiches d'un coup.
 *
 * **Actualisation intelligente** : quand le groupe est NDF, l'écran déclenche
 * [NdfAuto.actualiserGroupeNdf] à l'ouverture — les captures sans fiche reçoivent leur fiche
 * NDF et leur nom auto, et les noms auto hors format sont renommés, sans double traitement
 * (une capture avec fiche au format, refusée ou au nom manuel n'est jamais reprise). Cet écran
 * lui-même lit et ne propose que le renommage en lot, sur validation.
 */
@Composable
fun FicheGroupeNdfScreen(groupId: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var chargement by remember { mutableStateOf(true) }
    var chargee by remember { mutableStateOf<GroupeNdfCharge?>(null) }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reload by remember { mutableIntStateOf(0) }
    var ficheOuverte by remember { mutableStateOf<String?>(null) }
    var editeurGroupe by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf(false) }
    var analyseEnCours by remember { mutableStateOf(false) }
    var moisPartage by remember { mutableStateOf<RecapMois?>(null) }
    var moisMenu by remember { mutableStateOf<String?>(null) }
    var menuHeader by remember { mutableStateOf(false) }
    var renomOuvert by remember { mutableStateOf(false) }
    var doublonsOuverts by remember { mutableStateOf(false) }

    // Rattrapage NDF (fiche + nom des captures déjà présentes) quand le groupe est déclaré NDF.
    // [NdfAuto.revision] change dès qu'une fiche ou un nom automatisé arrive (backfill en fond) :
    // l'écran se recharge alors sans action utilisateur.
    val revisionNdf = NdfAuto.revision
    LaunchedEffect(groupId, revisionNdf) {
        val appCtx = context.applicationContext
        val ndf = withContext(Dispatchers.IO) { GroupsStore.estNdf(appCtx, groupId) }
        if (ndf) NdfAuto.actualiserGroupeNdf(appCtx, groupId)
    }

    LaunchedEffect(groupId, reload, revisionNdf) {
        chargement = true
        val resultat = withContext(Dispatchers.IO) { chargerGroupeNdf(context, groupId) }
        chargee = resultat
        // Une proposition disparue (déjà appliquée, capture supprimée) ne reste jamais sélectionnée.
        val applicables = resultat?.propositions.orEmpty().filter { it.aAppliquer }.map { it.nomActuel }.toSet()
        selection = selection.intersect(applicables)
        chargement = false
    }

    ficheOuverte?.let { nom ->
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            TicketFicheScreen(captureName = nom, onClose = { ficheOuverte = null; reload++ })
        }
        return
    }
    if (editeurGroupe) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            TicketFicheScreen(groupId = groupId, onClose = { editeurGroupe = false; reload++ })
        }
        return
    }

    BackHandler { onClose() }

    val data = chargee
    val totaux = remember(data) { totauxTickets(data?.entrees?.map { it.fiche }.orEmpty()) }
    val mois = remember(data) { RecapNdf.grouperParMois(data?.entrees.orEmpty()) }
    val applicables = remember(data) { data?.propositions?.filter { it.aAppliquer }.orEmpty() }
    val nonProposables = remember(data) { data?.propositions?.count { it.nomPropose == null } ?: 0 }
    val groupesDoublons = remember(data) {
        NdfDoublons.doublons(data?.entrees?.associate { it.nom to it.fiche }.orEmpty())
    }

    if (doublonsOuverts) {
        DoublonsNdfEcran(
            groupes = groupesDoublons,
            onClose = { doublonsOuverts = false },
            onResolu = { reload++ },
        )
        return
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // En-tête : retour, titre + N fiches · TTC, Analyser (tonal primaire), ⋮ (modifier les fiches).
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        data?.nomGroupe?.takeIf { it.isNotBlank() }?.let { "NDF · $it" } ?: "Fiche NDF",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (data != null) {
                        Text(
                            "${totaux.nb} fiches · ${Formats.euros(totaux.ttc)} TTC",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (data?.estNdf == true) {
                    FilledTonalButton(
                        onClick = {
                            if (!analyseEnCours) {
                                analyseEnCours = true
                                NdfAuto.lancerActualisationGroupe(context.applicationContext, groupId) {
                                    analyseEnCours = false
                                    reload++
                                }
                            }
                        },
                        enabled = !analyseEnCours,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(40.dp),
                    ) {
                        if (analyseEnCours) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Analyser", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
                if (data != null) {
                    Box {
                        IconButton(modifier = Modifier.size(48.dp), onClick = { menuHeader = true }) {
                            Icon(
                                Icons.Outlined.MoreVert,
                                contentDescription = "Options de la fiche de groupe",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        DropdownMenu(expanded = menuHeader, onDismissRequest = { menuHeader = false }) {
                            DropdownMenuItem(
                                text = { Text("Modifier les fiches du groupe") },
                                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                onClick = { menuHeader = false; editeurGroupe = true },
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
            if (data == null) {
                Text(
                    "Groupe introuvable.",
                    Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            if (data.entrees.isEmpty() && data.propositions.isEmpty()) {
                Text(
                    "Aucun ticket dans ce groupe.",
                    Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "totaux-groupe") {
                    TotauxGroupeLigne(totaux)
                }

                if (groupesDoublons.isNotEmpty()) {
                    item(key = "grp-doublons") {
                        BanniereDoublons(groupesDoublons) { doublonsOuverts = true }
                    }
                }

                if (applicables.isNotEmpty()) {
                    // Bannière actionnable 1 ligne : N noms proposés · Tout cocher · Appliquer.
                    // La liste des propositions ne s'affiche que dépliée.
                    item(key = "lot-banniere") {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = Rayons.Card,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Row(
                                Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    Modifier.weight(1f).heightIn(min = 40.dp).clickable { renomOuvert = !renomOuvert }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        if (applicables.size > 1) "${applicables.size} noms proposés" else "1 nom proposé",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        if (renomOuvert) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        contentDescription = if (renomOuvert) "Replier les noms proposés" else "Déplier les noms proposés",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    onClick = {
                                        selection = if (selection.size == applicables.size) emptySet()
                                        else applicables.map { it.nomActuel }.toSet()
                                    },
                                ) {
                                    Text(
                                        if (selection.size == applicables.size && applicables.isNotEmpty()) "Tout décocher" else "Tout cocher",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                }
                                Button(
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp),
                                    onClick = { confirmation = true },
                                    enabled = selection.isNotEmpty(),
                                ) {
                                    Text("Appliquer (${selection.size})", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                    }
                    if (renomOuvert) {
                        if (nonProposables > 0) {
                            item(key = "lot-nonprop") {
                                Text(
                                    "$nonProposables à renommer à la main",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                                )
                            }
                        }
                        items(applicables, key = { "prop-${it.nomActuel}" }) { p ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        selection = if (p.nomActuel in selection) selection - p.nomActuel
                                        else selection + p.nomActuel
                                    }
                                    .padding(horizontal = 12.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = p.nomActuel in selection,
                                    onCheckedChange = {
                                        selection = if (p.nomActuel in selection) selection - p.nomActuel
                                        else selection + p.nomActuel
                                    },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        p.nomActuel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        p.nomPropose.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                if (data.entrees.isNotEmpty()) {
                    mois.forEach { rm ->
                        item(key = "grp-mois-${rm.mois ?: "sans-date"}") {
                            val tm = remember(rm) { rm.totaux() }
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${RecapNdf.libelleMois(rm.mois)} · ${rm.entrees.size} " +
                                        (if (rm.entrees.size > 1) "fiches" else "fiche") +
                                        " · ${Formats.euros(tm.ttc)} TTC",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Box {
                                    IconButton(modifier = Modifier.size(48.dp), onClick = { moisMenu = rm.mois?.toString() ?: "sans-date" }) {
                                        Icon(
                                            Icons.Outlined.MoreVert,
                                            contentDescription = "Options du mois ${RecapNdf.libelleMois(rm.mois)}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = moisMenu == (rm.mois?.toString() ?: "sans-date"),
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
                        }
                        items(rm.entrees, key = { "grp-${it.nom}" }) { e ->
                            LigneRecap(
                                entree = e,
                                rotation = data.rotations[e.nom] ?: 0,
                                crop = data.crops[e.nom],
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

    // Partage limité à un mois du récap du groupe : une seule section « <groupe> — <mois> ».
    moisPartage?.let { rm ->
        val dirScans = CapturesStore.scansDir(context)
        val fichiers = rm.entrees.mapNotNull { e -> File(dirScans, e.nom).takeIf { it.isFile } }
        val groupeNom = data?.nomGroupe?.takeIf { it.isNotBlank() }
        val titreSection = listOfNotNull(groupeNom, RecapNdf.libelleMois(rm.mois)).joinToString(" — ")
        ShareFormatDialog(
            files = fichiers,
            sectionsOverride = listOf(
                ShareSection(
                    titreSection,
                    "${rm.entrees.size} fiche(s) · ${Formats.euros(rm.totaux().ttc)} TTC",
                    fichiers,
                ),
            ),
            onDismiss = { moisPartage = null },
        )
    }

    if (confirmation) {
        val cible = applicables.filter { it.nomActuel in selection }
        AlertDialog(
            onDismissRequest = { confirmation = false },
            title = { Text("Renommer ${cible.size} capture(s) ?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Les noms proposés seront appliqués tels qu'affichés. La fiche NDF, les notes, le recadrage et les groupes suivent le fichier renommé.")
                    cible.take(8).forEach { p ->
                        Text(
                            "• ${p.nomActuel} → ${p.nomPropose}",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (cible.size > 8) {
                        Text("… et ${cible.size - 8} autre(s)", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = false
                    scope.launch {
                        var ok = 0
                        withContext(Dispatchers.IO) {
                            val dir = CapturesStore.scansDir(context)
                            cible.forEach { p ->
                                val nom = p.nomPropose ?: return@forEach
                                if (CaptureRename.rename(context, File(dir, p.nomActuel), nom) != null) ok++
                            }
                        }
                        selection = emptySet()
                        reload++
                        AppToast.post(
                            if (ok == cible.size) "$ok capture(s) renommée(s)"
                            else "$ok/${cible.size} renommée(s) — nom inchangé ou fichier verrouillé",
                        )
                    }
                }) { Text("Renommer") }
            },
            dismissButton = { TextButton(onClick = { confirmation = false }) { Text("Annuler") } },
        )
    }
}

/** État chargé en une passe (hors thread principal) : aucune lecture par ligne à l'affichage. */
private data class GroupeNdfCharge(
    val nomGroupe: String,
    val entrees: List<RecapEntree>,
    val rotations: Map<String, Int>,
    val crops: Map<String, FloatArray>,
    val propositions: List<NomPropose>,
    val estNdf: Boolean = false,
)

private fun chargerGroupeNdf(context: android.content.Context, groupId: String): GroupeNdfCharge? {
    val group = GroupsStore.byId(context, groupId) ?: return null
    val groupeNdf = GroupsStore.estNdf(context, groupId)
    val dir = CapturesStore.scansDir(context)
    val fichiers = group.pages
        .map { File(dir, it) }
        .filter { it.isFile }
        .sortedBy { runCatching { CapturesStore.photoTime(it) }.getOrDefault(Long.MAX_VALUE) }
    // Lectures GROUPÉES : un parse par store pour tout le groupe.
    val fiches = TicketsStore.load(context)
    val textes = OcrSelectionStore.allTexts(context)
    val notes = OcrSelectionStore.loadAllNotes(context)
    val refuses = NdfDetectStore.load(context)
        .filterValues { it.statut == StatutNdf.REFUS }
        .keys
    val noms = NdfGroupe.perimetre(fichiers.map { it.name }, fiches, textes, refuses, groupeNdf)
    val entrees = noms.mapNotNull { nom ->
        val fiche = fiches[nom]
            ?: textes[nom]?.takeIf { it.isNotBlank() }?.let { ticketFromRecord(ReceiptParser.parse(it)) }
            ?: return@mapNotNull null
        RecapEntree(nom, fiche, notes[nom].orEmpty())
    }
    val parNom = fichiers.associateBy { it.name }
    val nomsPris = (dir.list()?.toSet().orEmpty() + group.pages)
    val propositions = NdfGroupe.propositions(
        captures = noms.map { nom ->
            val datePhoto = parNom[nom]?.let { f ->
                runCatching {
                    Instant.ofEpochMilli(CapturesStore.photoTime(f)).atZone(ZoneId.systemDefault()).toLocalDate()
                }.getOrNull()
            }
            CaptureNdfGroupe(nom, textes[nom], datePhoto, fiches[nom]?.ville)
        },
        nomsPris = nomsPris,
    )
    // Rotations / recadrages : une seule passe par store, limitée aux captures réellement
    // affichées (les propositions n'en dépendent pas).
    val aAfficher = entrees.map { it.nom }.toSet()
    val rotations = if (aAfficher.isEmpty()) emptyMap()
        else OcrSelectionStore.loadAllRotations(context).filterKeys { it in aAfficher }
    val crops = if (aAfficher.isEmpty()) emptyMap()
        else OcrSelectionStore.loadAllEffectiveCrops(context).filterKeys { it in aAfficher }
    return GroupeNdfCharge(
        nomGroupe = group.name,
        entrees = entrees,
        rotations = rotations,
        crops = crops,
        propositions = propositions,
        estNdf = groupeNdf,
    )
}

/** Totaux du groupe sur 1 ligne compacte sous le titre (plus une carte). */
@Composable
private fun TotauxGroupeLigne(t: TicketTotaux) {
    val detail = buildString {
        append("TTC ").append(Formats.euros(t.ttc))
        append(" · TVA ").append(Formats.euros(t.tva))
        t.tvaParTaux.forEach { (taux, montant) ->
            append(" (").append(Formats.pourcent(taux)).append(' ').append(Formats.euros(montant)).append(')')
        }
        append(" · Carte ").append(Formats.euros(t.carte))
        append(" · Hors carte ").append(Formats.euros(t.horsCarte))
        if (t.sansMontant > 0) append(" · ").append(t.sansMontant).append(" sans montant")
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(
            detail,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}
