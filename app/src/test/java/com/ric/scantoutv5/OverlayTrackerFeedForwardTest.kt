package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * P7 — feed-forward gyro : rotation mesurée extrapolée sur l'horizon NON couvert par la couche
 * gyro P1, appliquée comme correction angulaire bornée (±15°) sur la géométrie affichée.
 *
 * Le projecteur utilisé est synthétique (rotation 2D exacte autour du centre de la vue), comme dans
 * [OverlayTrackerGyroTest] : le tracker est testé sur son contrat, la géométrie `K·ΔR·K⁻¹` ayant
 * déjà ses propres tests. Le banc mesure en plus le GAIN d'erreur par coin contre une vérité
 * synthétique (quad tournant à ω constant), A/B à entrée identique.
 */
class OverlayTrackerFeedForwardTest {

    private val viewW = 1440f
    private val viewH = 810f
    private val cx = viewW / 2f
    private val cy = viewH / 2f

    /** Quad 200×200 centré : coins à r ≈ 141 px du centre de la vue. */
    private fun quad(): FloatArray = floatArrayOf(
        cx - 100f, cy - 100f,
        cx - 100f, cy + 100f,
        cx + 100f, cy + 100f,
        cx + 100f, cy - 100f
    )

    /** Vérité : quad de base tourné de [a] rad autour du centre de la vue. */
    private fun truth(a: Float): FloatArray {
        val c = cos(a); val s = sin(a)
        return FloatArray(8) { i ->
            val x = quad()[(i / 2) * 2] - cx
            val y = quad()[(i / 2) * 2 + 1] - cy
            if (i % 2 == 0) cx + c * x - s * y else cy + s * x + c * y
        }
    }

    /** Gyro synthétique : [rate] rad/s autour de z, linéaire en temps (passé ET futur demandés). */
    private class FakeSource(private val rate: Float) : RotationSource {
        override fun rotationBetween(fromNs: Long, toNs: Long): FloatArray? =
            floatArrayOf(0f, 0f, rate * (toNs - fromNs) / 1e9f)
    }

    private class RotProjector(private val cx: Float, private val cy: Float) : QuadProjector {
        override fun project(quadScreen: FloatArray, rvRaw: FloatArray): FloatArray {
            val a = rvRaw[2]
            val c = cos(a); val s = sin(a)
            return FloatArray(8) { i ->
                val x = quadScreen[(i / 2) * 2] - cx
                val y = quadScreen[(i / 2) * 2 + 1] - cy
                if (i % 2 == 0) cx + c * x - s * y else cy + s * x + c * y
            }
        }
    }

    private fun tracker(rate: Float, ff: Boolean): OverlayTracker {
        val t = OverlayTracker()
        t.viewWidthPx = viewW
        t.viewHeightPx = viewH
        t.predictionLatencyMs = 150f
        t.rotationSource = FakeSource(rate)
        t.projector = RotProjector(cx, cy)
        t.gyroFeedForward = ff
        return t
    }

    /**
     * Joue 1,2 s de rotation à [rate] rad/s : détections à 30 fps (mesure = vérité à l'instant de
     * prise de vue, sans bruit) + rendu à 60 Hz. Renvoie l'erreur moyenne absolue par coordonnée
     * (px) entre le quad DESSINÉ et la vérité à `draw + latence` (modèle de référence de P6).
     */
    private fun run(rate: Float, ff: Boolean): Float {
        val t = tracker(rate, ff)
        var now = 1_000_000_000L
        val half = 16_666_667L
        var errSum = 0.0
        var errN = 0
        for (f in 0 until 36) {
            t.onFrame(truth(rate * ((now - 1_000_000_000L) / 1e9f)), now)
            repeat(2) {
                now += half
                val out = t.sample(now)
                if (out != null && f > 18) {   // on ignore la convergence initiale
                    val ref = truth(rate * ((now - 1_000_000_000L) / 1e9f + 0.150f))
                    for (i in 0 until 8) errSum += kotlin.math.abs(out.x[i] - ref[i])
                    errN += 8
                }
            }
        }
        return (errSum / errN).toFloat()
    }

