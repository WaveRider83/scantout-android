package com.ric.scantoutv5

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
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
 * C15 — publication ONE GROUP dans son dossier OneDrive, depuis la FICHE DU GROUPE.
 *
 * Décision Ric (17/12) : l'option n'est pas dans les Réglages globaux — chaque groupe porte sa
 * propre décision de publication, avec le chemin qui en découle.
 *
 * Ce que l'écran fait, et ne fait pas :
 *  - il CALCULE le chemin `<racine>/<parent>/<groupe>` (repli ASCII par segment, règle E5) et
 *    l'AFFICHE ; il ne l'enregistre jamais en préférence (R2) et ne le devine pas ;
 *  - il n'envoie qu'UN groupe : un lot ne mélange jamais deux groupes ;
 *  - il rappelle que l'app ne peut pas créer de dossier chez OneDrive (mesuré, C13) : les niveaux
 *    se créent dans l'écran de destination de OneDrive (« Nouveau dossier »), puis on sélectionne
 *    le dossier feuille ;
 *  - il REFUSE la publication d'un groupe dont le nom replié entre en collision avec un frère
 *    (jamais de fusion silencieuse) et signale qu'un groupe renommé ne renomme pas son dossier ;
 *  - il affiche après coup ce qui est parti, avec le dossier visé.
 */
