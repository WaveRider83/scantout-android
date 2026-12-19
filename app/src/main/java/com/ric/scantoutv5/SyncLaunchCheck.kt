package com.ric.scantoutv5

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.ric.scantoutv5.wo.SyncRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Au lancement : actualise les tables liées à un classeur **si** le fichier a été modifié
 * ailleurs, et rien d'autre.
 *
 * La décision appartient à [com.ric.scantoutv5.wo.SyncProbe] : si les métadonnées du fichier
 * n'ont pas bougé, aucun octet du classeur n'est lu et la base reste telle quelle. Le
 * rechargement lui-même passe par [SyncRunner], qui réutilise le mapping mémorisé et
 * l'upsert de l'import manuel — mêmes garanties, aucune suppression de ligne.
 *
 * Le lancement ne bloque jamais l'affichage : le contrôle part en arrière-plan et ne parle
 * que s'il y a quelque chose à dire.
 */
@Composable
fun SyncLaunchCheck() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val outcomes = runCatching {
            withContext(Dispatchers.IO) { SyncRunner.runAll(context) }
        }.getOrElse { emptyList() }
        runCatching { SyncRunner.summary(outcomes) }?.getOrNull()?.let { AppToast.post(it) }
    }
}
