package com.ric.scantoutv5

// Critères PURS du verrou de cible (accroche progressive) — aucun rendu, aucun OpenCV.
// Portés depuis wt/p0-ocv-af (lot P0.1), la partie AF est écartée volontairement.

import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Critères purs du verrou de cible (doc byte). Trois propriétés :
 *  - appariement cyclique des sommets (le 1er sommet d'un contour est arbitraire) ;
 *  - stabilité inter-frames (le quad ne glisse pas d'une frame à l'autre) ;
 *  - surface minimale (évite un verrou sur un contour lointain minuscule).
 */
object LockStability {

    /** Réordonne [cand] pour minimiser la distance à [prev]. */
    fun alignCyclic(prev: List<Pt>, cand: List<Pt>): List<Pt> {
        if (prev.size != 4 || cand.size != 4) return cand
        var best = cand
        var bestD = Float.MAX_VALUE
        for (shift in 0..3) {
            var d = 0f
            for (i in 0 until 4) d += dist(prev[i], cand[(i + shift) % 4])
            if (d < bestD) { bestD = d; best = List(4) { i -> cand[(i + shift) % 4] } }
        }
        return best
    }

    fun dist(a: Pt, b: Pt): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    /** Déplacement moyen des sommets appariés cycliquement. */
    fun meanVertexDist(a: List<Pt>, b: List<Pt>): Float {
        val n = minOf(a.size, b.size)
        if (n == 0) return Float.MAX_VALUE
        var d = 0f
        for (i in 0 until n) d += dist(a[i], b[i])
        return d / n
    }

    /**
     * Déplacement moyen sur les [pairs] dernières paires consécutives de [history]
     * (chronologique, le plus récent en dernier). [Float.MAX_VALUE] si l'historique est trop court.
     */
    fun meanDispOver(history: List<List<Pt>>, pairs: Int): Float {
        if (pairs <= 0 || history.size < pairs + 1) return Float.MAX_VALUE
        val from = history.size - pairs - 1
        var sum = 0f
        for (i in from until history.size - 1) {
            val prev = history[i]
            sum += meanVertexDist(prev, alignCyclic(prev, history[i + 1]))
        }
        return sum / pairs
    }

    /** Quad stable : historique suffisant et déplacement moyen < [maxRatio] × diagonale. */
    fun isStable(history: List<List<Pt>>, diag: Float, pairs: Int, maxRatio: Float): Boolean {
        if (diag <= 0f) return false
        val d = meanDispOver(history, pairs)
        return d != Float.MAX_VALUE && d < diag * maxRatio
    }

    /** Surface du quad rapportée à celle de la trame (0..1). */
    fun areaRatio(quad: List<Pt>, w: Int, h: Int): Float {
        if (w <= 0 || h <= 0 || quad.size < 3) return 0f
        var a = 0.0
        for (i in quad.indices) {
            val p = quad[i]
            val q = quad[(i + 1) % quad.size]
            a += p.x.toDouble() * q.y - q.x.toDouble() * p.y
        }
        return (kotlin.math.abs(a) / 2.0 / (w.toDouble() * h.toDouble())).toFloat()
    }

    fun diag(w: Int, h: Int): Float = hypot(w.toDouble(), h.toDouble()).toFloat()
}
