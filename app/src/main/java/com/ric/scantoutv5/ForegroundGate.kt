package com.ric.scantoutv5

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * Priorité utilisateur → traitements de fond.
 *
 * Exigence produit (Ric, 10/12) : **tout** le traitement NDF/fond tourne en arrière-plan, en
 * priorité basse, et **se met en pause** dès qu'une capture est en cours de traitement ou qu'une
 * capture est ouverte — le contrôle de la capture ouverte est prioritaire sur le fond.
 *
 * Fonctionnement : les sections « priorité utilisateur » ([enter] / `leave`) incrémentent un
 * compteur. Les consommateurs de fond ([NdfAuto.detectionScope], [BackgroundWork]) appellent
 * [awaitResume] (coroutine) ou [awaitResumeBlocking] (thread bloquant) avant de démarrer un job :
 * ils attendent que le compteur retombe à 0.
 *
 * Deux garde-fous :
 * - l'attente est **bornée** ([TIMEOUT_MS]) : une section oubliée ne bloque pas le fond
 *   indéfiniment, on reprend en le signalant dans le log ;
 * - le compteur est un [AtomicInteger] : aucune course entre thread UI, thread `ndf-detect` et
 *   thread `scantout-bg`.
 *
 * Ce n'est pas une préemption : un OCR ML Kit déjà lancé n'est pas interrompu au milieu (l'API ne
 * l'expose pas) ; la pause s'applique **entre** les jobs et entre les étapes d'un même job. C'est
 * suffisant ici : le coût mesuré est dans la sérialisation des jobs, pas dans une étape unique.
 */
object ForegroundGate {

    /** Durée maximale d'attente avant de reprendre malgré la priorité utilisateur. */
    const val TIMEOUT_MS = 10_000L

    private val sections = AtomicInteger(0)

    /** Vrai quand une section prioritaire est ouverte (capture en cours / capture ouverte). */
    val actif: Boolean get() = sections.get() > 0

    /**
     * Ouvre une section prioritaire. Le lambda retourné la referme ; il est idempotent (un double
     * appel ne décrémente qu'une fois) pour survivre aux doubles `onDispose`.
     */
    fun enter(tag: String): () -> Unit {
        val n = sections.incrementAndGet()
        Log.d("ScantoutBg", "priorité utilisateur ON ($tag, sections=$n)")
        var closed = false
        return {
            if (!closed) {
                closed = true
                val m = sections.decrementAndGet()
                Log.d("ScantoutBg", "priorité utilisateur OFF ($tag, sections=$m)")
            }
        }
    }

    /** Attend (version suspendue) que la priorité utilisateur soit rendue au fond. */
    suspend fun awaitResume(tag: String) {
        if (!actif) return
        Log.i("ScantoutBg", "$tag en pause : contrôle de capture prioritaire")
        val t0 = SystemClock.elapsedRealtime()
        withTimeoutOrNull(TIMEOUT_MS) { while (actif) delay(20) }
        Log.i("ScantoutBg", "$tag reprise (attente ${SystemClock.elapsedRealtime() - t0}ms)")
    }

    /** Attend (version bloquante, pour un thread dédié au fond) que la priorité soit rendue. */
    fun awaitResumeBlocking(tag: String) {
        if (!actif) return
        Log.i("ScantoutBg", "$tag en pause : contrôle de capture prioritaire")
        val t0 = SystemClock.elapsedRealtime()
        while (actif && SystemClock.elapsedRealtime() - t0 < TIMEOUT_MS) {
            try {
                Thread.sleep(20)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        Log.i("ScantoutBg", "$tag reprise (attente ${SystemClock.elapsedRealtime() - t0}ms)")
    }
}

/**
 * Déclare une section prioritaire tant que ce composable est à l'écran : tout le fond (NDF,
 * [BackgroundWork]) attend sa fermeture.
 */
@Composable
fun ForegroundPriority(tag: String, enabled: Boolean = true) {
    DisposableEffect(tag, enabled) {
        val leave = if (enabled) ForegroundGate.enter(tag) else null
        onDispose { leave?.invoke() }
    }
}
