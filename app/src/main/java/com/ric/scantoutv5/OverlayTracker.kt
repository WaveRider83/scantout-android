package com.ric.scantoutv5

import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Suivi temporel d'un quad pour un rendu "aimanté" :
 * - mesure la vitesse de chaque coin à chaque détection (EMA),
 * - extrapole la position entre deux détections (leads caméra limité à 150 ms),
 * - lisse par ressort à amortissement critique (k=260) → aucun overshoot, zéro vibration,
 * - sur perte de détection : maintien 150 ms puis fondu sur 250 ms, puis abandon.
 *
 * Toutes les coordonnées sont en pixels d'écran, horodatage en nanoTime.
 */
class OverlayTracker {
    class Out(val x: FloatArray, val alpha: Float, val active: Boolean)

    private val target = FloatArray(8)   // dernière détection
    private val vel = FloatArray(8)      // vitesse lissée par coin (px/s)
    private val disp = FloatArray(8)     // position affichée lissée
    private val dispVel = FloatArray(8)  // vitesse du ressort d'affichage
    private var hasTarget = false
    private var dispInit = false
    private var lastDetectNs = 0L
    private var lastSampleNs = 0L
    private var lostNs = -1L

    // Réglages d'amortissement (ajustés terrain)
    private val LEAD_MAX_S = 0.0f       // aucune extrapolation : le magnétisme vient du lissage, pas de l'avance
    private val VEL_EMA_OLD = 0.8f
    private val VEL_CLAMP_OLD = 2500f
    private val VEL_CLAMP = 2500f       // px/s max par axe
    private val TARGET_EMA = 0.35f      // forte inertie : l'aimant résiste au frémissement

    /** Quadri interpolé vers la détection courante, null si rien n'a jamais été vu. */
    fun onFrame(quad: FloatArray?, nowNs: Long) {
        if (quad == null) {
            if (lostNs < 0L) lostNs = nowNs
            return
        }
        if (hasTarget && lastDetectNs != 0L) {
            val dt = (nowNs - lastDetectNs) / 1e9
            if (dt > 0.004 && dt < 0.5) {
                for (i in 0 until 8) {
                    val v = (quad[i] - target[i]) / dt.toFloat()
                    vel[i] = (VEL_EMA_OLD * vel[i] + (1f - VEL_EMA_OLD) * v).coerceIn(-VEL_CLAMP, VEL_CLAMP)
                }
            }
        }
        if (hasTarget) {
            for (i in 0 until 8) target[i] = TARGET_EMA * quad[i] + (1f - TARGET_EMA) * target[i]
        } else {
            quad.copyInto(target)
        }
        hasTarget = true
        lostNs = -1L
        lastDetectNs = nowNs
    }

    fun sample(nowNs: Long): Out? {
        if (!hasTarget) return null
        val dt = if (lastSampleNs == 0L) 1f / 120f else ((nowNs - lastSampleNs) / 1e9f).coerceIn(0.001f, 0.05f)
        lastSampleNs = nowNs
        // extrapolation bornée à 150 ms au-delà de la dernière détection
        val lead = min(((nowNs - lastDetectNs) / 1e9f), LEAD_MAX_S)
        val px = FloatArray(8) { target[it] + vel[it] * lead }
        if (!dispInit) {
            px.copyInto(disp)
            for (i in 0 until 8) dispVel[i] = 0f
            dispInit = true
        } else {
            val k = 200f
            val c = 2f * sqrt(k)
            // Zone de verrouillage « aimant » : si tous les axes sont à moins de 4 px de la cible
            // et que le ressort bouge lentement, on colle exactement (plus de frémissement résiduel).
            var closeAll = true
            for (i in 0 until 8) {
                if (kotlin.math.abs(px[i] - disp[i]) >= 6f || kotlin.math.abs(dispVel[i]) >= 30f) { closeAll = false; break }
            }
            if (closeAll) {
                px.copyInto(disp)
                for (i in 0 until 8) dispVel[i] = 0f
            } else {
                for (i in 0 until 8) {
                    val a = k * (px[i] - disp[i]) - c * dispVel[i]
                    dispVel[i] += a * dt
                    disp[i] += dispVel[i] * dt
                }
            }
        }
        // fondu sur perte de détection
        var alpha = 1f
        if (lostNs >= 0L) {
            val held = 0.15f
            val fade = 0.25f
            val t = (nowNs - lostNs) / 1e9f
            alpha = when {
                t < held -> 1f
                t < held + fade -> 1f - (t - held) / fade
                else -> { reset(); return null }
            }
        }
        return Out(disp.copyOf(), alpha, lostNs < 0L)
    }

    fun reset() {
        hasTarget = false
        dispInit = false
        lostNs = -1L
        lastDetectNs = 0L
        lastSampleNs = 0L
        target.fill(0f); vel.fill(0f); disp.fill(0f); dispVel.fill(0f)
    }
}
