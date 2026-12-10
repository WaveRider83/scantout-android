package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 5.1 — gel/dégel de l'overlay par appui long.
 *
 * Garanties verrouillées :
 *  (a) gelé ⇒ le cadre ne bouge plus malgré des mesures très différentes ;
 *  (b) gelé ⇒ la péremption (RESET à 3 s) n'efface RIEN : sans ça, l'A/B perdrait sa référence ;
 *  (c) dégel ⇒ le cadre repart vers la mesure, et la machine à états reprend son cours.
 */
class OverlayTrackerFreezeTest {

    private val nsMs = 1_000_000L

    private fun quad(v: Float, size: Float = 100f): FloatArray =
        floatArrayOf(v, v, v + size, v, v + size, v + size, v, v + size)

    private fun tracker(): OverlayTracker = OverlayTracker().apply {
        viewWidthPx = 1440f
        viewHeightPx = 3000f
    }

    @Test
    fun `gele - le cadre ne bouge plus`() {
        val t = tracker()
        t.onFrame(quad(100f), 1_000L * nsMs)
        val first = t.sample(1_001L * nsMs)
        assertNotNull(first)
        t.frozen = true
        var now = 1_001L
        repeat(20) {
            now += 16L
            t.onFrame(quad(700f, 250f), now * nsMs)   // mesure totalement différente
            val o = t.sample((now + 1) * nsMs)
            assertNotNull(o)
            assertTrue(o!!.frozen)
            for (i in 0 until 8) assertEquals(first!!.x[i], o.x[i], 0.001f)
        }
    }

    @Test
    fun `gele - aucune perte de mesure n'efface l'overlay`() {
        val t = tracker()
        t.onFrame(quad(100f), 2_000L * nsMs)
        t.sample(2_001L * nsMs)
        t.frozen = true
        var now = 2_001L
        // 5 s sans mesure : sans gel, RESET à 3 s ⇒ sample() renverrait null.
        repeat(50) {
            now += 100L
            t.onFrame(null, now * nsMs)
            val o = t.sample((now + 1) * nsMs)
            assertNotNull("le gel doit résister au RESET 3 s", o)
            assertEquals(OverlayTracker.State.LOCKED, o!!.state)
            assertEquals(1f, o.alpha, 0.001f)
        }
    }

    @Test
    fun `degel - la machine a etats reprend son cours`() {
        val t = tracker()
        t.onFrame(quad(100f), 3_000L * nsMs)
        t.sample(3_001L * nsMs)
        t.frozen = true
        t.onFrame(null, 3_010L * nsMs)
        assertEquals(OverlayTracker.State.LOCKED, t.sample(3_011L * nsMs)!!.state)
        t.frozen = false
        // La mesure manque toujours : la péremption est de nouveau comptée depuis maintenant.
        t.onFrame(null, 3_012L * nsMs)
        val o = t.sample(3_020L * nsMs)
        assertNotNull(o)
        assertFalse(o!!.frozen)
        assertEquals(OverlayTracker.State.COASTING, o.state)
    }

    @Test
    fun `degel - le cadre repart vers la mesure`() {
        val t = tracker()
        t.onFrame(quad(100f), 4_000L * nsMs)
        val start = t.sample(4_001L * nsMs)!!.x.copyOf()
        t.frozen = true
        var now = 4_001L
        repeat(10) {
            now += 16L
            t.onFrame(quad(600f, 200f), now * nsMs)
            t.sample((now + 1) * nsMs)
        }
        t.frozen = false
        now += 16L
        t.onFrame(quad(600f, 200f), now * nsMs)
        val after = t.sample((now + 1) * nsMs)!!.x.copyOf()
        var moved = 0f
        for (i in 0 until 8) moved += kotlin.math.abs(after[i] - start[i])
        assertTrue("au dégel le cadre doit repartir vers la mesure ($moved)", moved > 1f)
    }

    @Test
    fun `gele sans cible - rien a afficher`() {
        val t = tracker()
        t.frozen = true
        assertNull(t.sample(1_000L * nsMs))
    }
}
