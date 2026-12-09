package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * Couche gyro du tracker (P1.4/P1.5) : horizon borné à 150 ms, fondu de sortie, réinjection du
 * résidu et garde d'outlier — sans jamais toucher aux seuils de [OverlayTrackerTest] (rotator null
 * ⇒ comportement strictement identique, ce que ces mêmes 6 tests continuent de vérifier).
 *
 * Le projecteur utilisé est volontairement SÉPARÉ de la projection réelle : une rotation de
 * [rate] rad/s autour du centre de la vue, en px écran. Le tracker est ainsi testé sur son propre
 * contrat (quelle amplitude il demande, à quel instant), et la géométrie `K·ΔR·K⁻¹` est couverte
 * séparément par [GyroProjectorTest].
 */
class OverlayTrackerGyroTest {

    private val viewW = 1440f
    private val viewH = 810f

    /** Quad 120×120 centré à (720, 405) : à 0 px du centre, aucune rotation ne le déplacerait. */
    private fun quad() = floatArrayOf(
        840f, 285f,
        840f, 525f,
        1080f, 525f,
        1080f, 285f
    )

    /** Source de rotation synthétique : [rate] rad/s autour de z, linéaire en temps. */
    private class FakeSource(private val rate: Float) : RotationSource {
        var maxQueriedNs = 0L
        override fun rotationBetween(fromNs: Long, toNs: Long): FloatArray {
            maxQueriedNs = maxOf(maxQueriedNs, toNs - fromNs)
            return floatArrayOf(0f, 0f, rate * (toNs - fromNs) / 1e9f)
        }
    }

    /** Projecteur synthétique : rotation 2D exacte du quad autour du centre de la vue. */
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

    private fun tracker(rate: Float = 0.5f): Pair<OverlayTracker, FakeSource> {
        val t = OverlayTracker()
        val src = FakeSource(rate)
        t.viewWidthPx = viewW
        t.rotationSource = src
        t.projector = RotProjector(viewW / 2f, viewH / 2f)
        return t to src
    }

    @Test
    fun `la rotation est appliquee au quad des le premier echantillon`() {
        val (t, _) = tracker()
        val t0 = 1_000_000_000L
        t.onFrame(quad(), t0)
        // 50 ms plus tard : 0,5 rad/s × 0,05 s = 0,025 rad ⇒ le coin TL (120,120 du centre)
        // tourne d'environ 120·0,025 ≈ 3 px vers la droite.
        val out = t.sample(t0 + 50_000_000L)
        assertNotNull(out)
        val dx = out!!.x[0] - quad()[0]
        assertTrue("le quad doit avoir tourné : Δx=$dx", dx > 1.5f)
        assertTrue("amplitude attendue ≈ 3 px : Δx=$dx", dx < 4.5f)
    }

    @Test
    fun `au-dela de 150 ms la gyro n est plus appliquee`() {
        val (t, src) = tracker()
        val t0 = 1_000_000_000L
        t.onFrame(quad(), t0)
        val out = t.sample(t0 + 400_000_000L)
        assertNotNull(out)
        for (i in 0 until 8) assertEquals("axe $i figé", quad()[i], out!!.x[i], 0.01f)
        assertEquals("aucune fenêtre au-delà de l'horizon", 0L, if (src.maxQueriedNs > 150_000_000L) 1L else 0L)
    }

    @Test
    fun `fondu de sortie sur les 40 dernieres ms`() {
        // À 130 ms du recalage, il reste (150−130)/40 = 50 % de l'amplitude ; la rotation pleine
        // vaudrait 0,5 rad/s × 0,130 s = 0,065 rad, on attend ≈ 0,0325 rad.
        val (t, _) = tracker()
        val t0 = 1_000_000_000L
        t.onFrame(quad(), t0)
        val out = t.sample(t0 + 130_000_000L)!!
        val full = RotProjector(viewW / 2f, viewH / 2f).project(quad(), floatArrayOf(0f, 0f, 0.5f * 0.130f))
        val mid = RotProjector(viewW / 2f, viewH / 2f).project(quad(), floatArrayOf(0f, 0f, 0.5f * 0.130f * 0.5f))
        val dFull = kotlin.math.hypot(full[0] - quad()[0], full[1] - quad()[1])
        val dMid = kotlin.math.hypot(mid[0] - quad()[0], mid[1] - quad()[1])
        val dOut = kotlin.math.hypot(out.x[0] - quad()[0], out.x[1] - quad()[1])
        assertTrue("amplitude non fondue : $dOut (pleine=$dFull, moitié=$dMid)", kotlin.math.abs(dOut - dMid) < kotlin.math.abs(dOut - dFull))
    }

