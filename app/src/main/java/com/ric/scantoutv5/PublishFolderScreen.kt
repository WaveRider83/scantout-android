package com.ric.scantoutv5

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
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

    // Dossier EFFECTIF (publish_folder_uri, puis clés héritées lues en repli) : même résolution
    // que celle lue par l'export, sinon l'écran ne pilote rien (revue C9).
    var current by remember { mutableStateOf(Settings.publishTargetUri(context)) }
    var writeGranted by remember { mutableStateOf(hasPersistedWrite(context, current)) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmForget by remember { mutableStateOf(false) }
    var autoOnOpen by remember { mutableStateOf(Settings.publishAutoOnOpen(context)) }
    var lastSync by remember { mutableStateOf(Settings.exportLastSync(context)) }

    // L'export appartient au Manager process-wide, pas à cet écran : on l'OBSERVE seulement.
    val exportState by ExportManager.state.collectAsState()
    val running = exportState as? ExportUiState.Running
    val exporting = running != null

    fun refreshLastSync() {
        lastSync = Settings.exportLastSync(context)
    }

    // Fin d'export (même lancée depuis un autre écran) : le statut daté se rafraîchit ici.
    LaunchedEffect(exportState) {
        if (exportState is ExportUiState.Done || exportState is ExportUiState.Error) refreshLastSync()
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
        message = null
        // Un seul export à la fois : si un autre tourne déjà, le Manager refuse et l'écran
        // affiche l'export réellement en cours (état partagé).
        ExportManager.start(context, ExportTarget.All)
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
                    Icons.Outlined.Folder,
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
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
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
                    Icons.Outlined.DeleteOutline,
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
        Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(if (exporting) "Export en cours…" else "Synchroniser tous les groupes")
    }
    if (running != null) {
        Spacer(Modifier.height(6.dp))
        if (running.known) {
            LinearProgressIndicator(progress = { running.fraction }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Text(
            if (running.known) "${running.done}/${running.total} · ${running.label}" else running.label,
            style = MaterialTheme.typography.bodySmall,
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

    Spacer(Modifier.height(12.dp))

    // --- Images exportées : réglage RÉEL (l'export le relit à chaque lancement) ---
    var imageSet by remember { mutableStateOf(Settings.exportImageSet(context)) }
    Text("Images exportées", style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(2.dp))
    Text(
        when (imageSet) {
            ImageSet.ORIGINALES -> "Seules les images d'origine sont écrites dans le dossier."
            ImageSet.COMPRESSEES -> "Seules les versions compressées (_c) sont écrites dans le dossier."
            ImageSet.LES_DEUX -> "Chaque capture est écrite deux fois : originale et compressée (_c)."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Images exportées : originales, compressées ou les deux" },
    ) {
        ImageSet.entries.forEach { s ->
            FilterChip(
                selected = imageSet == s,
                onClick = {
                    imageSet = s
                    Settings.setExportImageSet(context, s)
                    message = "Export : images ${s.label.lowercase()}"
                },
                label = { Text(s.label) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }

    Spacer(Modifier.height(12.dp))

    // --- Datage des fichiers : état VISIBLE, jamais une condition de l'export (spec Ric 18/12) ---
    var datingMode by remember { mutableStateOf(ExportOneDrive.datingMode(context)) }
    val allFilesAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Retour de l'écran système : on relit l'état RÉEL (permission + cible), jamais l'intention.
        datingMode = ExportOneDrive.datingMode(context)
        message = when (datingMode) {
            ExportDating.Mode.ACTIVE -> "Dates des fichiers : date de prise de vue"
            else -> "Dates des fichiers : la date de l'export"
        }
    }
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Dates des fichiers exportés" },
    ) {
        Column(Modifier.weight(1f)) {
            Text("Dates des fichiers = date de prise de vue", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                datingHint(datingMode),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (datingMode != ExportDating.Mode.ACTIVE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = { openAllFilesSettings(context) { allFilesAccess.launch(it) } },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "Autoriser l'accès à tous les fichiers pour dater les images" },
        ) {
            Text(
                if (datingMode == ExportDating.Mode.NO_PERMISSION) "Autoriser l'accès aux fichiers…"
                else "Modifier l'accès aux fichiers…"
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    val stampFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE) }
    Text(
        lastSync?.let { (ts, msg) -> "Dernier export : ${stampFmt.format(Date(ts))} — $msg" }
            ?: "Aucun export effectué",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // Message final de l'export partagé (même lancé d'un autre écran), une fois terminé.
    val exportMessage = if (running == null) exportState.terminalMessage() else null
    (exportMessage ?: message)?.let { msg ->
        Spacer(Modifier.height(8.dp))
        Text(msg, style = MaterialTheme.typography.bodyMedium)
    }

    Spacer(Modifier.height(12.dp))
    Text(
        "L'export écrit, directement sous le dossier choisi, l'arborescence des groupes " +
            "(<Groupe>/<Sous-groupe>/…) : pour chaque groupe les images selon le réglage " +
            "« Images exportées » ci-dessus, le texte OCR (.txt) de chaque capture, le HTML de " +
            "synthèse et la fiche PDF du groupe. Un fichier de même nom est remplacé (c'est la " +
            "mise à jour) ; aucun autre fichier du dossier n'est supprimé, renommé ni déplacé.",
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

/**
 * Texte d'état du datage, pour CETTE cible : il ne promet jamais plus que ce qui est vrai
 * (permission accordée sur une carte SD ne date rien).
 */
internal fun datingHint(mode: ExportDating.Mode): String = when (mode) {
    ExportDating.Mode.ACTIVE ->
        "Activé : chaque image exportée (originale et version _c) porte sa date de prise de vue " +
            "(EXIF, à défaut la date du fichier source). Les .txt, HTML et fiches PDF gardent la date de l'export."
    ExportDating.Mode.NO_PERMISSION ->
        "Nécessite l'accès à tous les fichiers. Sans cet accès — ou s'il est refusé — l'export se " +
            "fait normalement et les fichiers portent la date de l'export."
    ExportDating.Mode.UNRESOLVED ->
        "Accès accordé, mais ce dossier n'est pas résoluble en chemin de fichier (carte SD ou USB) : " +
            "les fichiers y gardent la date de l'export."
}

/**
 * Ouvre l'écran système « Accès à tous les fichiers » de Scantout. `MANAGE_EXTERNAL_STORAGE` ne
 * s'obtient pas par un dialogue runtime : c'est le seul chemin d'accord.
 */
internal fun openAllFilesSettings(context: Context, launch: (Intent) -> Unit) {
    // `Settings` est le nôtre (préférences Scantout) : l'écran système est nommé en toutes lettres.
    val perApp = Intent(
        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    )
    if (runCatching { launch(perApp) }.isSuccess) return
    // Repli (certains appareils n'exposent que la liste générale) : jamais d'écran d'erreur.
    runCatching { launch(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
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
