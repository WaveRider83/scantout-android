package com.ric.scantoutv5

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

/**
 * C9 — écran « Dossier de publication ».
 *
 * Enveloppe explicite autour du SAF `ACTION_OPEN_DOCUMENT_TREE`, qui n'a AUCUNE action de
 * fermeture sur Android 11+ (le Retour remonte l'arborescence, rien ne referme). Ici :
 *  - le dossier courant et son état sont toujours lisibles (« Défini », « Non défini »,
 *    « Accès perdu — à revalider ») ;
 *  - « Parcourir… » ouvre le picker pré-positionné (EXTRA_INITIAL_URI sur le dossier courant,
 *    sinon « Documents ») ;
 *  - « Annuler » et le Retour matériel referment l'écran sans rien changer ;
 *  - un retour null du picker (échappement par le geste système) n'écrit AUCUNE préférence ;
 *  - « Oublier le dossier » est confirmé avant d'effacer.
 *
 * Le picker n'est JAMAIS ouvert automatiquement (ni à la création de l'écran, ni à la création
 * d'un groupe) : seul un tap sur « Parcourir… » le lance.
 *
 * Non remplacé volontairement : un navigateur de fichiers maison. Sous scoped storage
 * (targetSdk 35), écrire dans un dossier arbitraire de /storage/emulated/0 avec l'API File est
 * impossible sans MANAGE_EXTERNAL_STORAGE — le SAF reste la seule source du droit d'écriture.
 */
@Composable
fun PublishFolderScreen(onClose: () -> Unit) {
    val context = LocalContext.current

    // Le dossier affiché est le dossier EFFECTIF (publish_folder_uri, repli oneDriveTreeUri) :
    // c'est la même résolution que celle lue par l'export, sinon l'écran ne pilote rien (revue C9).
    var current by remember { mutableStateOf(Settings.publishTargetUri(context)) }
    var writeGranted by remember { mutableStateOf(hasPersistedWrite(context, current)) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmForget by remember { mutableStateOf(false) }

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
                // Droit réellement persisté : on enregistre la cible (clé neuve + miroir legacy).
                Settings.setPublishTarget(context, picked.toString())
                current = picked.toString()
                writeGranted = true
                message = "Dossier de publication défini"
            } else {
                // Droit MORT : on n'enregistre RIEN — l'ancien dossier reste la cible, et son état
                // réel est réaffiché (donc « Accès perdu — à revalider » reste visible, pas seulement
                // dans le message transitoire).
                writeGranted = hasPersistedWrite(context, current)
                message = "Dossier choisi, mais l'accès en écriture n'a pas été conservé — " +
                    if (current != null) "l'ancien dossier est conservé." else "aucun dossier enregistré."
            }
        }
    }

    fun browse() {
        // Pré-positionnement : dossier courant s'il est exploitable, sinon « Documents ».
        val target = PublishFolder.initialDocumentUri(current)
            ?: PublishFolder.FALLBACK_INITIAL_DOCUMENT_URI
        picker.launch(runCatching { Uri.parse(target) }.getOrNull())
    }

    val state = PublishFolder.stateOf(current, writeGranted)
    val name = PublishFolder.displayName(current)
    val path = PublishFolder.foldedPath(current)

    // Retour matériel = Annuler. Aucun état intermédiaire : rien n'est écrit sans sélection explicite.
    BackHandler { onClose() }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Dossier de publication",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onClose,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Annuler et revenir à l'écran précédent" },
                ) {
                    Text("Annuler", style = MaterialTheme.typography.titleMedium)
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "Les documents générés (bons de travail) et les partages sont écrits dans ce dossier.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.size(12.dp))
                        Text(
                            name ?: "Aucun dossier défini",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (path != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            path,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(12.dp))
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
                }
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { browse() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Parcourir pour choisir un dossier de publication" },
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text("Parcourir…")
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { confirmForget = true },
                enabled = state != PublishFolderState.NON_DEFINI,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Oublier le dossier de publication enregistré" },
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (state != PublishFolderState.NON_DEFINI) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    "Oublier le dossier",
                    color = if (state != PublishFolderState.NON_DEFINI) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            message?.let { msg ->
                Spacer(Modifier.height(16.dp))
                Text(
                    msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(Modifier.height(20.dp))
            Text(
                "Le sélecteur de dossiers d'Android ne propose pas toujours les espaces cloud : " +
                    "si OneDrive n'apparaît pas, le dossier OneDrive de la sauvegarde reste réglable " +
                    "depuis l'historique (bouton nuage).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "Retour ou « Annuler » : ferme cet écran sans rien modifier.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Oublier le dossier ?") },
            text = {
                Text(
                    "Le dossier de publication enregistré sera effacé et l'état repassera à « Non défini ». " +
                        "Aucun fichier n'est supprimé du téléphone ni du cloud."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmForget = false
                        val forgotten = current
                        // Efface les DEUX clés : sinon l'export retomberait sur l'ancienne valeur
                        // que l'écran ne montre plus.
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
