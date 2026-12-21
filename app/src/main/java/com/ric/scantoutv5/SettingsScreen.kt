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
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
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
    val versionName = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?" }
            .getOrDefault("?")
    }

    // Lecture seule, une fois : aucun effet de bord, aucun envoi.
    LaunchedEffect(Unit) {
        stats = withContext(Dispatchers.IO) { computeFilesStats(context) }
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

            SectionTitle("Interface")
            var darkTheme by remember { mutableStateOf(Settings.darkTheme(context)) }
            SettingChoice(
                title = "Thème",
                subtitle = "S'applique à tous les écrans ; le HUD caméra reste sombre",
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

            SectionTitle("Prise de vue")
            var detection by remember { mutableStateOf(Settings.docDetectMode(context) != Settings.DOC_DETECT_OFF) }
            SettingSwitch(
                title = "Détection automatique",
                subtitle = "Cadre le document à la prise et propose le recadrage",
                checked = detection,
                onChange = {
                    Settings.setDocDetectMode(context, if (it) Settings.DOC_DETECT_OPENCV else Settings.DOC_DETECT_OFF)
                    detection = it
                },
            )
            var autoCrop by remember { mutableStateOf(Settings.autoCrop(context)) }
            SettingSwitch(
                title = "Recadrage automatique",
                subtitle = "Le cadre fiable sert au rendu ; rien n'est cuit dans la photo",
                checked = autoCrop,
                onChange = { Settings.setAutoCrop(context, it); autoCrop = it },
            )
            var grid by remember { mutableStateOf(Settings.gridEnabled(context)) }
            SettingSwitch(
                title = "Grille de cadrage",
                subtitle = "Repères de composition sur l'aperçu",
                checked = grid,
                onChange = { Settings.setGridEnabled(context, it); grid = it },
            )
            var niveau by remember { mutableStateOf(Settings.niveauEnabled(context)) }
            SettingSwitch(
                title = "Niveau",
                subtitle = "Horizon et angle vertical mesurés par le gyroscope",
                checked = niveau,
                onChange = { Settings.setNiveauEnabled(context, it); niveau = it },
            )
            var eco by remember { mutableStateOf(Settings.ecoCameraEnabled(context)) }
            SettingSwitch(
                title = "Économie caméra",
                subtitle = "Coupe l'aperçu quand l'écran est inactif",
                checked = eco,
                onChange = { Settings.setEcoCameraEnabled(context, it); eco = it },
            )

            // ── Réglages avancés : repliés par défaut ────────────────────────────────
            // Onze réglages qu'on ne touche pas en prise de vue. Les laisser dépliés ferait un
            // mur d'interrupteurs et noierait les cinq qui comptent sur le terrain.
            SectionTitle("Avancé")
            var advanced by remember { mutableStateOf(false) }
            NavRow(
                icon = Icons.Default.Tune,
                title = if (advanced) "Replier les réglages avancés" else "Réglages avancés",
                subtitle = "Moteur, marge, mise au point, haptique, compression, veille",
                contentDesc = if (advanced) "Replier les réglages avancés" else "Déplier les réglages avancés",
                onClick = { advanced = !advanced },
            )
            if (advanced) {
                var engine by remember { mutableStateOf(if (Settings.docDetectMode(context) == Settings.DOC_DETECT_MLKIT) "mlkit" else "ocv") }
                SettingChoice(
                    title = "Moteur de détection",
                    subtitle = "Contour papier, ou boîtes de texte",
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
                var margin by remember { mutableStateOf(Settings.docFrameMargin(context)) }
                SettingSlider(
                    title = "Marge du cadre",
                    subtitle = "Élargit ou resserre le cadre détecté, sans toucher à la détection",
                    value = margin,
                    range = Settings.MARGIN_MIN..Settings.MARGIN_MAX,
                    steps = ((Settings.MARGIN_MAX - Settings.MARGIN_MIN) * 2f).toInt() - 1,
                    fmt = { if (it > 0f) "+${"%.1f".format(it)} %" else "${"%.1f".format(it)} %" },
                    onChange = { m ->
                        val v = (m * 2f).roundToInt() / 2f
                        margin = v
                        Settings.setDocFrameMargin(context, v)
                    },
                )
                var rigid by remember { mutableStateOf(Settings.overlayRigidPrior(context)) }
                SettingSwitch(
                    title = "Prior de forme rigide",
                    subtitle = "Stabilise les coins sur une page plane",
                    checked = rigid,
                    onChange = { Settings.setOverlayRigidPrior(context, it); rigid = it },
                )
                var denseGrid by remember { mutableStateOf(Settings.denseGrid(context)) }
                SettingSwitch(
                    title = "Grille dense",
                    subtitle = "Maillage fin plutôt que tiers",
                    checked = denseGrid,
                    onChange = { Settings.setDenseGrid(context, it); denseGrid = it },
                )
                var badge by remember { mutableStateOf(Settings.levelBadgeEnabled(context)) }
                SettingSwitch(
                    title = "Indicateur « droit »",
                    subtitle = "Pastille d'aplomb dans le viseur",
                    checked = badge,
                    onChange = { Settings.setLevelBadgeEnabled(context, it); badge = it },
                )
                var stab by remember { mutableStateOf(Settings.stabAuto(context)) }
                SettingSwitch(
                    title = "Stabilisation au maintien",
                    subtitle = "Déclenche après stabilisation, l'appui long garde son effet",
                    checked = stab,
                    onChange = { Settings.setStabAuto(context, it); stab = it },
                )
                var tapFocus by remember { mutableStateOf(Settings.tapFocus(context)) }
                SettingSwitch(
                    title = "Mise au point au tap",
                    subtitle = "Un appui sur l'aperçu fait la mise au point à cet endroit",
                    checked = tapFocus,
                    onChange = { Settings.setTapFocus(context, it); tapFocus = it },
                )
                var haptics by remember { mutableStateOf(Settings.hapticsEnabled(context)) }
                SettingSwitch(
                    title = "Retour haptique",
                    subtitle = "Vibration courte à la prise",
                    checked = haptics,
                    onChange = { Settings.setHapticsEnabled(context, it); haptics = it },
                )
                var ecoTimeout by remember { mutableStateOf(Settings.ecoCameraTimeout(context).toString()) }
                SettingChoice(
                    title = "Veille caméra après",
                    subtitle = "Délai avant de couper l'aperçu",
                    options = EcoIdle.PRESETS.map { it.toString() to EcoIdle.label(it) },
                    selected = ecoTimeout,
                    onSelect = { ecoTimeout = it; Settings.setEcoCameraTimeout(context, it.toInt()) },
                )
                var optQuality by remember { mutableStateOf(Settings.optQuality(context).toString()) }
                SettingChoice(
                    title = "Qualité d'optimisation",
                    subtitle = "Poids de la version allégée produite par la compression",
                    options = listOf("60" to "Économe", "75" to "Équilibré", "85" to "Max"),
                    selected = optQuality,
                    onSelect = { optQuality = it; Settings.setOptQuality(context, it.toInt()) },
                )
                var compress by remember { mutableStateOf(Settings.autoCompress(context)) }
                SettingSwitch(
                    title = "Compression automatique",
                    subtitle = "Produit une version allégée, l'originale est conservée",
                    checked = compress,
                    onChange = { Settings.setAutoCompress(context, it); compress = it },
                )
                var barcodes by remember { mutableStateOf(Settings.barcodesEnabled(context)) }
                SettingSwitch(
                    title = "Lecture des codes-barres",
                    subtitle = "Décode le code de série et les QR à la prise",
                    checked = barcodes,
                    onChange = { Settings.setBarcodesEnabled(context, it); barcodes = it },
                )
            }

            SectionTitle("Historique")
            var viewMode by remember { mutableStateOf(Settings.viewMode(context)) }
            SettingChoice(
                title = "Affichage",
                subtitle = "Vignettes, liste, détails compacts ou grandes cartes",
                options = listOf(
                    "GRID" to "Vignettes",
                    "LIST" to "Liste",
                    "COMPACT" to "Détails compacts",
                    "DETAIL" to "Grandes cartes",
                ),
                selected = viewMode,
                onSelect = { viewMode = it; Settings.setViewMode(context, it) },
            )
            var orderMode by remember { mutableStateOf(Settings.orderMode(context)) }
            SettingChoice(
                title = "Tri",
                subtitle = "Ordre des captures dans l'historique",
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
            var doubts by remember { mutableStateOf(Settings.highlightDoubts(context)) }
            SettingSwitch(
                title = "Doutes surlignés",
                subtitle = "Souligne les valeurs incertaines du texte reconnu",
                checked = doubts,
                onChange = { Settings.setHighlightDoubts(context, it); doubts = it },
            )
            var qrZone by remember { mutableStateOf(Settings.showBarcodeZone(context)) }
            SettingSwitch(
                title = "Zone code-barres visible",
                subtitle = "Encadre la zone lue dans la fiche",
                checked = qrZone,
                onChange = { Settings.setShowBarcodeZone(context, it); qrZone = it },
            )
            var snPair by remember { mutableStateOf(Settings.snBarcodePair(context)) }
            SettingSwitch(
                title = "Numéro de série ↔ code-barres",
                subtitle = "Signale un SN qui ne correspond pas au code lu",
                checked = snPair,
                onChange = { Settings.setSnBarcodePair(context, it); snPair = it },
            )
            var ocrThumbs by remember { mutableStateOf(Settings.ocrUnderThumbs(context)) }
            SettingSwitch(
                title = "Texte OCR sous les vignettes",
                subtitle = "Affiche le texte reconnu dans la grille",
                checked = ocrThumbs,
                onChange = { Settings.setOcrUnderThumbs(context, it); ocrThumbs = it },
            )

            SectionTitle("Partage")
            var shareFormat by remember { mutableStateOf(Settings.shareFormat(context)) }
            SettingChoice(
                title = "Format",
                subtitle = "Ce que produit « Partager »",
                options = ShareFormat.entries.map { it.key to it.label },
                selected = shareFormat,
                onSelect = { shareFormat = it; Settings.setShareFormat(context, it) },
            )
            var shareSet by remember { mutableStateOf(Settings.shareImageSet(context).key) }
            SettingChoice(
                title = "Images jointes au partage",
                subtitle = "Distinct du jeu poussé vers le dossier d'export",
                options = ImageSet.entries.map { it.key to it.label },
                selected = shareSet,
                onSelect = {
                    shareSet = it
                    ImageSet.entries.firstOrNull { e -> e.key == it }?.let { e -> Settings.setShareImageSet(context, e) }
                },
            )
            // Style de page HTML retiré (décision Ric 21/12/2026) : le format NDF s'applique
            // automatiquement dès que la sélection contient des fiches / un groupe NDF
            // (resolveShareHtmlStyle, côté buildShareHtml). Plus de choix utilisateur à mémoriser.
            var pdfLayout by remember { mutableStateOf(Settings.pdfLayout(context)) }
            SettingChoice(
                title = "Mise en page PDF",
                subtitle = "Nombre de captures par page",
                options = listOf("2x2" to "4 / page", "2x1" to "2 / page", "2x3" to "6 / page", "1" to "Pleine page"),
                selected = pdfLayout,
                onSelect = { pdfLayout = it; Settings.setPdfLayout(context, it) },
            )
            var pdfQuality by remember { mutableStateOf(Settings.pdfQualityMaxDim(context).toString()) }
            SettingChoice(
                title = "Qualité PDF",
                subtitle = "Côté le plus long, en pixels",
                options = listOf("800" to "Légère", "1280" to "Standard", "1600" to "Max"),
                selected = pdfQuality,
                onSelect = { pdfQuality = it; Settings.setPdfQualityMaxDim(context, it.toInt()) },
            )

            SectionTitle("Notes de frais")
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

            // Pas de section « Publication » : « Export local », plus bas, est deja la seule
            // maison de ces deux reglages (dossier, images exportees, synchronisation a
            // l'ouverture). Les remonter ici aurait cree exactement les deux verites que cet
            // ecran doit faire disparaitre.

            SectionTitle("Base")
            NavRow(
                icon = Icons.Default.List,
                title = "Tables et champs",
                subtitle = "Tables locales, import d'un tableau, liaisons .xlsx",
                contentDesc = "Ouvrir la gestion de la base locale",
                onClick = onOpenBase,
            )

            SectionTitle("Modèles")
            NavRow(
                icon = Icons.Default.Description,
                title = "Modèles de documents",
                subtitle = "Modèles de bons de travail, champs et mapping",
                contentDesc = "Ouvrir les modèles de documents",
                onClick = onOpenTemplates,
            )

            SectionTitle("Export local")
            PublishFolderSection()

            SectionTitle("Fichiers")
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
                        "L'export local écrit, directement sous le dossier choisi, l'arborescence des " +
                            "groupes (images originales + versions compressées, texte OCR, HTML et fiche " +
                            "PDF par groupe) : bouton nuage de l'historique, « Synchroniser tous les " +
                            "groupes » ci-dessus, ou réglage « Synchroniser à l'ouverture ». Le partage " +
                            "système (« Partager ce groupe… », fiche du groupe) reste un envoi manuel. " +
                            "Rien n'est supprimé : dans le dossier d'export, seul un fichier de même nom " +
                            "est remplacé ; les captures et les groupes du téléphone ne sont jamais " +
                            "touchés.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionTitle("À propos")
            Text(
                "Scantout v$versionName",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            NavRow(
                icon = Icons.Default.Info,
                title = "Version et mises à jour",
                subtitle = "Vérifier s'il existe une version plus récente",
                contentDesc = "Vérifier les mises à jour",
                trailing = if (AvailableUpdate.info != null) {
                    {
                        Icon(
                            Icons.Default.SystemUpdate,
                            contentDescription = "Mise à jour disponible",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else null,
                onClick = { showAbout = true },
            )

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
}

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
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        style = MaterialTheme.typography.labelLarge,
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
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