    @Test
    fun `a vitesse angulaire nulle le feed-forward ne touche a rien`() {
        // Même gyro des deux côtés (rotation nulle), seul l'interrupteur P7 change : la sortie doit
        // être rigoureusement identique.
        val a = tracker(rate = 0f, ff = true)
        val b = tracker(rate = 0f, ff = false)
        var now = 1_000_000_000L
        var xx = 100f
        for (f in 0 until 40) {
            val q = FloatArray(8) { i -> quad()[i] + if (i % 2 == 0) xx else 0f }
            a.onFrame(q, now); b.onFrame(q, now)
            repeat(2) {
                now += 16_666_667L
                val oa = a.sample(now)!!; val ob = b.sample(now)!!
                for (i in 0 until 8) assertEquals("coin $i", oa.x[i], ob.x[i], 1e-3f)
            }
            xx += 6f
        }
    }

    @Test
    fun `sous le seuil de vitesse angulaire le comportement reste celui de P6`() {
        val q = truth(0f)
        val t = tracker(rate = 0.2f, ff = true)   // 0,2 rad/s < FF_RATE_MIN (0,6)
        val t0 = 1_000_000_000L
        t.onFrame(q, t0)
        val out = t.sample(t0 + 16_000_000L)!!
        // Aucune correction d'angle : le quad reste celui de la base gyro (rotation 0,2 rad/s sur
        // 16 ms = 0,003 rad ⇒ déplacement < 0,5 px), sans avance angulaire.
        for (i in 0 until 8) assertEquals(q[i], out.x[i], 1.5f)
    }

    @Test
    fun `la correction est bornee a 15 degres meme a vitesse absurde`() {
        // Même entrée, FF on / FF off : l'ÉCART entre les deux est la correction apportée, et il
        // doit rester sous le déplacement qu'induirait une rotation de 15° de la base.
        val q = truth(0f)
        val t0 = 1_000_000_000L
        val on = tracker(rate = 20f, ff = true).apply { onFrame(q, t0) }
        val off = tracker(rate = 20f, ff = false).apply { onFrame(q, t0) }
        val a = on.sample(t0 + 16_000_000L)!!
        val b = off.sample(t0 + 16_000_000L)!!
        val bound = RotProjector(cx, cy).project(q, floatArrayOf(0f, 0f, (15.0 * PI / 180.0).toFloat()))
        val dBound = hypot(bound[0] - q[0], bound[1] - q[1])
        for (i in 0 until 4) {
            val d = hypot(a.x[i * 2] - b.x[i * 2], a.x[i * 2 + 1] - b.x[i * 2 + 1])
            assertTrue("coin $i : correction $d px > borne 15° $dBound px", d <= dBound + 1f)
        }
    }

    @Test
    fun `gain mesure du feed-forward pendant une rotation rapide`() {
        val e1 = run(1.5f, ff = false)
        val e2 = run(1.5f, ff = true)
        val e3 = run(2.5f, ff = false)
        val e4 = run(2.5f, ff = true)
        println(
            String.format(
                java.util.Locale.US,
                "P7 bench (erreur moyenne px/coin, 1,2 s de rotation) : " +
                    "1,5 rad/s P6=%.2f FF=%.2f (%.0f%%) | 2,5 rad/s P6=%.2f FF=%.2f (%.0f%%)",
                e1, e2, 100.0 * (e1 - e2) / e1, e3, e4, 100.0 * (e3 - e4) / e3
            )
        )
        assertTrue("le feed-forward doit réduire l'erreur à 1,5 rad/s : $e1 → $e2", e2 < e1)
        assertTrue("le feed-forward doit réduire l'erreur à 2,5 rad/s : $e3 → $e4", e4 < e3)
    }
}
