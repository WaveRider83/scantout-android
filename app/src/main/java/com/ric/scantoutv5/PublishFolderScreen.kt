package com.ric.scantoutv5

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
 * Section « Synchro » de l'écran Réglages — SEULE maison du choix du répertoire de publication.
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
 * C14 — OneDrive n'est PAS un dossier SAF : mesuré sur le S22, le droit accordé sur un fichier
 * OneDrive ne remonte pas à son dossier (`query` / `createDocument` du parent → SecurityException)
 * et le sélecteur n'expose aucune racine cloud. La section propose donc une PUBLICATION MANUELLE
 * ([PublishToCloud]) : l'app prépare les fichiers, le sélecteur système « Envoyer vers… » les passe
 * à l'app OneDrive, qui choisit elle-même le dossier. Le dossier local garde son sens : c'est lui
 * qui reçoit une copie automatique.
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
    var lastSync by remember { mutableStateOf(Settings.oneDriveLastSync(context)) }
    var exporting by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(-1f) }
    var progressLabel by remember { mutableStateOf("") }

    // --- C14/C15 : publication vers OneDrive par partage système (envoi MANUEL, jamais automatique) ---
    var preparingShare by remember { mutableStateOf(false) }
    var pendingShare by remember { mutableStateOf<PublishToCloud.Plan?>(null) }
    var sentShare by remember { mutableStateOf<PublishToCloud.Plan?>(null) }
    var sentAt by remember { mutableStateOf<Long?>(null) }

    // Décision Ric (C15) : la publication d'un groupe se pilote depuis la FICHE DU GROUPE
    // ([GroupPublishSection]) — c'est là que vit la décision « ce groupe, dans son dossier ».
    // Cet écran reste la sauvegarde complète : un lot à plat, tous les groupes + la base locale.
    fun prepareShare() {
        if (preparingShare) return
        preparingShare = true
        message = null
        scope.launch(Dispatchers.IO) {
            // Préparation hors du fil UI : les fiches PDF sont dessinées et les fichiers copiés.
            val plan = PublishToCloud.prepare(context, PublishScopeKind.TOUS_LES_GROUPES, null)
            withContext(Dispatchers.Main) {
                preparingShare = false
                if (plan.items.isEmpty()) {
                    message = "Rien à publier : aucune fiche (capture validée) ni fichier de base à envoyer."
                } else {
                    pendingShare = plan
                }
            }
        }
    }

    fun refreshLastSync() {
        lastSync = Settings.oneDriveLastSync(context)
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
                message = "Dossier de publication défini"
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
        progress = -1f
        progressLabel = "Préparation…"
        message = null
        scope.launch(Dispatchers.IO) {
            val res = ExportOneDrive.export(context) { done, total, phase ->
                progress = if (total > 0) done.toFloat() / total else -1f
                progressLabel = if (phase == "Copie") "Envoi… $done/$total fichiers" else phase
            }
            val msg = when (res) {
                is ExportOneDrive.Result.Ok ->
                    "Synchro ✓ — ${res.filesCopied} copié(s), ${res.skipped} inchangé(s)" +
                        (if (res.deleted > 0) ", ${res.deleted} supprimé(s)" else "") +
                        (if (res.originalsFallback > 0) " — ${res.originalsFallback} original(aux) sans dérivé" else "")
                is ExportOneDrive.Result.Error -> "Échec synchro : ${res.message}"
                ExportOneDrive.Result.NeedFolder -> "Dossier non configuré"
                ExportOneDrive.Result.Cancelled -> "Synchro annulée"
            }
            // Le statut daté n'est mémorisé que si une synchro a réellement été tentée.
            if (res !is ExportOneDrive.Result.NeedFolder) Settings.setOneDriveLastSync(context, msg)
            withContext(Dispatchers.Main) {
                exporting = false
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

    SubHeading("Dossier local — copie automatique")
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
                    .semantics { contentDescription = "Choisir le répertoire de publication" },
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (state == PublishFolderState.NON_DEFINI) "Choisir un répertoire…" else "Changer de répertoire…")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { confirmForget = true },
                enabled = state != PublishFolderState.NON_DEFINI,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Oublier le répertoire enregistré" },
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (state != PublishFolderState.NON_DEFINI) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(8.dp))
                Text("Oublier le répertoire")
            }
        }
    }

    Spacer(Modifier.height(10.dp))

    // --- Mode de synchro : réglage VISIBLE, jamais une surprise ---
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
                if (autoOnOpen) "Un envoi est lancé au démarrage de l'app, si un répertoire est défini."
                else "Manuel : rien n'est envoyé sans appui sur « Actualiser maintenant ».",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = autoOnOpen,
            onCheckedChange = {
                autoOnOpen = it
                Settings.setPublishAutoOnOpen(context, it)
                message = if (it) "Synchro à l'ouverture activée" else "Synchro à l'ouverture désactivée"
            },
        )
    }

    Spacer(Modifier.height(6.dp))
    OutlinedButton(
        onClick = { runExport() },
        enabled = !exporting && state != PublishFolderState.NON_DEFINI,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics { contentDescription = "Lancer la synchro maintenant" },
    ) {
        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(if (exporting) "Synchro en cours…" else "Actualiser maintenant")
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
        lastSync?.let { (ts, msg) -> "Dernière synchro : ${stampFmt.format(Date(ts))} — $msg" }
            ?: "Aucune synchro effectuée",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    message?.let { msg ->
        Spacer(Modifier.height(8.dp))
        Text(msg, style = MaterialTheme.typography.bodyMedium)
    }

    Spacer(Modifier.height(18.dp))
    SubHeading("OneDrive — envoi manuel")
    Spacer(Modifier.height(6.dp))
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.CloudUpload,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.size(10.dp))
                Text(
                    "Publier vers OneDrive…",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "L'app prépare des copies (fiche PDF d'un groupe, ou toutes les fiches + la base locale) " +
                    "puis ouvre le sélecteur système ; c'est l'app OneDrive qui reçoit et qui range, dans le " +
                    "dossier choisi dans SON écran. L'écriture directe dans OneDrive par le sélecteur de " +
                    "dossiers Android est impossible (mesuré) : le provider n'expose pas la création de " +
                    "documents et le droit accordé sur un fichier ne remonte pas à son dossier.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(22.dp))
            Text(
                "Sauvegarde complète : un fichier par groupe (préfixé du nom du groupe) plus les " +
                    "fichiers de base, déposés à plat dans le dossier choisi chez OneDrive. La " +
                    "publication d'un groupe dans SON dossier se fait depuis la fiche du groupe.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { prepareShare() },
                enabled = !preparingShare,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Publier les fichiers vers OneDrive" },
            ) {
                Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (preparingShare) "Préparation…" else "Publier vers OneDrive…")
            }
            if (preparingShare) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            sentShare?.let { plan ->
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Parti le " + SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE)
                        .format(Date(sentAt ?: System.currentTimeMillis())) + " :",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(4.dp))
                // Par groupe : le dossier visé puis les fichiers. Un lot = un groupe, donc chaque
                // bloc dit où il devait atterrir — l'envoi du lot « tous les groupes » reste à plat.
                plan.batches.forEach { batch ->
                    Text(
                        (batch.groupName ?: "Fichiers de base") + " → " +
                            PublishShare.targetPath(batch.folder),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    batch.items.forEach { item ->
                        Text(
                            "  " + PublishShare.describe(item),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    "Total : ${plan.items.size} fichier(s) — ${formatBytes(PublishShare.totalBytes(plan.items))}. " +
                        "Les fichiers locaux sont toujours là (rien n'est supprimé, renommé ni déplacé).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    Text(
        "Les deux options coexistent : le dossier local reçoit une copie automatique (miroir, réglage " +
            "« Synchroniser à l'ouverture » ou bouton « Actualiser maintenant »), la publication OneDrive " +
            "reste un envoi manuel par le sélecteur système. Aucun envoi ne se déclenche à l'ouverture.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // Aperçu AVANT envoi : périmètre, dossier visé, fichiers et poids — puis sélecteur système.
    pendingShare?.let { plan ->
        AlertDialog(
            onDismissRequest = { pendingShare = null },
            title = { Text("Publier vers OneDrive…") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        if (plan.scope == PublishScopeKind.GROUPE_COURANT)
                            "Lot : groupe « ${plan.groupName ?: "?"} »"
                        else "Lot : tous les groupes (à plat)",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (plan.folder != null) {
                        Text(
                            "Dossier visé : " + PublishShare.targetPath(plan.folder),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ce qui part — ${plan.items.size} fichier(s), ${formatBytes(PublishShare.totalBytes(plan.items))} :",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    plan.items.forEach { item ->
                        Text(
                            PublishShare.describe(item),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (plan.folder != null) {
                            "Dans l'écran OneDrive, choisissez le dossier « ${plan.folder.lastOrNull() ?: ""} » " +
                                "(chemin ${PublishShare.targetPath(plan.folder)} ; créez les niveaux manquants " +
                                "avec « Nouveau dossier »), puis validez le chargement. Aucun fichier n'est " +
                                "supprimé, renommé ni déplacé sur le téléphone."
                        } else {
                            "L'app OneDrive reçoit ces fichiers et c'est elle qui choisit le dossier (elle " +
                                "retient le dernier utilisé). Aucun fichier n'est supprimé, renommé ni déplacé " +
                                "sur le téléphone."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val toSend = plan
                    pendingShare = null
                    // Aucune app n'est visée : si OneDrive est absent, les autres cibles sont proposées.
                    if (PublishToCloud.send(context, toSend.items)) {
                        sentShare = toSend
                        sentAt = System.currentTimeMillis()
                        message = "Sélecteur « Envoyer vers… » ouvert : ${PublishShare.summary(toSend.items)}" +
                            (toSend.folder?.let { " → dossier « ${it.lastOrNull() ?: ""} »" } ?: "")
                    } else {
                        message = "Aucune application n'a pu recevoir ces fichiers (aucun sélecteur disponible)."
                    }
                }) { Text("Envoyer") }
            },
            dismissButton = {
                TextButton(onClick = { pendingShare = null }) { Text("Annuler") }
            },
        )
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Oublier le répertoire ?") },
            text = {
                Text(
                    "Le répertoire de publication enregistré sera effacé et l'état repassera à « Non défini ». " +
                        "Cette action ne supprime aucune capture, aucun groupe et aucun fichier — ni du téléphone, ni du cloud."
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
                        message = "Répertoire oublié"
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

/** Sous-titre de section (« Dossier local — copie automatique », « OneDrive — envoi manuel »). */
@Composable
private fun SubHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
