package com.ric.scantoutv5

import kotlin.math.hypot

/**
 * P5 — Gestes de l'overlay OCV, isolés de Compose pour être testables (aucune dépendance UI).
 *
 * Décisions Ric du 10/12 appliquées ici :
 *  - long press ≈ 450 ms sur le quad = GEL/DÉGEL de l'overlay (pas d'AE lock) ;
 *  - le tap n'est PAS touché (S1 conservé : un geste = une intention, tap différé) ;
 *  - 2 doigts = pincement-zoom conservé (aucun masquage) ;
 *  - pas de trait, pas de geste supplémentaire.
 */
object OverlayGesture {
    /** Durée d'appui avant bascule gel/dégel (ms). */
    const val LONG_PRESS_MS = 450L

    /**
     * Cible tactile minimale (dp). Material recommande 48 dp ; on garantit au moins 44 dp, comme
     * demandé par la fiche. Un quad plus fin que ça (document très allongé, vue quasi de face) reste
     * donc atteignable au doigt.
     */
    const val MIN_TOUCH_DP = 44f

    /** Distance (px) d'un point à un segment. */
    fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val vx = bx - ax
        val vy = by - ay
        val len2 = vx * vx + vy * vy
        if (len2 <= 1e-6f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * vx + (py - ay) * vy) / len2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * vx), py - (ay + t * vy))
    }

    /**
     * Hit-test du long press sur le quad AFFICHÉ : le doigt est pris en compte s'il est DANS le quad,
     * ou à moins de [MIN_TOUCH_DP]/2 × densité d'un de ses bords — ainsi la cible tactile a au moins
     * 44 dp d'épaisseur même sur un bord, sans transformer tout l'écran en zone de gel.
     *
     * @param density densité de l'écran (px = dp × density), fournie par LocalDensity.
     */
    fun hitsQuad(quad: List<Pt>, x: Float, y: Float, density: Float): Boolean {
        if (quad.size != 4) return false
        if (DocGeometry.pointInPolygon(Pt(x, y), quad)) return true
        val band = (MIN_TOUCH_DP / 2f) * density
        for (i in 0 until 4) {
            val a = quad[i]
            val b = quad[(i + 1) % 4]
            if (distToSegment(x, y, a.x, a.y, b.x, b.y) <= band) return true
        }
        return false
    }
}

/**
 * Indicateur « droit » de l'horizon gyro (P5.2) — logique d'hystérésis + temporisation, hors UI.
 *
 * L'angle vient de `horizonTilt` (déjà lissé et dépliés côté capteur de gravité). Un indicateur de
 * niveau qui clignote est pire qu'aucun indicateur : on exige donc
 *  1. une hystérésis entrée [enterDeg] / sortie [exitDeg] (un bruit de ±0,5° ne fait pas osciller
 *     l'état) ;
 *  2. un maintien de [dwellMs] sous [enterDeg] avant d'annoncer « DROIT » — pas de faux positif sur
 *     un passage transitoire de la verticale.
 *
 * Aucun état n'est publié quand le téléphone est à plat (angle indisponible) : l'appelant remet à
 * zéro via [reset].
 */
class RightIndicator(
    private val enterDeg: Float = 1.0f,
    private val exitDeg: Float = 2.0f,
    private val dwellMs: Long = 200L
) {
    /** true = le téléphone est jugé DROIT (angle tenu sous [enterDeg] pendant [dwellMs]). */
    var isRight = false
        private set

    private var sinceMs = -1L

    /** @param absDeg écart absolu à l'horizontale, en degrés. @return [isRight]. */
    fun update(absDeg: Float, nowMs: Long): Boolean {
        if (absDeg.isNaN()) { reset(); return isRight }
        if (absDeg <= enterDeg) {
            if (sinceMs < 0L) sinceMs = nowMs
            if (nowMs - sinceMs >= dwellMs) isRight = true
        } else if (absDeg > exitDeg) {
            isRight = false
            sinceMs = -1L
        }
        // Entre enterDeg et exitDeg : on CONSERVE l'état (hystérésis, pas de clignotement).
        return isRight
    }

    fun reset() {
        isRight = false
        sinceMs = -1L
    }
}
