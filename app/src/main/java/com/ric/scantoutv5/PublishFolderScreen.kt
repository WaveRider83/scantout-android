package com.ric.scantoutv5

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Section « Export local » de l'écran Réglages — SEULE maison du choix du dossier d'export.
 *
 * Historique : livrée d'abord comme écran autonome « Dossier de publication » (C9, revue iris
 * approuvée) avec une entrée temporaire depuis l'historique. `t_58fd9e4b` la déplace ici : il ne
 * doit pas exister deux écrans concurrents pour un même réglage. Tout le contrat de C9 est
 * conservé (états, fermeture, retour null sans écriture, oubli confirmé + droit rendu).
 *
 * Contrat conservé :
 *  - le dossier courant et son état sont toujours lisibles (« Défini », « Non défini »,
 *    « Accès perdu — à revalider ») ;
 *  - « Parcourir… » ouvre le SAF pré-positionné (EXTRA_INITIAL_URI sur le dossier courant,
 *    sinon « Documents »). Le picker n'est JAMAIS ouvert automatiquement (règle R2) ;
 *  - un retour null du picker n'écrit AUCUNE préférence ;
 *  - « Oublier le dossier » est confirmé, efface les clés ET rend le droit persisté ;
 *  - la synchro automatique à l'ouverture est un réglage VISIBLE, OFF par défaut, et sans dossier
 *    défini elle ne fait rien.
 *
 * Non remplacé volontairement : un navigateur de fichiers maison. Sous scoped storage
 * (targetSdk 35), écrire dans un dossier arbitraire de /storage/emulated/0 avec l'API File est
 * impossible sans MANAGE_EXTERNAL_STORAGE — le SAF reste la seule source du droit d'écriture.
 *
 * L'export local est la synchro interne de Scantout : un appui écrit, DIRECTEMENT sous le dossier
 * choisi, l'arborescence des groupes avec images (originales + `_c`), `.txt` OCR, HTML et fiche
 * PDF par groupe. Rien n'est supprimé chez Ric (voir [ExportOneDrive]).
 */
