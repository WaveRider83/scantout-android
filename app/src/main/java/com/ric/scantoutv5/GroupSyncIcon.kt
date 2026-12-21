package com.ric.scantoutv5

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Vert « à jour » et ambre « à resynchroniser » — mêmes rôles que sur la barre caméra. */
private val SyncOkColor = Color(0xFF2E7D32)
private val SyncStaleColor = Color(0xFFF9A825)

/**
 * Icône d'état de synchronisation d'un groupe, dans la barre de la fiche groupe (décision Ric,
 * 18/12/2026 : plus de bouton « Synchroniser ce groupe », seulement l'état — puis, même jour,
 * l'icône elle-même devient le déclencheur de la synchro de ce groupe).
 *
 * La couleur ET la forme disent l'état — coche verte = à jour, flèches ambre = modifié depuis
 * l'export, nuage barré = jamais exporté, croix rouge = dernière tentative en échec, flèches en
 * couleur primaire = export en cours. Le détail daté vit dans la description d'accessibilité,
 * jamais dans un texte qui encombrerait la barre.
 *
 * Tap = synchroniser CE groupe ; si une synchronisation tourne déjà (ce groupe ou tous), tap =
 * arrêter. Le dossier de destination reste choisi dans Réglages › Export local : sans dossier,
 * le tap explique où aller au lieu d'ouvrir un sélecteur.
 *
 * Le calcul de l'empreinte est hors du thread principal et débruité : la frappe dans « Nom » ou
 * « Notes » relance le calcul, on ne relit donc pas le disque à chaque caractère.
 */
@Composable
fun GroupSyncIcon(group: CaptureGroup, name: String, notes: String) {
    val context = LocalContext.current
    val exportState by ExportManager.state.collectAsState()
    var trace by remember(group.id) { mutableStateOf<SyncTrace?>(null) }
    var current by remember(group.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(group.id, name, notes, group.pages, exportState) {
        delay(350)
        val read = withContext(Dispatchers.IO) {
            val snapshot = group.copy(name = name, notes = notes)
            ExportSyncStore.load(context)[group.id] to ExportSync.fingerprintOf(context, snapshot)
        }
        trace = read.first
        current = read.second
    }

    val running = when (val s = exportState) {
        is ExportUiState.Running -> s.target.covers(group.id)
        else -> false
    }
    val failed = (exportState as? ExportUiState.Error)?.target?.covers(group.id) ?: false
    val state = ExportSync.stateFor(running, failed, trace, current)
    val stamp = trace?.let {
        SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date(it.timestampMs))
    }
    IconButton(
        modifier = Modifier.size(48.dp),
        onClick = onClick@{
            if (running) {
                ExportManager.stop()
                AppToast.post("Annulation de la synchronisation…")
                return@onClick
            }
            // Le dossier reste choisi dans Réglages › Export local, nulle part ailleurs.
            if (Settings.publishTargetUri(context) == null) {
                AppToast.post("Aucun dossier d'export — à choisir dans Réglages › Export local")
                return@onClick
            }
            val started = ExportManager.start(context, ExportTarget.Group(group.id)) { msg ->
                AppToast.post(msg.ifBlank { "Groupe synchronisé" })
            }
            if (!started) AppToast.post("Une synchronisation est déjà en cours")
        },
    ) {
        Icon(
            imageVector = when (state) {
                SyncState.A_JOUR -> Icons.Outlined.CheckCircle
                SyncState.MODIFIE, SyncState.EN_COURS -> Icons.Outlined.Sync
                SyncState.JAMAIS -> Icons.Outlined.CloudOff
                SyncState.ECHEC -> Icons.Outlined.ErrorOutline
            },
            contentDescription = when (state) {
                SyncState.EN_COURS -> "Arrêter la synchronisation — ${ExportSync.label(state)}"
                else -> "Synchroniser ce groupe — ${ExportSync.label(state, trace?.timestampMs, stamp)}"
            },
            tint = when (state) {
                SyncState.A_JOUR -> SyncOkColor
                SyncState.MODIFIE -> SyncStaleColor
                SyncState.EN_COURS -> MaterialTheme.colorScheme.primary
                SyncState.ECHEC -> MaterialTheme.colorScheme.error
                SyncState.JAMAIS -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Vrai si une cible d'export concerne ce groupe (un seul groupe, ou tous). */
private fun ExportTarget.covers(groupId: String): Boolean = when (this) {
    ExportTarget.All -> true
    is ExportTarget.Group -> id == groupId
}
