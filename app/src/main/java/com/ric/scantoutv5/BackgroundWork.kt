package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Couleur

import android.os.Process
import android.util.Log
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.util.concurrent.Executors

/**
 * File unique basse priorité pour les traitements de fond (compression, OCR sync, rétro-balayage).
 * Sérialisée : un seul job à la fois, thread THREAD_PRIORITY_LOWEST.
 * [active] = nombre de jobs en cours (0/1 en pratique) — observé par [BackgroundWorkBadge].
 *
 * Chaque job soumis attend la fin de la priorité utilisateur ([ForegroundGate]) : une capture en
 * cours de traitement ou une capture ouverte passe avant tout traitement de fond (exigence Ric
 * 10/12). `run()` reste immédiat : les appelants inline sont déjà dans un chemin utilisateur.
 */
object BackgroundWork {
    val active = mutableIntStateOf(0)

    private val exec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "scantout-bg").apply { priority = Thread.MIN_PRIORITY }
    }

    /** Soumet un job bloquant sur le thread basse priorité (mis en pause si l'utilisateur contrôle). */
    fun submit(tag: String, work: () -> Unit) {
        exec.execute {
            ForegroundGate.awaitResumeBlocking(tag)
            run(tag, work)
        }
    }

    /** Exécute [work] en comptant le job (pour les appelants déjà sur un thread/coroutine). */
    fun <T> run(tag: String, work: () -> T): T {
        begin(tag)
        val t0 = System.currentTimeMillis()
        try {
            return work()
        } finally {
            end(tag, System.currentTimeMillis() - t0)
        }
    }

    fun begin(tag: String) {
        active.intValue += 1
        Log.i("ScantoutWork", "$tag start (actifs=${active.intValue})")
    }

    fun end(tag: String, elapsedMs: Long? = null) {
        active.intValue = (active.intValue - 1).coerceAtLeast(0)
        Log.i("ScantoutWork", "$tag done${elapsedMs?.let { " in ${it}ms" } ?: ""} (actifs=${active.intValue})")
    }
}

/** Badge « carte mémoire » : visible (alpha pulsant) uniquement quand un traitement de fond tourne. */
@Composable
fun BackgroundWorkBadge(modifier: Modifier = Modifier) {
    val count = BackgroundWork.active.intValue
    if (count <= 0) return
    val transition = rememberInfiniteTransition(label = "bgwork")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bgwork-alpha"
    )

    Icon(
        Icons.Outlined.SdCard,
        contentDescription = "Traitement en arrière-plan",
        tint = Couleur.primary,
        modifier = modifier.size(22.dp).alpha(alpha)
    )
}
