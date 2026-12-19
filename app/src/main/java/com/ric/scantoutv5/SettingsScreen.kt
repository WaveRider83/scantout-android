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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
                subtitle = "Le cadre détecté sert au rendu ; rien n'est cuit dans la photo",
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
            var denseGrid by remember { mutableStateOf(Settings.denseGrid(context)) }
            SettingSwitch(
                title = "Grille dense",
                subtitle = "Maillage fin plutôt que tiers",
                checked = denseGrid,
                onChange = { Settings.setDenseGrid(context, it); denseGrid = it },
            )
            var niveau by remember { mutableStateOf(Settings.niveauEnabled(context)) }
            SettingSwitch(
                title = "Niveau",
                subtitle = "Horizon et angle vertical mesurés par le gyroscope",
                checked = niveau,
                onChange = { Settings.setNiveauEnabled(context, it); niveau = it },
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
            var eco by remember { mutableStateOf(Settings.ecoCameraEnabled(context)) }
            SettingSwitch(
                title = "Économie caméra",
                subtitle = "Coupe l'aperçu quand l'écran est inactif",
                checked = eco,
                onChange = { Settings.setEcoCameraEnabled(context, it); eco = it },
            )
            var compress by remember { mutableStateOf(Settings.autoCompress(context)) }
            SettingSwitch(
                title = "Compression automatique",
                subtitle = "Produit une version allégée, l'originale est conservée",
                checked = compress,
                onChange = { Settings.setAutoCompress(context, it); compress = it },
            )

            SectionTitle("Historique")
            var gridView by remember { mutableStateOf(Settings.viewMode(context) != "LIST") }
            SettingSwitch(
                title = "Affichage en grille",
                subtitle = if (gridView) "Vignettes en grille" else "Liste détaillée",
                checked = gridView,
                onChange = { Settings.setViewMode(context, if (it) "GRID" else "LIST"); gridView = it },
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
