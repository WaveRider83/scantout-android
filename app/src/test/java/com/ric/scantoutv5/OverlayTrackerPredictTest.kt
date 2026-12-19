package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test

/**
 * P6 — prédiction Kalman par coin (affichage seul).
 *
 * Ces tests vérifient l'effet MESURABLE de la prédiction sur la géométrie dessinée, et surtout ce
 * qu'elle ne doit PAS casser : ni la stabilité à l'arrêt (le bruit de détection ne doit pas être
 * amplifié en frémissement), ni la machine à états d'affichage (LOCKED/COASTING/LOST/RESET).
 */
class OverlayTrackerPredictTest {
    private fun quad(v: Float): FloatArray =
        floatArrayOf(v, v, v + 200f, v, v + 200f, v + 200f, v, v + 200f)

    /** Détections à vitesse constante : x avance de [stepPx] toutes les 33 ms (≈ 30 fps). */
    private fun feedMotion(t: OverlayTracker, startNs: Long, stepPx: Float, frames: Int): Pair<Long, Float> {
        var now = startNs
        var x = 100f
        repeat(frames) {
            t.onFrame(quad(x), now)
            // Rendu à 60 Hz (comme sur device) : le clamp anti-saut de 8 px/échantillon plafonne à
            // 480 px/s, soit bien au-dessus de la vitesse testée.
            repeat(2) {
                now += 16_500_000L
                t.sample(now)
            }
            x += stepPx
        }
        return now to (x - stepPx)   // dernier x MESURÉ
    }

    @Test
    fun `la prediction avance le cadre devant la mesure`() {
        val t = OverlayTracker()
        t.predictionLatencyMs = 150f
        val (now, measuredX) = feedMotion(t, 1_000_000_000L, 10f, 60)   // ≈ 303 px/s
        val out = t.sample(now)!!
        val lead = out.x[0] - measuredX
        assertTrue(
            "le cadre doit être devancé par la prédiction : drawn=${out.x[0]} measured=$measuredX lead=$lead",
            lead > 10f
        )
        assertEquals(OverlayTracker.State.LOCKED, out.state)
        assertTrue(out.active)
    }

    @Test
    fun `latence plus grande = avance plus grande`() {
        val a = OverlayTracker().apply { predictionLatencyMs = 0f }
        val b = OverlayTracker().apply { predictionLatencyMs = 200f }
        val (na, mxA) = feedMotion(a, 1_000_000_000L, 10f, 60)
        val (nb, mxB) = feedMotion(b, 1_000_000_000L, 10f, 60)
        val leadA = a.sample(na)!!.x[0] - mxA
        val leadB = b.sample(nb)!!.x[0] - mxB
        assertEquals(mxA, mxB, 0.01f)
        assertTrue(
            "200 ms doit devancer sensiblement plus que 0 ms : lead0=$leadA lead200=$leadB",
            leadB > leadA + 30f
        )
    }

    @Test
    fun `COASTING - la prediction continue d interpeler au lieu de se figer`() {
        val t = OverlayTracker()
        t.predictionLatencyMs = 150f
        val (now0, _) = feedMotion(t, 1_000_000_000L, 10f, 60)
        // Plus AUCUNE mesure : on reste dans la fenêtre COASTING (150 ms).
        var now = now0
        t.onFrame(null, now)
        val first = t.sample(now)!!
        assertEquals(OverlayTracker.State.COASTING, first.state)
        repeat(4) { now += 16_000_000L; t.sample(now) }
        val last = t.sample(now)!!
        assertEquals(OverlayTracker.State.COASTING, last.state)
        assertTrue(
            "le cadre doit avancer pendant le COASTING : first=${first.x[0]} last=${last.x[0]}",
            last.x[0] - first.x[0] > 2f
        )
    }

    @Test
    fun `a l arret la prediction n amplifie pas le bruit de detection`() {
        val t = OverlayTracker()
        t.predictionLatencyMs = 150f
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        var maxDev = 0f
        repeat(40) { i ->
            val d = if (i % 2 == 0) 3f else -3f
            t.onFrame(quad(100f + d), now)
            repeat(3) {
                now += 16_666_667L
                val out = t.sample(now)!!
                maxDev = maxOf(maxDev, kotlin.math.abs(out.x[0] - 100f))
            }
        }
        assertTrue("la prédiction ne doit pas réveiller le bruit au repos (maxDev=$maxDev)", maxDev < 4f)
    }

    @Test
    fun `la prediction ne retarde pas le RESET a 3 s`() {
        val t = OverlayTracker()
        t.predictionLatencyMs = 150f
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(10) { now += 33_000_000L; t.sample(now) }
        t.onFrame(null, now)
        var out: OverlayTracker.Out? = null
        repeat(210) { now += 16_666_667L; out = t.sample(now) }   // > 3,5 s
        assertNull("RESET doit effacer l'overlay malgré la prédiction", out)
    }
}
