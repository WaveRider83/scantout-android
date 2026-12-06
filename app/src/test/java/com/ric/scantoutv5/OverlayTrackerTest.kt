package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test

class OverlayTrackerTest {
    private fun quad(v: Float): FloatArray = floatArrayOf(v, v, v + 10, v, v + 10, v + 10, v, v + 10)

    @Test
    fun `rien sans detection`() {
        val t = OverlayTracker()
        assertNull(t.sample(1_000_000_000L))
    }

    @Test
    fun `converge vers la cible et reste stable`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        // laisse le ressort se stabiliser
        var out: OverlayTracker.Out? = null
        repeat(120) {
            now += 16_666_667L
            out = t.sample(now)
        }
        assertNotNull(out)
        for (i in 0 until 8) assertEquals("axe $i", quad(100f)[i], out!!.x[i], 2f)
        assertEquals(1f, out!!.alpha, 0.01f)
    }

    @Test
    fun `perdiion longue puis null`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        t.onFrame(null, now)
        var out: OverlayTracker.Out? = null
        repeat(200) { now += 16_666_667L; out = t.sample(now) }  // ~3.3 s après la perte
        assertNull(out)
    }

    @Test
    fun `extrapolation avance dans le sens du mouvement`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        // cible qui monte de 5 px par frame (300 px/s à 60fps)
        for (i in 0..10) {
            t.onFrame(floatArrayOf(100f + i * 5f, 100f, 200f + i * 5f, 100f, 200f + i * 5f, 200f, 100f + i * 5f, 200f), now)
            now += 16_666_667L
            t.sample(now)
        }
        val out = t.sample(now + 80_000_000L)!! // +80 ms sans détection
        // l'extrapolé doit être en avance sur la dernière position connue (pointe x = 150)
        assertTrue("lead attendu, x=" + out.x[0], out.x[0] > 150f)
    }
}
