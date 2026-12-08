package com.ric.scantoutv5

import android.os.SystemClock
import android.util.Log
import java.util.Locale

/**
 * Mesure de bout en bout de la chaîne OCV (protocole M1/M2 de la revue t_cb54c990).
 *
 * Quatre segments, tous horodatés en [SystemClock.elapsedRealtimeNanos] (même base que
 * `ImageProxy.imageInfo.timestamp` et que `withFrameNanos`, donc directement soustractibles) :
 *  - [K.IMG]  image capturée → entrée de `analyze()` (attente CameraX / backpressure)
 *  - [K.COST] coût de l'analyse (entrée → fin de `analyze()`)
 *  - [K.MAIN] fin d'analyse → livraison sur le thread principal (file du Handler)
 *  - [K.DRAW] livraison → premier dessin de l'overlay (attente de vsync + composition)
 *
 * Une ligne `lat …` est publiée toutes les [WINDOW_MS] sur le tag `ScantoutDoc` : cadence
 * mesurée (fps) + p50/p95 de chaque segment. Coût : quelques additions par image, aucune
 * allocation hors des listes de la fenêtre (vidées à chaque publication).
 */
object DocLatency {
    enum class K { IMG, COST, MAIN, DRAW }

    private const val TAG = "ScantoutDoc"
    private const val WINDOW_MS = 2_000L
    private const val CAP_MS = 5_000L      // au-delà : valeur aberrante (horloge/image périmée)

    private val buckets = Array(K.entries.size) { ArrayList<Long>(256) }
    private var analyzed = 0
    private var windowStart = SystemClock.elapsedRealtime()

    /** Enregistre un segment [startNs] → [endNs]. Silencieux hors bornes. */
    fun add(k: K, startNs: Long, endNs: Long) {
        val ms = (endNs - startNs) / 1_000_000L
        if (ms < 0L || ms > CAP_MS) return
        synchronized(this) { buckets[k.ordinal].add(ms) }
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
        synchronized(this) {
            if (now - windowStart < WINDOW_MS) return
            if (analyzed == 0 && buckets.all { it.isEmpty() }) { windowStart = now; return }
            n = analyzed
            fps = analyzed * 1000f / (now - windowStart).coerceAtLeast(1L)
            snap = Array(buckets.size) { buckets[it].toLongArray().also { a -> buckets[it].clear() } }
            analyzed = 0
            windowStart = now
        }
        Log.d(
            TAG,
            String.format(
                Locale.US,
                "lat fps=%.1f | img->an %s | cout %s | an->main %s | main->draw %s",
                fps, fmt(snap[K.IMG.ordinal]), fmt(snap[K.COST.ordinal]),
                fmt(snap[K.MAIN.ordinal]), fmt(snap[K.DRAW.ordinal])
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
}