    @Test
    fun `le residu du recalage est reinjecte puis s eteint`() {
        val (t, _) = tracker(rate = 0f)
        val t0 = 1_000_000_000L
        t.onFrame(quad(), t0)
        t.sample(t0 + 20_000_000L)
        // Nouvelle mesure décalée de 30 px : le cadre ne doit PAS sauter instantanément, il rejoint
        // la mesure en ~40 ms (τ).
        val moved = quad().let { q -> FloatArray(8) { q[it] + 30f } }
        t.onFrame(moved, t0 + 40_000_000L)
        val just = t.sample(t0 + 45_000_000L)!!
        var late = just
        var tt = t0 + 45_000_000L
        var detectAt = t0 + 45_000_000L
        repeat(20) {
            tt += 16_666_667L
            // Cadence de détection RÉELLE (20 fps) : la cible converge vers +30 px et finit par
            // dépasser la zone morte (P2 : entrée 10 px). Un seul frame ne suffisait plus à faire
            // bouger le cadre, ce qui est exactement le comportement voulu du nouvel aimant.
            if (tt - detectAt >= 50_000_000L) {
                detectAt = tt
                t.onFrame(moved, tt)
            }
            late = t.sample(tt)!!
        }
        val dJust = just.x[0] - quad()[0]
        val dLate = late.x[0] - quad()[0]
        // Aucune marche d'escalier : le cadre reste où il était (résidu = écart prédiction/cible).
        assertTrue("saut instantané au recalage : $dJust", kotlin.math.abs(dJust) < 5f)
        // Puis il rejoint la mesure selon le gain de lissage à l'arrêt (0,30 × 30 px ≈ 9 px) : le
        // point vérifié est que le résidu S'ÉTEINT, pas que la mesure est suivie d'un coup.
        assertTrue("le cadre doit finir par rejoindre la mesure : $dLate", dLate > 7f)
    }

    @Test
    fun `une mesure aberrante est rejetee quand la gyro projette`() {
        val (t, _) = tracker(rate = 0f)
        val t0 = 1_000_000_000L
        var now = t0
        // 6 frames stables : construit l'historique de résidus (médiane ≈ 0).
        for (i in 0 until 6) {
            t.onFrame(quad(), now)
            t.sample(now + 5_000_000L)
            now += 20_000_000L
        }
        val before = t.sample(now)!!
        // Saut aberrant de 400 px : rejeté (le cadre ne bouge pas).
        val jumped = FloatArray(8) { quad()[it] + 400f }
        t.onFrame(jumped, now + 10_000_000L)
        val after = t.sample(now + 15_000_000L)!!
        for (i in 0 until 8) assertEquals("axe $i ne doit pas sauter", before.x[i], after.x[i], 0.01f)
        // Anti-blocage : 8 rejets consécutifs ⇒ la mesure redevient maître et le cadre repart.
        var t1 = now + 20_000_000L
        repeat(9) {
            t.onFrame(jumped, t1)
            t1 += 20_000_000L
        }
        val resumed = t.sample(t1)!!
        assertTrue("le tracker reste bloqué sur un rejet permanent", resumed.x[0] > before.x[0] + 1f)
    }

    @Test
    fun `sans source de rotation le tracker ignore le projecteur`() {
        val t = OverlayTracker()
        t.projector = RotProjector(viewW / 2f, viewH / 2f)   // présent mais sans source
        val t0 = 1_000_000_000L
        t.onFrame(quad(), t0)
        val out = t.sample(t0 + 50_000_000L)!!
        for (i in 0 until 8) assertEquals("axe $i", quad()[i], out.x[i], 0.01f)
    }
}