@Composable
fun GroupPublishSection(groupId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var refs by remember { mutableStateOf<List<GroupRef>>(emptyList()) }
    var preparing by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PublishToCloud.Plan?>(null) }
    var sent by remember { mutableStateOf<PublishToCloud.Plan?>(null) }
    var sentAt by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var syncLabel by remember { mutableStateOf("") }
    var syncResult by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(groupId) {
        refs = withContext(Dispatchers.IO) {
            PublishToCloud.refs(GroupsStore.list(context))
        }
    }

    val breadcrumb = PublishShare.breadcrumb(refs, groupId)
    val folder = PublishShare.segments(breadcrumb)
    val collision = PublishShare.siblingCollisions(refs)[groupId]
    val blocked = breadcrumb.isEmpty() || collision != null

    fun prepare() {
        if (preparing || blocked) return
        preparing = true
        message = null
        scope.launch(Dispatchers.IO) {
            val plan = PublishToCloud.prepare(context, PublishScopeKind.GROUPE_COURANT, groupId)
            withContext(Dispatchers.Main) {
                preparing = false
                if (plan.items.isEmpty()) {
                    message = "Rien à publier pour ce groupe : aucune capture validée (l'OCR doit avoir " +
                        "produit du texte). Aucun envoi vide."
                } else {
                    pending = plan
                }
            }
        }
    }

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
                Text("Publication OneDrive", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Dossier visé : " + PublishShare.targetPath(folder),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Ce qui part : les images de CE groupe — chaque capture en original (pleine qualité) " +
                    "et en version compressée (suffixe « _c »), dans un seul envoi. Les PDF et la base " +
                    "locale ne partent pas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Chez OneDrive, l'app ne crée rien : dans l'écran de destination, créez les niveaux " +
                    "manquants avec « Nouveau dossier », puis sélectionnez le dossier du groupe. Un " +
                    "dossier existant n'est jamais dupliqué ; si le groupe a été renommé, son ancien " +
                    "dossier garde son nom et n'est pas renommé par l'app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (collision != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Publication refusée : « $collision.segment » est aussi le nom replié du groupe " +
                        "« ${collision.otherName} » au même niveau. Deux groupes ne peuvent pas viser le " +
                        "même dossier OneDrive — renommez l'un des deux.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { prepare() },
                enabled = !preparing && !blocked,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Publier ce groupe vers OneDrive" },
            ) {
                Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(if (preparing) "Préparation…" else "Publier ce groupe…")
            }
            if (preparing) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    if (syncing) return@OutlinedButton
                    syncing = true
                    syncResult = null
                    scope.launch(Dispatchers.IO) {
                        val r = ExportOneDrive.exportGroupTree(context, groupId) { done, total, label ->
                            scope.launch(Dispatchers.Main) {
                                syncLabel = if (total > 0) "$done/$total · $label" else label
                            }
                        }
                        withContext(Dispatchers.Main) {
                            syncing = false
                            syncResult = when (r) {
                                is ExportOneDrive.Result.Ok ->
                                    "Groupe synchronisé : ${r.filesCopied} fichier(s) écrit(s)" +
                                        (if (r.skipped > 0) ", ${r.skipped} ignoré(s)." else ", rien d'ignoré.")
                                is ExportOneDrive.Result.NeedFolder ->
                                    "Aucun dossier choisi, ou son accès est perdu : choisissez-le dans Réglages › Synchro."
                                is ExportOneDrive.Result.Error -> r.message
                                else -> "Synchronisation interrompue."
                            }
                        }
                    }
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
            if (syncing) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (syncLabel.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        syncLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            syncResult?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Text(msg, style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(
                onClick = {
                    if (syncing) return@TextButton
                    syncing = true
                    syncResult = null
                    scope.launch(Dispatchers.IO) {
                        val r = ExportOneDrive.exportAllTree(context) { done, total, label ->
                            scope.launch(Dispatchers.Main) {
                                syncLabel = if (total > 0) "$done/$total · $label" else label
                            }
                        }
                        withContext(Dispatchers.Main) {
                            syncing = false
                            syncResult = when (r) {
                                is ExportOneDrive.Result.Ok ->
                                    "Tous les groupes écrits : ${r.groups} groupe(s), ${r.filesCopied} fichier(s)."
                                is ExportOneDrive.Result.NeedFolder ->
                                    "Aucun dossier choisi, ou son accès est perdu : choisissez-le dans Réglages › Synchro."
                                is ExportOneDrive.Result.Error -> r.message
                                else -> "Synchronisation interrompue."
                            }
                        }
                    }
                },
                enabled = !syncing && breadcrumb.isNotEmpty(),
                modifier = Modifier.semantics { contentDescription = "Synchroniser tous les groupes" },
            ) { Text("Synchroniser tous les groupes") }
            message?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Text(msg, style = MaterialTheme.typography.bodyMedium)
            }
            sent?.let { plan ->
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Parti le " + SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE)
                        .format(Date(sentAt ?: System.currentTimeMillis())) + " → " +
                        PublishShare.targetPath(plan.folder),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(4.dp))
                plan.items.forEach { item ->
                    Text(
                        PublishShare.describe(item),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Les fichiers locaux sont toujours là (rien n'est supprimé, renommé ni déplacé).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    pending?.let { plan ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Publier ce groupe…") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text("Groupe : ${plan.groupName ?: "?"}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Dossier visé : " + PublishShare.targetPath(plan.folder),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(8.dp))
                    val t = PublishShare.tally(plan.items)
                    Text(
                        "Ce qui part — ${t.originals} original(aux)" +
                            (if (t.compressed < t.originals) " + ${t.compressed} compressé(s) (certains manquent)" else " + ${t.compressed} compressé(s)") +
                            (if (t.documents > 0) " + ${t.documents} fichier(s) texte/HTML" else "") +
                            ", ${formatBytes(t.bytes)} :",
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
                        "Dans l'écran OneDrive, sélectionnez le dossier « ${plan.folder?.lastOrNull() ?: ""} » " +
                            "puis validez le chargement. Un seul groupe part : les autres ne sont pas touchés.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val toSend = plan
                    pending = null
                    if (PublishToCloud.send(context, toSend.items)) {
                        sent = toSend
                        sentAt = System.currentTimeMillis()
                    } else {
                        message = "Aucune application n'a pu recevoir ces fichiers (aucun sélecteur disponible)."
                    }
                }) { Text("Envoyer") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Annuler") } },
        )
    }
}
