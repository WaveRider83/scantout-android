package com.ric.scantoutv5

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Écran « Réglages » de premier niveau (`t_58fd9e4b`).
 *
 * Il ne remplace PAS les écrans existants, il les regroupe et devient leur seule porte d'entrée
 * réglable :
 *  - **Base** et **Modèles** sont des renvois (aucune duplication d'écran) ;
 *  - **Export local** est la SEULE maison du choix du dossier d'export ([PublishFolderSection]) :
 *    il n'existe plus de picker de dossier dans la fiche WO ;
 *  - **Fichiers** affiche des mesures réelles (espace utilisé, nombre de captures et de groupes),
 *    sans aucune opération d'écriture ;
 *  - **À propos** réutilise `AboutDialog` (version + vérification de mise à jour).
 *
 * Organisation (direction « HUD ardoise ») : un champ **Rechercher un réglage** en tête filtre
 * localement les lignes sur titre + sous-titre ; 6 sections — Apparence, Caméra (Avancé replié),
 * Historique, Partage & export, Notes de frais, Données. Sous-titres sur 1 ligne.
 *
 * Aucune opération lourde n'est lancée sans action explicite : les compteurs sont lus une fois à
 * l'ouverture (lecture seule), l'export local n'a lieu que sur appui ou sur le réglage visible
 * « Synchroniser à l'ouverture » (OFF par défaut).
 *
 * Non livré ici et volontairement absent plutôt que factice :
 *  - **Profil** et **Aide** : les écrans correspondants appartiennent au cadrage `t_fc6aa92f` et
 *    n'existent pas encore. Créer ici des entrées mortes (ou des écrans concurrents) produirait
 *    exactement les « deux écrans » que Ric veut éviter : ces deux entrées seront ajoutées ici,
 *    à cet endroit, dès que `t_fc6aa92f` est livré ;
 *  - **Publication par groupe** (E5) : l'état de publication par groupe vient de `t_793b9340` et
 *    la bascule de la fiche de groupe. Tant que cet état n'existe pas, une liste par groupe
 *    afficherait des valeurs inventées. La section prendra place sous **Synchro**.
 */
@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    onOpenBase: () -> Unit,
    onOpenTemplates: () -> Unit,
) {
    val context = LocalContext.current
    var showAbout by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf<FilesStats?>(null) }
    var recherche by remember { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    // Écran des rapports WO (dossier local, scan, liste) : sa maison est Réglages → Notes de frais.
    var rapportsWo by remember { mutableStateOf(false) }
    val versionName = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?" }
            .getOrDefault("?")
    }

    // Lecture seule, une fois : aucun effet de bord, aucun envoi.
    LaunchedEffect(Unit) {
        stats = withContext(Dispatchers.IO) { computeFilesStats(context) }
    }

    if (rapportsWo) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            WoImportScreen(initialUri = null, onClose = { rapportsWo = false })
        }
        return
    }
    BackHandler { onClose() }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Réglages", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = onClose,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Fermer les réglages" },
                ) { Text("Fermer", style = MaterialTheme.typography.titleMedium) }
            }

            // Recherche locale sur titre + sous-titre : les réglages restent trouvables sans défilement.
            val q = recherche.trim()
            OutlinedTextField(
                value = recherche,
                onValueChange = { recherche = it },
                placeholder = { Text("Rechercher un réglage") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
                    .semantics { contentDescription = "Rechercher un réglage" },
            )

            var derniereSection: String? = null
            REGLAGES.forEach { def ->
                val correspond = q.isEmpty() ||
                    def.titre.contains(q, ignoreCase = true) ||
                    def.sousTitre.contains(q, ignoreCase = true)
                if (!correspond) return@forEach
                // « Avancé » : replié par défaut ; masqué pendant une recherche (ses lignes
                // apparaissent directement si elles correspondent).
                if (def.id == ReglageId.AVANCE && q.isNotEmpty()) return@forEach
                if (def.id in REGLAGES_AVANCES && q.isEmpty() && !advanced) return@forEach
                if (def.section != derniereSection) {
                    SectionTitle(def.section)
                    derniereSection = def.section
                }
                key(def.id) {
                    when (def.id) {
                        ReglageId.THEME -> {
                            var darkTheme by remember { mutableStateOf(Settings.darkTheme(context)) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = listOf("1" to "Sombre", "0" to "Clair"),
                                selected = if (darkTheme) "1" else "0",
                                onSelect = { v ->
                                    val wantDark = v == "1"
                                    if (wantDark != darkTheme) {
                                        Settings.setDarkTheme(context, wantDark)
                                        darkTheme = wantDark
                                        (context as? android.app.Activity)?.recreate()
                                    }
                                },
                            )
                        }

                        ReglageId.AFFICHAGE -> {
                            var viewMode by remember { mutableStateOf(Settings.viewMode(context)) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = listOf(
                                    "GRID" to "Vignettes",
                                    "LIST" to "Liste",
                                    "COMPACT" to "Détails compacts",
                                    "DETAIL" to "Grandes cartes",
                                ),
                                selected = viewMode,
                                onSelect = { viewMode = it; Settings.setViewMode(context, it) },
                            )
                        }

                        ReglageId.TRI -> {
                            var orderMode by remember { mutableStateOf(Settings.orderMode(context)) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = listOf(
                                    Settings.ORDER_DATE_DESC to "Plus récentes",
                                    Settings.ORDER_DATE_ASC to "Plus anciennes",
                                    Settings.ORDER_NAME to "Nom",
                                    Settings.ORDER_TYPE to "Type",
                                    Settings.ORDER_CUSTOM to "Manuel",
                                ),
                                selected = orderMode,
                                onSelect = { orderMode = it; Settings.setOrderMode(context, it) },
                            )
                        }

                        ReglageId.GRILLE_DENSE -> {
                            var denseGrid by remember { mutableStateOf(Settings.denseGrid(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = denseGrid,
                                onChange = { Settings.setDenseGrid(context, it); denseGrid = it },
                            )
                        }

                        ReglageId.DETECTION -> {
                            var detection by remember { mutableStateOf(Settings.docDetectMode(context) != Settings.DOC_DETECT_OFF) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = detection,
                                onChange = {
                                    Settings.setDocDetectMode(context, if (it) Settings.DOC_DETECT_OPENCV else Settings.DOC_DETECT_OFF)
                                    detection = it
                                },
                            )
                        }

                        ReglageId.AUTO_CROP -> {
                            var autoCrop by remember { mutableStateOf(Settings.autoCrop(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = autoCrop,
                                onChange = { Settings.setAutoCrop(context, it); autoCrop = it },
                            )
                        }

                        ReglageId.GRILLE -> {
                            var grid by remember { mutableStateOf(Settings.gridEnabled(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = grid,
                                onChange = { Settings.setGridEnabled(context, it); grid = it },
                            )
                        }

                        ReglageId.NIVEAU -> {
                            var niveau by remember { mutableStateOf(Settings.niveauEnabled(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = niveau,
                                onChange = { Settings.setNiveauEnabled(context, it); niveau = it },
                            )
                        }

                        ReglageId.BARCODES -> {
                            var barcodes by remember { mutableStateOf(Settings.barcodesEnabled(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = barcodes,
                                onChange = { Settings.setBarcodesEnabled(context, it); barcodes = it },
                            )
                        }

                        ReglageId.AVANCE -> {
                            NavRow(
                                icon = Icons.Outlined.Tune,
                                title = if (advanced) "Replier les réglages avancés" else "Réglages avancés",
                                subtitle = def.sousTitre,
                                contentDesc = if (advanced) "Replier les réglages avancés" else "Déplier les réglages avancés",
                                onClick = { advanced = !advanced },
                            )
                        }

                        ReglageId.ENGINE -> {
                            var engine by remember {
                                mutableStateOf(if (Settings.docDetectMode(context) == Settings.DOC_DETECT_MLKIT) "mlkit" else "ocv")
                            }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = listOf("ocv" to "OpenCV", "mlkit" to "ML Kit"),
                                selected = engine,
                                onSelect = {
                                    engine = it
                                    Settings.setDocDetectMode(
                                        context,
                                        if (it == "mlkit") Settings.DOC_DETECT_MLKIT else Settings.DOC_DETECT_OPENCV,
                                    )
                                },
                            )
                        }

                        ReglageId.MARGE -> {
                            var margin by remember { mutableStateOf(Settings.docFrameMargin(context)) }
                            SettingSlider(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                value = margin,
                                range = Settings.MARGIN_MIN..Settings.MARGIN_MAX,
                                steps = ((Settings.MARGIN_MAX - Settings.MARGIN_MIN) * 2f).toInt() - 1,
                                fmt = { v -> (if (v > 0f) "+" else "") + "%.1f".format(v) + " %" },
                                onChange = { m ->
                                    val v = (m * 2f).roundToInt() / 2f
                                    margin = v
                                    Settings.setDocFrameMargin(context, v)
                                },
                            )
                        }

                        ReglageId.DROIT -> {
                            var badge by remember { mutableStateOf(Settings.levelBadgeEnabled(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = badge,
                                onChange = { Settings.setLevelBadgeEnabled(context, it); badge = it },
                            )
                        }

                        ReglageId.STAB -> {
                            var stab by remember { mutableStateOf(Settings.stabAuto(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = stab,
                                onChange = { Settings.setStabAuto(context, it); stab = it },
                            )
                        }

                        ReglageId.TAP_FOCUS -> {
                            var tapFocus by remember { mutableStateOf(Settings.tapFocus(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = tapFocus,
                                onChange = { Settings.setTapFocus(context, it); tapFocus = it },
                            )
                        }

                        ReglageId.HAPTICS -> {
                            var haptics by remember { mutableStateOf(Settings.hapticsEnabled(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = haptics,
                                onChange = { Settings.setHapticsEnabled(context, it); haptics = it },
                            )
                        }

                        ReglageId.ECO_CAM -> {
                            var eco by remember { mutableStateOf(Settings.ecoCameraEnabled(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = eco,
                                onChange = { Settings.setEcoCameraEnabled(context, it); eco = it },
                            )
                        }

                        ReglageId.ECO_TIMEOUT -> {
                            var ecoTimeout by remember { mutableStateOf(Settings.ecoCameraTimeout(context).toString()) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = EcoIdle.PRESETS.map { it.toString() to EcoIdle.label(it) },
                                selected = ecoTimeout,
                                onSelect = { ecoTimeout = it; Settings.setEcoCameraTimeout(context, it.toInt()) },
                            )
                        }

                        ReglageId.OPT_QUALITY -> {
                            var optQuality by remember { mutableStateOf(Settings.optQuality(context).toString()) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = listOf("60" to "Économe", "75" to "Équilibré", "85" to "Max"),
                                selected = optQuality,
                                onSelect = { optQuality = it; Settings.setOptQuality(context, it.toInt()) },
                            )
                        }

                        ReglageId.COMPRESS -> {
                            var compress by remember { mutableStateOf(Settings.autoCompress(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = compress,
                                onChange = { Settings.setAutoCompress(context, it); compress = it },
                            )
                        }

                        ReglageId.DOUBTS -> {
                            var doubts by remember { mutableStateOf(Settings.highlightDoubts(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = doubts,
                                onChange = { Settings.setHighlightDoubts(context, it); doubts = it },
                            )
                        }

                        ReglageId.QR_ZONE -> {
                            var qrZone by remember { mutableStateOf(Settings.showBarcodeZone(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = qrZone,
                                onChange = { Settings.setShowBarcodeZone(context, it); qrZone = it },
                            )
                        }

                        ReglageId.SN_PAIR -> {
                            var snPair by remember { mutableStateOf(Settings.snBarcodePair(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = snPair,
                                onChange = { Settings.setSnBarcodePair(context, it); snPair = it },
                            )
                        }

                        ReglageId.OCR_THUMBS -> {
                            var ocrThumbs by remember { mutableStateOf(Settings.ocrUnderThumbs(context)) }
                            SettingSwitch(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                checked = ocrThumbs,
                                onChange = { Settings.setOcrUnderThumbs(context, it); ocrThumbs = it },
                            )
                        }

                        ReglageId.SHARE_FORMAT -> {
                            var shareFormat by remember { mutableStateOf(Settings.shareFormat(context)) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = ShareFormat.entries.map { it.key to it.label },
                                selected = shareFormat,
                                onSelect = { shareFormat = it; Settings.setShareFormat(context, it) },
                            )
                        }

                        ReglageId.SHARE_IMAGES -> {
                            var shareSet by remember { mutableStateOf(Settings.shareImageSet(context).key) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = ImageSet.entries.map { it.key to it.label },
                                selected = shareSet,
                                onSelect = {
                                    shareSet = it
                                    ImageSet.entries.firstOrNull { e -> e.key == it }?.let { e -> Settings.setShareImageSet(context, e) }
                                },
                            )
                        }

                        ReglageId.PDF_LAYOUT -> {
                            // Style de page HTML retiré (décision Ric 21/12/2026) : le format NDF
                            // s'applique automatiquement dès que la sélection contient des fiches /
                            // un groupe NDF (resolveShareHtmlStyle, côté buildShareHtml).
                            var pdfLayout by remember { mutableStateOf(Settings.pdfLayout(context)) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = listOf("2x2" to "4 / page", "2x1" to "2 / page", "2x3" to "6 / page", "1" to "Pleine page"),
                                selected = pdfLayout,
                                onSelect = { pdfLayout = it; Settings.setPdfLayout(context, it) },
                            )
                        }

                        ReglageId.PDF_QUALITY -> {
                            var pdfQuality by remember { mutableStateOf(Settings.pdfQualityMaxDim(context).toString()) }
                            SettingChoice(
                                title = def.titre,
                                subtitle = def.sousTitre,
                                options = listOf("800" to "Légère", "1280" to "Standard", "1600" to "Max"),
                                selected = pdfQuality,
                                onSelect = { pdfQuality = it; Settings.setPdfQualityMaxDim(context, it.toInt()) },
                            )
                        }

                        ReglageId.EXPORT_LOCAL -> {
                            // Pas de section « Publication » : « Export local » est la seule maison
                            // de ces réglages (dossier, images exportées, synchro à l'ouverture).
                            PublishFolderSection()
                        }

                        ReglageId.MOTIF_WO -> {
                            var motifWo by remember { mutableStateOf(Settings.woRefPattern(context)) }
                            var motifMsg by remember { mutableStateOf<String?>(null) }
                            var motifErreur by remember { mutableStateOf(false) }
                            Card(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = motifWo,
                                        onValueChange = { motifWo = it; motifMsg = null; motifErreur = false },
                                        label = { Text("Motif de référence PDF") },
                                        placeholder = { Text(WoReport.MOTIF_DEFAUT, fontFamily = FontFamily.Monospace) },
                                        supportingText = { Text("vide = motif par défaut (WOFR-00012345 / WOFR_00012345)") },
                                        isError = motifErreur,
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Button(
                                        onClick = {
                                            if (Settings.setWoRefPattern(context, motifWo)) {
                                                motifWo = Settings.woRefPattern(context)
                                                motifErreur = false
                                                motifMsg = if (motifWo.isEmpty()) "Motif par défaut rétabli" else "Motif enregistré"
                                            } else {
                                                motifErreur = true
                                                motifMsg = "Motif invalide : regex impossible à compiler, ancien motif conservé"
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text("Enregistrer") }
                                    motifMsg?.let { m ->
                                        Text(
                                            m,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (motifErreur) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }

                        ReglageId.RAPPORTS_WO -> {
                            NavRow(
                                icon = Icons.Outlined.Description,
                                title = def.titre,
                                subtitle = def.sousTitre,
                                contentDesc = "Ouvrir les rapports d'intervention WO",
                                onClick = { rapportsWo = true },
                            )
                        }

                        ReglageId.BASE -> {
                            NavRow(
                                icon = Icons.AutoMirrored.Outlined.List,
                                title = def.titre,
                                subtitle = def.sousTitre,
                                contentDesc = "Ouvrir la gestion de la base locale",
                                onClick = onOpenBase,
                            )
                        }

                        ReglageId.MODELES -> {
                            NavRow(
                                icon = Icons.Outlined.Article,
                                title = def.titre,
                                subtitle = def.sousTitre,
                                contentDesc = "Ouvrir les modèles de documents",
                                onClick = onOpenTemplates,
                            )
                        }

                        ReglageId.FICHIERS -> {
                            val s = stats
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (s == null) {
                                        Text("Mesure en cours…", style = MaterialTheme.typography.bodyMedium)
                                    } else {
                                        Text(
                                            "Espace utilisé : ${formatBytes(s.totalBytes)}",
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        Text(
                                            "Captures : ${s.captures} (${formatBytes(s.scansBytes)})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            "Groupes : ${s.groups}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            "Base locale : ${formatBytes(s.baseBytes)}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "Écrit images, OCR, HTML et PDF sous le dossier choisi ; rien n'est supprimé.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        ReglageId.A_PROPOS -> {
                            Column {
                                Text(
                                    "Scantout v$versionName",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                                NavRow(
                                    icon = Icons.Outlined.Info,
                                    title = def.titre,
                                    subtitle = def.sousTitre,
                                    contentDesc = "Vérifier les mises à jour",
                                    trailing = if (AvailableUpdate.info != null) {
                                        {
                                            Icon(
                                                Icons.Outlined.SystemUpdate,
                                                contentDescription = "Mise à jour disponible",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    } else null,
                                    onClick = { showAbout = true },
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
}

// ---------------------------------------------------------------- table des réglages (filtre)

private enum class ReglageId {
    THEME, AFFICHAGE, TRI, GRILLE_DENSE,
    DETECTION, AUTO_CROP, GRILLE, NIVEAU, BARCODES, AVANCE,
    ENGINE, MARGE, DROIT, STAB, TAP_FOCUS, HAPTICS, ECO_CAM, ECO_TIMEOUT, OPT_QUALITY, COMPRESS,
    DOUBTS, QR_ZONE, SN_PAIR, OCR_THUMBS,
    SHARE_FORMAT, SHARE_IMAGES, PDF_LAYOUT, PDF_QUALITY, EXPORT_LOCAL,
    RAPPORTS_WO, MOTIF_WO,
    BASE, MODELES, FICHIERS, A_PROPOS,
}

/** Lignes de la section Caméra repliées derrière « Réglages avancés ». */
private val REGLAGES_AVANCES = setOf(
    ReglageId.ENGINE, ReglageId.MARGE, ReglageId.DROIT, ReglageId.STAB, ReglageId.TAP_FOCUS,
    ReglageId.HAPTICS, ReglageId.ECO_CAM, ReglageId.ECO_TIMEOUT, ReglageId.OPT_QUALITY, ReglageId.COMPRESS,
)

private data class ReglageDef(val id: ReglageId, val section: String, val titre: String, val sousTitre: String)

/** Source unique du filtre « Rechercher un réglage » : titre + sous-titre (1 ligne chacun). */
private val REGLAGES: List<ReglageDef> = listOf(
    // Apparence
    ReglageDef(ReglageId.THEME, "Apparence", "Thème", "S'applique à tous les écrans ; HUD caméra sombre"),
    ReglageDef(ReglageId.AFFICHAGE, "Apparence", "Affichage", "Vignettes, liste, compactes ou grandes cartes"),
    ReglageDef(ReglageId.TRI, "Apparence", "Tri", "Ordre des captures dans l'historique"),
    ReglageDef(ReglageId.GRILLE_DENSE, "Apparence", "Grille dense", "Maillage fin plutôt que tiers"),
    // Caméra
    ReglageDef(ReglageId.DETECTION, "Caméra", "Détection automatique", "Cadre le document à la prise"),
    ReglageDef(ReglageId.AUTO_CROP, "Caméra", "Recadrage automatique", "Applique le cadre fiable aux rendus"),
    ReglageDef(ReglageId.GRILLE, "Caméra", "Grille de cadrage", "Repères de composition sur l'aperçu"),
    ReglageDef(ReglageId.NIVEAU, "Caméra", "Niveau", "Horizon et angle mesurés par le gyroscope"),
    ReglageDef(ReglageId.BARCODES, "Caméra", "Lecture des codes-barres", "Décode le code de série et les QR à la prise"),
    ReglageDef(ReglageId.AVANCE, "Caméra", "Réglages avancés", "Moteur, mise au point, haptique, veille, compression"),
    ReglageDef(ReglageId.ENGINE, "Caméra", "Moteur de détection", "Contour papier, ou boîtes de texte"),
    ReglageDef(ReglageId.MARGE, "Caméra", "Marge du cadre", "Élargit ou resserre le cadre détecté"),
    ReglageDef(ReglageId.DROIT, "Caméra", "Indicateur « droit »", "Pastille d'aplomb dans le viseur"),
    ReglageDef(ReglageId.STAB, "Caméra", "Stabilisation au maintien", "Déclenche après stabilisation"),
    ReglageDef(ReglageId.TAP_FOCUS, "Caméra", "Mise au point au tap", "Un appui sur l'aperçu fait le point"),
    ReglageDef(ReglageId.HAPTICS, "Caméra", "Retour haptique", "Vibration courte à la prise"),
    ReglageDef(ReglageId.ECO_CAM, "Caméra", "Économie caméra", "Coupe l'aperçu quand l'écran est inactif"),
    ReglageDef(ReglageId.ECO_TIMEOUT, "Caméra", "Veille caméra après", "Délai avant de couper l'aperçu"),
    ReglageDef(ReglageId.OPT_QUALITY, "Caméra", "Qualité d'optimisation", "Poids de la version allégée compressée"),
    ReglageDef(ReglageId.COMPRESS, "Caméra", "Compression automatique", "Produit une version allégée, garde l'original"),
    // Historique
    ReglageDef(ReglageId.DOUBTS, "Historique", "Doutes surlignés", "Souligne les valeurs incertaines de l'OCR"),
    ReglageDef(ReglageId.QR_ZONE, "Historique", "Zone code-barres visible", "Encadre la zone lue dans la fiche"),
    ReglageDef(ReglageId.SN_PAIR, "Historique", "Numéro de série ↔ code-barres", "Signale un SN qui ne correspond pas au code lu"),
    ReglageDef(ReglageId.OCR_THUMBS, "Historique", "Texte OCR sous les vignettes", "Affiche le texte reconnu dans la grille"),
    // Partage & export
    ReglageDef(ReglageId.SHARE_FORMAT, "Partage & export", "Format", "Ce que produit « Partager »"),
    ReglageDef(ReglageId.SHARE_IMAGES, "Partage & export", "Images jointes au partage", "Distinct du jeu poussé vers l'export"),
    ReglageDef(ReglageId.PDF_LAYOUT, "Partage & export", "Mise en page PDF", "Nombre de captures par page"),
    ReglageDef(ReglageId.PDF_QUALITY, "Partage & export", "Qualité PDF", "Côté le plus long, en pixels"),
    ReglageDef(ReglageId.EXPORT_LOCAL, "Partage & export", "Export local", "Dossier, images exportées, synchro"),
    // Notes de frais
    ReglageDef(ReglageId.RAPPORTS_WO, "Notes de frais", "Rapports WO", "Dossier local, scan et rattachement des rapports WOFR"),
    ReglageDef(ReglageId.MOTIF_WO, "Notes de frais", "Motif de référence PDF", "Motif du n° WO lu dans les rapports PDF"),
    // Données
    ReglageDef(ReglageId.BASE, "Données", "Tables et champs", "Tables locales, import de tableau, liaisons .xlsx"),
    ReglageDef(ReglageId.MODELES, "Données", "Modèles de documents", "Modèles de bons de travail, champs et mapping"),
    ReglageDef(ReglageId.FICHIERS, "Données", "Fichiers", "Espace utilisé, captures et groupes"),
    ReglageDef(ReglageId.A_PROPOS, "Données", "Version et mises à jour", "Vérifier s'il existe une version plus récente"),
)

/** Ligne de réglage booléen : libellé, explication courte, interrupteur à droite. */
@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics { contentDescription = title },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

/** Ligne de réglage à choix : libellé, explication, pastilles de valeur. */
@Composable
private fun SettingChoice(
    title: String,
    subtitle: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics { contentDescription = title },
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                options.forEach { (value, label) ->
                    FilterChip(
                        selected = selected == value,
                        onClick = { onSelect(value) },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
}

/** Ligne de réglage graduée : libellé, explication, valeur affichée et curseur. */
@Composable
private fun SettingSlider(
    title: String,
    subtitle: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    fmt: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics { contentDescription = title },
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(fmt(value), style = MaterialTheme.typography.labelLarge)
            }
            Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Spacer(Modifier.height(16.dp))
    Text(
        text.uppercase(Locale.FRANCE),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun NavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    contentDesc: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = contentDesc },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            trailing?.invoke()
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Mesures réelles du stockage local. Lecture seule, jamais d'écriture. */
internal data class FilesStats(
    val captures: Int,
    val groups: Int,
    val scansBytes: Long,
    val baseBytes: Long,
    val totalBytes: Long,
)

internal fun computeFilesStats(context: android.content.Context): FilesStats {
    val scans = CapturesStore.scansDir(context)
    val captures = scans.listFiles()?.count { it.isFile && it.name.endsWith(".jpg", ignoreCase = true) } ?: 0
    val scansBytes = scans.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    val groups = runCatching { GroupsStore.list(context).size }.getOrDefault(0)
    val total = context.filesDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    // « Base locale » = tout ce qui n'est pas une capture (groupes, modèles, brouillons, tables).
    return FilesStats(
        captures = captures,
        groups = groups,
        scansBytes = scansBytes,
        baseBytes = (total - scansBytes).coerceAtLeast(0L),
        totalBytes = total,
    )
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> String.format(Locale.FRANCE, "%.1f Go", bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> String.format(Locale.FRANCE, "%.1f Mo", bytes / 1_000_000.0)
    bytes >= 1_000L -> String.format(Locale.FRANCE, "%.0f ko", bytes / 1_000.0)
    else -> "$bytes o"
}
