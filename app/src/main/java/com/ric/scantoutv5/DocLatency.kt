package com.ric.scantoutv5

import android.os.SystemClock
import android.util.Log
import java.util.Locale

/**
 * Mesure de bout en bout de la chaîne OCV (protocole M1/M2 de la revue t_cb54c990).
 *
 * Tous les segments sont horodatés en [SystemClock.elapsedRealtimeNanos] (même base que
 * `ImageProxy.imageInfo.timestamp` et que `withFrameNanos`, donc directement soustractibles) :
 *  - [K.IMG]  image capturée → entrée de `analyze()` (attente CameraX / backpressure)
 *  - [K.COST] coût de l'analyse (entrée → fin de `analyze()`)
 *  - [K.MAIN] fin d'analyse → livraison sur le thread principal (file du Handler)
 *  - [K.DRAW] livraison → premier dessin de l'overlay (attente de vsync + composition)
 *  - [K.IMGNOW] prise de vue → premier dessin : **la seule mesure de latence perçue**
 *    (les quatre autres sont des segments internes ; leur somme n'est pas la perception).
 *
 * Jitter d'affichage ([addJitter]) : à chaque dessin de l'overlay on pousse le déplacement de
 * chaque coin par rapport au dessin précédent (px écran). La distribution de la fenêtre est
 * publiée dans la MÊME ligne `lat …` (p50/p95 en px) — compteur de debug du plan P0.6 : une
 * scène statique doit rester très basse, et un clamp anti-saut se voit immédiatement ici.
 *
 * Une ligne `lat …` est publiée toutes les [WINDOW_MS] sur le tag `ScantoutDoc` : cadence
 * mesurée (fps) + p50/p95 de chaque segment + jitter. Coût : quelques additions par image,
 * aucune allocation hors des listes de la fenêtre (vidées à chaque publication).
 */
object DocLatency {
    enum class K { IMG, COST, MAIN, DRAW, IMGNOW }

    private const val TAG = "ScantoutDoc"
    private const val WINDOW_MS = 2_000L
    private const val CAP_MS = 5_000L      // au-delà : valeur aberrante (horloge/image périmée)
    private const val JIT_CAP = 1024       // ~2 s à 120 Hz × 4 coins
    private const val JIT_MAX_PX = 500f    // au-delà : saut/erreur, pas du jitter

    private val buckets = Array(K.entries.size) { ArrayList<Long>(256) }
    private var analyzed = 0
    private var windowStart = SystemClock.elapsedRealtime()

    // Ring primitive : le jitter arrive à la cadence de dessin (jusqu'à 120 Hz), on évite le boxing.
    private val jitter = FloatArray(JIT_CAP)
    private var jitterN = 0
    private var jitterIdx = 0

    // États d'affichage de l'overlay (P2.1) : nombre d'échantillons par état + nombre de
    // TRANSITIONS dans la fenêtre ⇒ transitions/min sur les 5 scènes du protocole §8.
    private val stateCounts = IntArray(3)
    private var stateTransitions = 0
    private var lastState = -1

    /** Échantillon d'état d'affichage ([OverlayTracker.State].ordinal) : 0 LOCKED, 1 COASTING, 2 LOST. */
    fun overlayState(state: Int) {
        if (state < 0 || state >= stateCounts.size) return
        synchronized(this) {
            stateCounts[state]++
            if (lastState >= 0 && state != lastState) stateTransitions++
            lastState = state
        }
    }

    /** Enregistre un segment [startNs] → [endNs]. Silencieux hors bornes. */
    fun add(k: K, startNs: Long, endNs: Long) {
        if (startNs <= 0L) return
        val ms = (endNs - startNs) / 1_000_000L
        if (ms < 0L || ms > CAP_MS) return
        synchronized(this) { buckets[k.ordinal].add(ms) }
    }

    /** Déplacement d'un coin entre deux dessins consécutifs (px écran), pour le p95 de jitter. */
    fun addJitter(px: Float) {
        if (px < 0f || px > JIT_MAX_PX) return
        synchronized(this) {
            jitter[jitterIdx] = px
            jitterIdx = (jitterIdx + 1) % JIT_CAP
            if (jitterN < JIT_CAP) jitterN++
        }
    }

    /** Compte une image effectivement analysée (pour la cadence). */
    fun frameAnalyzed() {
        synchronized(this) { analyzed++ }
    }

    /** Publie la fenêtre si elle est échue (appelé sur le thread d'analyse). */
    fun maybeLog() {
        val now = SystemClock.elapsedRealtime()
        val n: Int
        val fps: Float
        val snap: Array<LongArray>
        val jit: FloatArray
        val st: IntArray
        val tr: Int
        synchronized(this) {
            if (now - windowStart < WINDOW_MS) return
            if (analyzed == 0 && buckets.all { it.isEmpty() } && jitterN == 0 && stateTransitions == 0) { windowStart = now; return }
            n = analyzed
            fps = analyzed * 1000f / (now - windowStart).coerceAtLeast(1L)
            snap = Array(buckets.size) { buckets[it].toLongArray().also { a -> buckets[it].clear() } }
            jit = jitter.copyOf(jitterN)
            st = stateCounts.copyOf()
            tr = stateTransitions
            stateCounts.fill(0)
            stateTransitions = 0
            lastState = -1
            jitterN = 0
            jitterIdx = 0
            analyzed = 0
            windowStart = now
        }
        Log.d(
            TAG,
            String.format(
                Locale.US,
                "lat fps=%.1f | img->an %s | cout %s | an->main %s | main->draw %s | image->draw %s | jitter %s px | etats L%d/C%d/P%d tx%d",
                fps, fmt(snap[K.IMG.ordinal]), fmt(snap[K.COST.ordinal]),
                fmt(snap[K.MAIN.ordinal]), fmt(snap[K.DRAW.ordinal]),
                fmt(snap[K.IMGNOW.ordinal]), fmtJitter(jit),
                st[0], st[1], st[2], tr
            )
        )
    }

    /** `p50/p95 (n)` ou `-` si aucun échantillon. */
    private fun fmt(a: LongArray): String {
        if (a.isEmpty()) return "-"
        a.sort()
        val p50 = a[(a.size * 0.50).toInt().coerceAtMost(a.size - 1)]
        val p95 = a[(a.size * 0.95).toInt().coerceAtMost(a.size - 1)]
        return "$p50/$p95 (${a.size})"
    }

    /** `p50/p95 (n)` en px, une décimale, ou `-` si aucun échantillon. */
    private fun fmtJitter(a: FloatArray): String {
        if (a.isEmpty()) return "-"
        a.sort()
        val p50 = a[(a.size * 0.50).toInt().coerceAtMost(a.size - 1)].toDouble()
        val p95 = a[(a.size * 0.95).toInt().coerceAtMost(a.size - 1)].toDouble()
        return String.format(Locale.US, "%.1f/%.1f (%d)", p50, p95, a.size)
    }
}
