package com.ric.scantoutv5

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableStateOf as ms
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import com.ric.scantoutv5.theme.NeonPalette
import com.ric.scantoutv5.theme.ScantoutTheme
import com.ric.scantoutv5.theme.HudThemeConfig

private enum class Screen { Camera, Captures, Base, Templates, Ndf, Settings }

@Composable
fun App() {
    val context = LocalContext.current
    var crashText by remember {
        mutableStateOf(runCatching {
            java.io.File(context.filesDir, "last-crash.txt").let { f ->
                if (f.exists()) f.readText().also { f.delete() } else null
            }
        }.getOrNull())
    }
    val dark = Settings.darkTheme(context)
    val scheme = if (dark) darkColorScheme(
        primary = NeonPalette.Cyan,
        secondary = NeonPalette.Magenta,
        background = NeonPalette.Background,
        surface = NeonPalette.Surface,
        surfaceVariant = NeonPalette.SurfaceHigh,
        onSurfaceVariant = NeonPalette.TextSecondary,
        onBackground = NeonPalette.TextPrimary,
        onSurface = NeonPalette.TextPrimary,
        outline = androidx.compose.ui.graphics.Color(0xFF2A3550),
        error = NeonPalette.Red,
    ) else lightColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFF00838F),
        secondary = androidx.compose.ui.graphics.Color(0xFFC000D0),
        background = androidx.compose.ui.graphics.Color(0xFFF5F7FA),
        surface = androidx.compose.ui.graphics.Color.White,
        onBackground = androidx.compose.ui.graphics.Color(0xFF1A2430),
        onSurface = androidx.compose.ui.graphics.Color(0xFF1A2430),
    )
    ScantoutTheme(HudThemeConfig()) {
        MaterialTheme(colorScheme = scheme) {
        androidx.compose.material3.Surface(color = scheme.background, contentColor = scheme.onBackground) {
        var screen by rememberSaveable { mutableStateOf(Screen.Camera) }
        androidx.compose.runtime.LaunchedEffect(screen) { if (screen != Screen.Camera) TorchController.off() }
        // Migration unique NDF 4 → création automatique : les détections qui attendaient une
        // confirmation deviennent des fiches « en cours ». Thread de fond NDF, sans effet en mode OFF.
        androidx.compose.runtime.LaunchedEffect(Unit) {
            val appCtx = context.applicationContext
            NdfAuto.detectionScope.launch { runCatching { NdfAuto.migrerPropositions(appCtx) } }
        }
        var capturesFocus by remember { mutableStateOf<String?>(null) }
        // Écran de retour des sous-écrans (Base, Modèles) : ils peuvent être ouverts depuis la
        // caméra OU depuis Réglages ; revenir doit ramener d'où l'on vient.
        var subReturn by remember { mutableStateOf(Screen.Camera) }
        // Synchro automatique à l'ouverture : réglage VISIBLE (Réglages › Export local), OFF par défaut.
        // Sans dossier défini, il ne se passe rien (règle R2 : jamais de dossier deviné).
        androidx.compose.runtime.LaunchedEffect(Unit) {
            val appCtx = context.applicationContext
            if (Settings.publishAutoOnOpen(appCtx) && Settings.publishTargetUri(appCtx) != null) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val res = ExportOneDrive.exportAllTree(appCtx)
                    val msg = when (res) {
                        is ExportOneDrive.Result.Ok -> "Export auto ✓ — ${res.groups} groupe(s), ${res.filesCopied} fichier(s)"
                        is ExportOneDrive.Result.Error -> "Export auto : ${res.message}"
                        ExportOneDrive.Result.NeedFolder -> "Export auto : dossier non configuré"
                        ExportOneDrive.Result.Cancelled -> "Export auto annulé"
                    }
                    if (res !is ExportOneDrive.Result.NeedFolder) Settings.setExportLastSync(appCtx, msg)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { AppToast.post(msg) }
                }
            }
        }
        BackHandler(enabled = screen != Screen.Camera) { screen = Screen.Camera }
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            when (screen) {
                Screen.Camera -> CameraScreen(
                    onOpenCaptures = { name -> capturesFocus = name; screen = Screen.Captures },
                    onOpenBase = { subReturn = Screen.Camera; screen = Screen.Base },
                    onOpenTemplates = { subReturn = Screen.Camera; screen = Screen.Templates },
                    onOpenNdf = { screen = Screen.Ndf },
                    onOpenSettings = { screen = Screen.Settings },
                )
                Screen.Settings -> SettingsScreen(
                    onClose = { screen = Screen.Camera },
                    onOpenBase = { subReturn = Screen.Settings; screen = Screen.Base },
                    onOpenTemplates = { subReturn = Screen.Settings; screen = Screen.Templates },
                )
                Screen.Captures -> CapturesScreen(onBack = { screen = Screen.Camera; capturesFocus = null }, onOpenTemplates = { screen = Screen.Templates }, onOpenBase = { screen = Screen.Base }, focusName = capturesFocus)
                Screen.Base -> com.ric.scantoutv5.wo.BaseScreen(onClose = { screen = subReturn })
                Screen.Templates -> com.ric.scantoutv5.wo.TemplatesScreen(onClose = { screen = subReturn }, onGenerate = null)
                Screen.Ndf -> com.ric.scantoutv5.receipt.RecapNdfScreen(onClose = { screen = Screen.Camera })
            }
            AppToastHost()
        }
        }
        }

        UpdateLaunchCheck()
        crashText?.let { trace ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { crashText = null },
                title = { androidx.compose.material3.Text("Crash précédent") },
                text = {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        androidx.compose.material3.Text(
                            trace,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.heightIn(max = 320.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                        )
                    }
                },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { crashText = null }) { androidx.compose.material3.Text("Fermer") } },
            )
        }
    }
}
