package com.ric.scantoutv5

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Feuilles de réglages caméra (déc. 2026, décision Ric « appui long + accès via réglages »).
 *
 * Règle d'architecture : UN composable par fonction, DEUX points d'entrée —
 *   appui long sur l'icône de la barre caméra, ou ⋮ → « Réglages caméra ».
 * Aucun réglage n'est rendu deux fois : les feuilles ne contiennent pas de logique métier,
 * elles reçoivent l'état et des lambdas (tout reste piloté par CameraScreen + Settings).
 */
enum class CamSheet { REGLAGES, CADRAGE, DETECTION, FOCUS }

internal val CAM_ACCENT = Color(0xFF00E5FF)
internal val CAM_ON = Color(0xFF00E676)
internal val CAM_WARN = Color(0xFFFF9800)
internal val CAM_DIM = Color(0xFF9EA7B8)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CamSheetShell(
    title: String,
    hint: String?,
    icon: ImageVector,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, tint = CAM_ACCENT, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (hint != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Fermer") }
            }
            content()
        }
    }
}

/** Ligne standard d'une feuille : icône, libellé, sous-texte, action et/ou contrôle à droite. */
@Composable
fun CamOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    tint: Color? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val base = Modifier.fillMaxWidth()
    val clickable = if (onClick != null) base.clickable { onClick() } else base
    Row(
        clickable.padding(start = 20.dp, end = 20.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

@Composable
fun CamSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(checkedThumbColor = CAM_ACCENT),
    )
}

/** Petit sélecteur segmenté (2–3 choix) — utilisé pour le moteur de détection. */
@Composable
fun CamSeg(items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items.forEachIndexed { i, label ->
            val on = i == selected
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (on) CAM_ACCENT else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .background(
                        if (on) CAM_ACCENT.copy(alpha = 0.16f) else Color.Transparent,
                        RoundedCornerShape(8.dp),
                    )
                    .clickable { onSelect(i) }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
            )
        }
    }
}

/** Bandeau d'état en tête de feuille : même vocabulaire que l'icône (couleur = mode). */
@Composable
private fun CamStateLine(color: Color, text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
            .padding(start = 20.dp, end = 20.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(8.dp).background(color, RoundedCornerShape(50)))
        Spacer(Modifier.width(9.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CamSectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

// ───────────────────────────── Cadrage ─────────────────────────────

@Composable
fun CadrageSheet(
    gridOn: Boolean,
    niveauOn: Boolean,
    levelBadgeOn: Boolean,
    stabAutoOn: Boolean,
    onGrid: (Boolean) -> Unit,
    onNiveau: (Boolean) -> Unit,
    onLevelBadge: (Boolean) -> Unit,
    onStabAuto: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    CamSheetShell("Cadrage", "appui long sur l'icône", Icons.Default.GridOn, onDismiss) {
        CamOptionRow(Icons.Default.GridOn, "Grille de cadrage", "tap simple sur l'icône = ON/OFF", if (gridOn) CAM_ACCENT else null) {
            CamSwitch(gridOn, onGrid)
        }
        CamOptionRow(Icons.Default.LinearScale, "Niveau", "ligne d'horizon + angle vertical", if (niveauOn) CAM_ACCENT else null) {
            CamSwitch(niveauOn, onNiveau)
        }
        CamOptionRow(
            Icons.Default.CheckCircle,
            "Indicateur « droit »",
            "badge DROIT / écart en degrés, sous-option du niveau",
            if (levelBadgeOn) CAM_ACCENT else null,
        ) { CamSwitch(levelBadgeOn, onLevelBadge) }
        CamOptionRow(
            Icons.Default.MotionPhotosOn,
            "Stabilisation au maintien",
            "rafale stabilisée sur appui maintenu",
            if (stabAutoOn) CAM_ACCENT else null,
        ) { CamSwitch(stabAutoOn, onStabAuto) }
    }
}

// ──────────────────────────── Détection ────────────────────────────

@Composable
fun DetectionSheet(
    stateLabel: String,
    stateColor: Color,
    engine: Int, // Settings.DOC_DETECT_OPENCV / DOC_DETECT_MLKIT
    rigid: Boolean,
    autoCrop: Boolean,
    calib: Boolean,
    margin: Float,
    onEngine: (Int) -> Unit,
    onRigid: (Boolean) -> Unit,
    onMargin: (Float) -> Unit,
    onAutoCrop: (Boolean) -> Unit,
    onCalib: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    CamSheetShell("Détection", "appui long sur l'icône", Icons.Default.DocumentScanner, onDismiss) {
        CamStateLine(stateColor, stateLabel)
        CamOptionRow(Icons.Default.DocumentScanner, "Moteur", "contour papier (OpenCV) ou boîtes de texte (ML Kit)") {
            CamSeg(listOf("OCV", "ML Kit"), if (engine == Settings.DOC_DETECT_MLKIT) 1 else 0) { i ->
                onEngine(if (i == 1) Settings.DOC_DETECT_MLKIT else Settings.DOC_DETECT_OPENCV)
            }
        }
        CamOptionRow(
            Icons.Default.Tune,
            "Prior de forme rigide",
            "stabilise les coins sur une page plane",
            if (rigid) CAM_ACCENT else null,
        ) { CamSwitch(rigid, onRigid) }
        CamOptionRow(
            Icons.Default.GridOn,
            "Recadrage auto (quad)",
            "à la capture, sur le cadre détecté",
            if (autoCrop) CAM_ACCENT else null,
        ) { CamSwitch(autoCrop, onAutoCrop) }
        // Marge du cadre : élargit ou resserre le cadre détecté, sans toucher à la détection.
        CamOptionRow(
            Icons.Default.Tune,
            "Marge du cadre",
            when {
                margin == 0f -> "cadre exactement sur le contour trouvé"
                margin > 0f -> "élargi de ${"%.1f".format(margin)} % — prend un peu plus large"
                else -> "resserré de ${"%.1f".format(-margin)} % — prend un peu plus serré"
            },
            if (margin != 0f) CAM_ACCENT else null,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${if (margin > 0) "+" else ""}${"%.1f".format(margin)} %",
                        modifier = Modifier.widthIn(min = 52.dp),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = margin.coerceIn(Settings.MARGIN_MIN, Settings.MARGIN_MAX),
                        onValueChange = { onMargin((it * 2f).roundToInt() / 2f) },
                        valueRange = Settings.MARGIN_MIN..Settings.MARGIN_MAX,
                        steps = ((Settings.MARGIN_MAX - Settings.MARGIN_MIN) * 2f).toInt() - 1,
                        modifier = Modifier.width(120.dp),
                    )
                }
            },
        )
        CamOptionRow(
            Icons.Default.Tune,
            "Capture calib gyro",
            "outillage de terrain (CSV hors app), OFF par défaut",
            if (calib) CAM_ACCENT else null,
        ) { CamSwitch(calib, onCalib) }
    }
}

