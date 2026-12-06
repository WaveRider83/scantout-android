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
    fun `verrou magnetique absorbe le jitter de detection`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        // détection qui oscille de ±3 px (bruit de détection typique)
        for (i in 0 until 30) {
            val d = if (i % 2 == 0) 3f else -3f
            t.onFrame(floatArrayOf(100f + d, 100f, 210f + d, 100f, 210f + d, 210f, 100f + d, 210f), now)
            now += 16_666_667L
            t.sample(now)
        }
        // après settling, la sortie doit être quasi stable malgré le bruit d'entrée
        var last = FloatArray(8)
        var maxDev = 0f
        repeat(20) {
            now += 16_666_667L
            val out = t.sample(now)!!
            maxDev = maxOf(maxDev, kotlin.math.abs(out.x[0] - 100f))
            last = out.x.copyOf()
        }
        assertTrue("déviation résiduelle trop grande: $maxDev", maxDev < 6f)
    }
}
