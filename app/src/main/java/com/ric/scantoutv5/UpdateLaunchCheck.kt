package com.ric.scantoutv5

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Vérifie à chaque lancement si une release GitHub plus récente existe.
 * Silencieux en cas d'échec réseau. « Plus tard » mémorise la version refusée :
 * pas de rappel pour CETTE version, mais une version plus récente re-proposera.
 */
@Composable
fun UpdateLaunchCheck() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var installError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        // Une vérification par 24 h au plus : lancer l'app plusieurs fois par jour ne doit pas
        // multiplier les appels à l'API GitHub.
        if (!UpdateThrottle.shouldCheck(now, Settings.updateLastCheckAt(context))) return@LaunchedEffect
        val dismissed = Settings.updateDismissedVersion(context)
        val found = try {
            val r = checkForUpdate(context)
            // Le relevé compte comme fait dès que l'appel aboutit, qu'il y ait une release ou non ;
            // un échec réseau n'est pas mémorisé, sinon la prochaine tentative attendrait 24 h.
            Settings.setUpdateLastCheckAt(context, now)
            r
        } catch (_: Exception) {
            null
        }
        // Ne pas reproposer une version que l'utilisateur a déjà refusée.
        info = if (found != null && found.version == dismissed) null else found
    }

    val update = info ?: return
    val current = remember(update) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        }.getOrDefault("?")
    }

    AlertDialog(
        onDismissRequest = { if (progress == null) info = null },
        title = { Text("Mise à jour disponible") },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Scantout v${update.version} est disponible (vous avez v$current).")
                if (update.notes.isNotBlank()) {
                    Text(
                        update.notes.take(400),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    )
                }
                progress?.let {
                    LinearProgressIndicator(progress = { it })
                    Text("Téléchargement… ${(it * 100).toInt()} %")
                }
                installError?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFCF6679)) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = progress == null,
                onClick = {
                    installError = null
                    scope.launch {
                        progress = 0f
                        val err = downloadAndInstall(context, update) { progress = it }
                        progress = null
                        if (err != null) installError = err
                    }
                }
            ) { Text("Télécharger") }
        },
        dismissButton = {
            TextButton(enabled = progress == null, onClick = {
                Settings.setUpdateDismissedVersion(context, update.version)
                info = null
            }) { Text("Plus tard") }
        },
    )
}
