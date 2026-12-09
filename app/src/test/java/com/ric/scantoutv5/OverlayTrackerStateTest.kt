package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Phase 2 — machine à états d'affichage, zone morte à hystérésis et double tap.
 *
 * Deux garanties demandées explicitement par Ric sont verrouillées ici :
 *  (a) l'aimant ne réarme JAMAIS le compteur de perte : 2 s sans mesure avec gyro en mouvement
 *      restent COASTING/LOST, le RESET n'arrive qu'à 3 s et seulement sur l'absence de MESURE ;
 *  (b) le double tap rend le cadre net sur le quad tapé et **aucune dérive** ne suit.
 */
class OverlayTrackerStateTest {

    private fun quad(v: Float): FloatArray = floatArrayOf(v, v, v + 10, v, v + 10, v + 10, v, v + 10)

    /** Gyro synthétique : tourne en permanence (le pire cas pour « l'aimant réarme le compteur »). */
    private class SpinningSource : RotationSource {
        override fun rotationBetween(fromNs: Long, toNs: Long): FloatArray =
            floatArrayOf(0f, 0f, 0.8f * (toNs - fromNs) / 1e9f)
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

    // (a) ----------------------------------------------------------------------------------------
    @Test
    fun `2 s sans mesure avec gyro en mouvement - pas de reset premature - reset a 3 s`() {
        val t = OverlayTracker()
        t.viewWidthPx = 1440f
        t.viewHeightPx = 3120f
        t.rotationSource = SpinningSource()
        t.projector = RotProjector(720f, 1560f)
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(30) { now += 16_666_667L; t.sample(now) }

        // Le détecteur perd la mesure. La gyro continue de tourner pendant toute la perte.
        t.onFrame(null, now)
        var out = t.sample(now + 16_666_667L)
        assertNotNull("COASTING : le cadre doit rester affiché", out)
        assertEquals(OverlayTracker.State.COASTING, out!!.state)
        assertEquals("opacité pleine en COASTING", 1f, out.alpha, 0.01f)

        // 2 s sans mesure : toujours affiché — COASTING jusqu'à 150 ms, puis LOST à 60 % — mais
        // JAMAIS effacé, quelle que soit la rotation gyro accumulée.
        var tt = now + 16_666_667L
        while (tt < now + 2_000_000_000L) {
            tt += 16_666_667L
            out = t.sample(tt)
            assertNotNull("reset prématuré à ${(tt - now) / 1_000_000} ms", out)
            val ageS = (tt - now) / 1e9f
            if (ageS < 0.150f) {
                assertEquals(OverlayTracker.State.COASTING, out!!.state)
                assertEquals("opacité pleine en COASTING", 1f, out.alpha, 0.01f)
            } else {
                assertEquals("LOST attendu à ${(tt - now) / 1_000_000} ms", OverlayTracker.State.LOST, out!!.state)
                assertEquals("opacité LOST", 0.6f, out.alpha, 0.01f)
            }
        }

        // 3 s : RESET, plus rien n'est dessiné.
        assertNull("le palier 3 s doit effacer l'overlay", t.sample(now + 3_000_000_001L))
    }

    @Test
    fun `la mesure fraiche ramene LOCKED et rearme le compteur`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(30) { now += 16_666_667L; t.sample(now) }
        t.onFrame(null, now)
        repeat(60) { now += 16_666_667L; t.sample(now) }   // ~1 s de perte
        t.onFrame(quad(100f), now)
        val out = t.sample(now + 16_666_667L)!!
        assertEquals(OverlayTracker.State.LOCKED, out.state)
        assertEquals(1f, out.alpha, 0.01f)
    }

    // (b) ----------------------------------------------------------------------------------------
    @Test
    fun `double tap - retour net sur le quad tape puis zero derive`() {
        val t = OverlayTracker()
        t.viewWidthPx = 1440f
        t.viewHeightPx = 3120f
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }

        // Une correction est EN COURS vers un quad à +60 px quand l'utilisateur double tape.
        t.onFrame(quad(160f), now)
        repeat(3) { now += 16_666_667L; t.sample(now) }

        t.resync()
        val atTap = t.sample(now)!!.x.copyOf()
        assertEquals(OverlayTracker.State.LOCKED, t.sample(now)!!.state)

