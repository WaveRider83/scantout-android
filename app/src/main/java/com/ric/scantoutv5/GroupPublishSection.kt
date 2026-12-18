package com.ric.scantoutv5

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Export local d'UN groupe, depuis la FICHE DU GROUPE.
 *
 * Décision Ric (17/12) : la décision « ce groupe sort » n'est pas dans les Réglages globaux —
 * chaque groupe porte son propre export, avec le chemin qui en découle.
 *
 * Ce que l'écran fait, et ne fait pas :
 *  - il CALCULE le chemin `<dossier choisi>/<parent>/<groupe>` (repli ASCII par segment, règle E5)
 *    et l'AFFICHE ; il ne l'enregistre jamais en préférence (R2) et ne le devine pas ;
 *  - « Synchroniser ce groupe » écrit ce groupe (images originales + `_c`, `.txt` OCR, HTML et
 *    fiche PDF) dans le dossier local choisi ;
 *  - le partage classique (icône Share de la barre d'actions) est l'unique porte d'envoi ; cette
 *    section ne fait que l'export local ;
 *  - il REFUSE l'export d'un groupe dont le nom replié entre en collision avec un frère (jamais de
 *    fusion silencieuse) ;
 *  - il n'envoie qu'UN groupe : un lot ne mélange jamais deux groupes ;
 *  - rien n'est supprimé : un fichier de même nom est remplacé, le reste du dossier est intact.
 */
@Composable
fun GroupPublishSection(groupId: String) {
    val context = LocalContext.current

    var refs by remember { mutableStateOf<List<GroupRef>>(emptyList()) }
    // L'export est porté par le Manager process-wide : cet écran l'observe, il ne le possède pas.
    val exportState by ExportManager.state.collectAsState()
    val running = exportState as? ExportUiState.Running
    val syncing = running != null

    LaunchedEffect(groupId) {
        refs = withContext(Dispatchers.IO) {
            PublishToCloud.refs(GroupsStore.list(context))
        }
    }

    val breadcrumb = PublishShare.breadcrumb(refs, groupId)
    val folder = PublishShare.segments(breadcrumb)
    val collision = PublishShare.siblingCollisions(refs)[groupId]
    val blocked = breadcrumb.isEmpty() || collision != null
    val rootName = PublishFolder.displayName(Settings.publishTargetUri(context))

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Sync,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.size(10.dp))
                Text("Export local", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Dossier choisi : " + (rootName ?: "aucun (à définir dans Réglages › Export local)"),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Chemin : " + PublishShare.targetPath(folder),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "L'export écrit ce groupe dans son dossier : images originales et versions compressées " +
                    "(suffixe « _c »), texte OCR (.txt) de chaque capture, HTML de synthèse et fiche PDF " +
                    "du groupe. Un fichier de même nom est remplacé ; rien d'autre dans le dossier n'est " +
                    "supprimé, renommé ni déplacé.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (collision != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Export refusé : « $collision.segment » est aussi le nom replié du groupe " +
                        "« ${collision.otherName} » au même niveau. Deux groupes ne peuvent pas viser le " +
                        "même dossier local — renommez l'un des deux.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    if (syncing) return@Button
                    // Un seul export à la fois : si un autre tourne, l'état partagé s'affiche.
                    ExportManager.start(context, ExportTarget.Group(groupId))
                },
                enabled = !syncing && !blocked,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Synchroniser ce groupe" },
            ) {
                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (syncing) "Synchronisation…" else "Synchroniser ce groupe")
            }
            if (running != null) {
                Spacer(Modifier.height(6.dp))
                if (running.known) {
                    LinearProgressIndicator(progress = { running.fraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (running.known) "${running.done}/${running.total} · ${running.label}" else running.label,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { ExportManager.stop() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Arrêter l'export local" },
                ) { Text("Arrêter") }
            }
            if (running == null) {
                exportState.terminalMessage()?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(msg, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