@Composable
fun PublishFolderSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Dossier EFFECTIF (publish_folder_uri, puis clés héritées lues en repli) : même résolution
    // que celle lue par l'export, sinon l'écran ne pilote rien (revue C9).
    var current by remember { mutableStateOf(Settings.publishTargetUri(context)) }
    var writeGranted by remember { mutableStateOf(hasPersistedWrite(context, current)) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmForget by remember { mutableStateOf(false) }
    var autoOnOpen by remember { mutableStateOf(Settings.publishAutoOnOpen(context)) }
    var lastSync by remember { mutableStateOf(Settings.exportLastSync(context)) }
    var exporting by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(-1f) }
    var progressLabel by remember { mutableStateOf("") }

    fun refreshLastSync() {
        lastSync = Settings.exportLastSync(context)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { picked ->
        if (picked == null) {
            // Échappement du picker (geste système / retour) : AUCUNE écriture de préférence,
            // l'ancien dossier reste en place, simple message et l'écran reste utilisable.
            message = "Aucun dossier choisi"
        } else {
            val granted = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    picked,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }.isSuccess && hasPersistedWrite(context, picked.toString())
            if (granted) {
                // Droit réellement persisté : on enregistre la cible (clé courante + miroir legacy).
                Settings.setPublishTarget(context, picked.toString())
                current = picked.toString()
                writeGranted = true
                message = "Dossier d'export défini"
            } else {
                // Droit MORT : on n'enregistre RIEN — l'ancien dossier reste la cible, et son état
                // réel est réaffiché (donc « Accès perdu — à revalider » reste visible).
                writeGranted = hasPersistedWrite(context, current)
                message = "Dossier choisi, mais l'accès en écriture n'a pas été conservé — " +
                    if (current != null) "l'ancien dossier est conservé." else "aucun dossier enregistré."
            }
        }
    }

    fun browse() {
        // Pré-positionnement : dossier courant s'il est exploitable, sinon « Documents ».
        val target = PublishFolder.initialDocumentUri(current) ?: PublishFolder.FALLBACK_INITIAL_DOCUMENT_URI
        picker.launch(runCatching { Uri.parse(target) }.getOrNull())
    }

    fun runExport() {
        if (exporting) return
        exporting = true
        ExportState.inFlight.value = true
        ExportState.cancelRequested.value = false
        progress = -1f
        progressLabel = "Préparation…"
        message = null
        scope.launch(Dispatchers.IO) {
            val res = ExportOneDrive.exportAllTree(context) { done, total, label ->
                progress = if (total > 0) done.toFloat() / total else -1f
                progressLabel = if (total > 0) "$done/$total · $label" else label
            }
            val msg = when (res) {
                is ExportOneDrive.Result.Ok ->
                    "Export local ✓ — ${res.groups} groupe(s), ${res.filesCopied} fichier(s) écrit(s)" +
                        (if (res.skipped > 0) ", ${res.skipped} ignoré(s)" else "")
                is ExportOneDrive.Result.Error -> "Échec de l'export : ${res.message}"
                ExportOneDrive.Result.NeedFolder -> "Dossier local non configuré"
                ExportOneDrive.Result.Cancelled -> "Export annulé"
            }
            // Le statut daté n'est mémorisé que si un export a réellement été tenté.
            if (res !is ExportOneDrive.Result.NeedFolder) Settings.setExportLastSync(context, msg)
            withContext(Dispatchers.Main) {
                exporting = false
                ExportState.inFlight.value = false
                progress = -1f
                progressLabel = ""
                message = msg
                refreshLastSync()
            }
        }
    }

    val state = PublishFolder.stateOf(current, writeGranted)
    val name = PublishFolder.displayName(current)
    val path = PublishFolder.foldedPath(current)

    SubHeading("Dossier local")
    Spacer(Modifier.height(6.dp))
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Folder,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    name ?: "Aucun dossier défini",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            if (path != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    path,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(10.dp))
            Text(
                "État : ${PublishFolder.stateLabel(state)}",
                style = MaterialTheme.typography.bodyMedium,
                color = when (state) {
                    PublishFolderState.DEFINI -> MaterialTheme.colorScheme.primary
                    PublishFolderState.ACCES_PERDU -> MaterialTheme.colorScheme.error
                    PublishFolderState.NON_DEFINI -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (state == PublishFolderState.ACCES_PERDU) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Le droit d'écriture n'est plus valide (dossier déplacé, accès révoqué ou sauvegarde restaurée). " +
                        "Choisissez à nouveau le dossier pour le rétablir.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { browse() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Choisir le dossier d'export" },
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (state == PublishFolderState.NON_DEFINI) "Choisir un dossier…" else "Changer de dossier…")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { confirmForget = true },
                enabled = state != PublishFolderState.NON_DEFINI,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Oublier le dossier enregistré" },
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (state != PublishFolderState.NON_DEFINI) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(8.dp))
                Text("Oublier le dossier")
            }
        }
    }

    Spacer(Modifier.height(10.dp))

    // --- Synchro à l'ouverture : réglage VISIBLE, jamais une surprise ---
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics { contentDescription = "Synchroniser automatiquement à l'ouverture" },
    ) {
        Column(Modifier.weight(1f)) {
            Text("Synchroniser à l'ouverture", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (autoOnOpen) "Un export est lancé au démarrage de l'app, si un dossier est défini."
                else "Manuel : rien n'est exporté sans appui sur « Synchroniser tous les groupes ».",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = autoOnOpen,
            onCheckedChange = {
                autoOnOpen = it
                Settings.setPublishAutoOnOpen(context, it)
                message = if (it) "Export à l'ouverture activé" else "Export à l'ouverture désactivé"
            },
        )
    }

    Spacer(Modifier.height(6.dp))
    Button(
        onClick = { runExport() },
        enabled = !exporting && state != PublishFolderState.NON_DEFINI,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics { contentDescription = "Synchroniser tous les groupes" },
    ) {
        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(if (exporting) "Export en cours…" else "Synchroniser tous les groupes")
    }
    if (exporting) {
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { if (progress < 0f) 0f else progress },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(progressLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    Spacer(Modifier.height(10.dp))
    val stampFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE) }
    Text(
        lastSync?.let { (ts, msg) -> "Dernier export : ${stampFmt.format(Date(ts))} — $msg" }
            ?: "Aucun export effectué",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    message?.let { msg ->
        Spacer(Modifier.height(8.dp))
        Text(msg, style = MaterialTheme.typography.bodyMedium)
    }

    Spacer(Modifier.height(12.dp))
    Text(
        "L'export écrit, directement sous le dossier choisi, l'arborescence des groupes " +
            "(<Groupe>/<Sous-groupe>/…) : pour chaque groupe les images originales et leurs " +
            "versions compressées (_c), le texte OCR (.txt) de chaque capture, le HTML de synthèse " +
            "et la fiche PDF du groupe. Un fichier de même nom est remplacé (c'est la mise à jour) ; " +
            "aucun autre fichier du dossier n'est supprimé, renommé ni déplacé.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Oublier le dossier ?") },
            text = {
                Text(
                    "Le dossier d'export enregistré sera effacé et l'état repassera à « Non défini ». " +
                        "Cette action ne supprime aucune capture, aucun groupe et aucun fichier — " +
                        "ni du téléphone, ni du dossier local."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmForget = false
                        val forgotten = current
                        // Efface les clés de la cible : sinon l'export retomberait sur une ancienne
                        // valeur que l'écran ne montre plus.
                        Settings.setPublishTarget(context, null)
                        if (forgotten != null) {
                            // On rend aussi le droit persisté : « oublié » doit être un vrai oubli.
                            runCatching {
                                context.contentResolver.releasePersistableUriPermission(
                                    Uri.parse(forgotten),
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                                )
                            }
                        }
                        current = null
                        writeGranted = false
                        message = "Dossier oublié"
                    },
                ) { Text("Oublier", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmForget = false }) { Text("Conserver") }
            },
        )
    }
}

/**
 * Le droit d'écriture est-il réellement persisté pour cette URI ?
 * Jamais supposé : lu dans le ContentResolver (preuve de surface, pas une intention).
 */
internal fun hasPersistedWrite(context: Context, uri: String?): Boolean {
    if (uri.isNullOrBlank()) return false
    return runCatching {
        context.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == uri && it.isWritePermission
        }
    }.getOrDefault(false)
}

/** Sous-titre de section (« Dossier local »). */
@Composable
private fun SubHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