        // Ensuite la mesure confirme le quad tapé, bruitée de ±3 px à 20 fps.
        var maxDev = 0f
        repeat(30) { i ->
            val d = if (i % 2 == 0) 3f else -3f
            now += 50_000_000L
            t.onFrame(FloatArray(8) { atTap[it] + d }, now)
            repeat(3) {
                now += 16_666_667L
                val out = t.sample(now)!!
                for (k in 0 until 8) maxDev = maxOf(maxDev, abs(out.x[k] - atTap[k]))
            }
        }
        assertTrue("le cadre dérive après le double tap : $maxDev px", maxDev < 1f)
    }

    @Test
    fun `double tap - la correction en cours est annulee, pas poursuivie`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        t.onFrame(quad(160f), now)
        repeat(4) { now += 16_666_667L; t.sample(now) }
        val before = t.sample(now)!!.x.copyOf()
        t.resync()
        // Sans nouvelle mesure, rien ne doit plus bouger : ni le ressort, ni la cible héritée.
        var maxDev = 0f
        repeat(20) {
            now += 16_666_667L
            val out = t.sample(now)!!
            for (k in 0 until 8) maxDev = maxOf(maxDev, abs(out.x[k] - before[k]))
        }
        assertTrue("le cadre continue de courir après le geste : $maxDev px", maxDev < 0.6f)
    }

    // Zone morte à hystérésis (P2.2) --------------------------------------------------------------
    @Test
    fun `zone morte - un ecart sous 10 px ne deplace plus le cadre`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        var maxDev = 0f
        // Bruit de détection de ±8 px à 20 fps (au-dessus de l'ancien SNAP = 8 px dur).
        repeat(40) { i ->
            val d = if (i % 2 == 0) 8f else -8f
            now += 50_000_000L
            t.onFrame(quad(100f + d), now)
            repeat(3) {
                now += 16_666_667L
                val out = t.sample(now)!!
                maxDev = maxOf(maxDev, abs(out.x[0] - 100f))
            }
        }
        assertTrue("la zone morte laisse passer le bruit : $maxDev px", maxDev < 1f)
    }

    @Test
    fun `zone morte - au-dela de 10 px le cadre suit`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        // Déplacement franc de 14 px, tenu 200 ms : le cadre doit finir par suivre.
        var out: OverlayTracker.Out? = null
        repeat(10) {
            now += 50_000_000L
            t.onFrame(quad(114f), now)
            repeat(3) { now += 16_666_667L; out = t.sample(now) }
        }
        assertNotNull(out)
        assertTrue("le cadre reste bloqué malgré 14 px d'écart : ${out!!.x[0]}", out!!.x[0] > 108f)
    }

    // Mode rattrapage (P2.3) ---------------------------------------------------------------------
    @Test
    fun `mode rattrapage - un ecart de 8 pour cent de diagonale est rattrape sans depassement`() {
        val t = OverlayTracker()
        t.viewWidthPx = 1440f
        t.viewHeightPx = 3120f                    // diagonale 3436 px ⇒ seuil ≈ 275 px
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        var maxX = 0f
        var out: OverlayTracker.Out? = null
        // Saut de 400 px (> seuil) maintenu : rattrapage, ω doublé (k×4, c = 2√k ⇒ ζ = 1).
        repeat(60) {
            now += 50_000_000L
            t.onFrame(quad(500f), now)
            repeat(3) {
                now += 16_666_667L
                out = t.sample(now)
                maxX = maxOf(maxX, out!!.x[0])
            }
        }
        assertNotNull(out)
        assertTrue("le rattrapage n'aboutit pas : ${out!!.x[0]}", abs(out!!.x[0] - 500f) < 10f)
        assertTrue("dépassement du cadre : max=$maxX", maxX < 500f + 6f)
    }

    @Test
    fun `la projection gyro reste bornee a 150 ms meme en rattrapage`() {
        val t = OverlayTracker()
        t.viewWidthPx = 1440f
        t.viewHeightPx = 3120f
        t.rotationSource = SpinningSource()
        t.projector = RotProjector(720f, 1560f)
        var now = 1_000_000_000L
        t.onFrame(quad(300f), now)
        val out = t.sample(now + 400_000_000L)!!
        // Toujours borné : la rotation accumulée n'est appliquée que sur l'horizon T_MAX.
        val d = hypot(out.x[0] - 300f, out.x[1] - 300f)
        assertTrue("projection hors horizon : $d px", d < 1f)
    }
}