// ──────────────────────── Mise au point (AF) ────────────────────────

@Composable
fun FocusSheet(
    stateLabel: String,
    stateColor: Color,
    tapFocusOn: Boolean,
    manualLocked: Boolean,
    onTapFocus: (Boolean) -> Unit,
    onLockHere: () -> Unit,
    onRelease: () -> Unit,
    onDismiss: () -> Unit,
) {
    CamSheetShell("Mise au point", "appui long sur AF", Icons.Default.CenterFocusStrong, onDismiss) {
        CamStateLine(stateColor, stateLabel)
        CamOptionRow(
            Icons.Default.CenterFocusStrong,
            "Tap sur l'écran",
            "AF ponctuel auto-annulé (~3 s), le reste du temps AF continu",
            if (tapFocusOn) CAM_ACCENT else null,
        ) { CamSwitch(tapFocusOn, onTapFocus) }
        CamOptionRow(
            Icons.Default.Lock,
            "Verrouiller le focus ici",
            if (manualLocked) "un verrou est déjà posé — le relâcher d'abord" else "fige la distance sur le centre du cadre",
            if (manualLocked) Color(0xFFFF5252) else null,
            onClick = if (manualLocked) null else onLockHere,
        )
        CamOptionRow(
            Icons.Default.LockOpen,
            "Relâcher le verrou",
            "revient à l'AF continu (réarme la caméra)",
            null,
            onClick = onRelease,
        )
    }
}

// ──────────────────────── Réglages caméra ────────────────────────

@Composable
fun CameraSettingsSheet(
    onDismiss: () -> Unit,
    onOpen: (CamSheet) -> Unit,
    captureContent: @Composable ColumnScope.() -> Unit,
) {
    CamSheetShell("Réglages caméra", "⋮ → ici, ou appui long sur une icône", Icons.Default.Tune, onDismiss) {
        CamSectionLabel("Cadrage")
        CamOptionRow(
            Icons.Default.GridOn, "Grille · niveau · droit · stabilisation",
            "4 réglages de cadrage", null, onClick = { onOpen(CamSheet.CADRAGE) },
        ) { Icon(Icons.Default.ChevronRight, contentDescription = "Ouvrir", tint = CAM_DIM) }
        CamSectionLabel("Détection")
        CamOptionRow(
            Icons.Default.DocumentScanner, "Moteur · prior rigide · recadrage · calib",
            "réglages de détection document", null, onClick = { onOpen(CamSheet.DETECTION) },
        ) { Icon(Icons.Default.ChevronRight, contentDescription = "Ouvrir", tint = CAM_DIM) }
        CamSectionLabel("Mise au point")
        CamOptionRow(
            Icons.Default.CenterFocusStrong, "Mode AF · tap-focus · verrou",
            "réglages de mise au point", null, onClick = { onOpen(CamSheet.FOCUS) },
        ) { Icon(Icons.Default.ChevronRight, contentDescription = "Ouvrir", tint = CAM_DIM) }
        CamSectionLabel("Capture")
        captureContent()
        Spacer(Modifier.height(6.dp))
    }
}
