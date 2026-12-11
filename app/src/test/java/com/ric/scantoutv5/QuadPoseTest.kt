package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM purs de la décomposition pose/forme (P3). Aucun Android, aucun OpenCV.
 */
class QuadPoseTest {

    /** Rectangle w×h centré, tourné de [deg]. */
    private fun rect(cx: Float, cy: Float, w: Float, h: Float, deg: Float = 0f): FloatArray {
        val c = kotlin.math.cos(Math.toRadians(deg.toDouble())).toFloat()
        val s = kotlin.math.sin(Math.toRadians(deg.toDouble())).toFloat()
        val pts = listOf(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2)
        val out = FloatArray(8)
        pts.forEachIndexed { i, (x, y) ->
            out[i * 2] = cx + x * c - y * s
            out[i * 2 + 1] = cy + x * s + y * c
        }
        return out
    }

    @Test
    fun `compose est un aller-retour exact de shape`() {
        // Trapèze quelconque (perspective réelle) : rien n'est symétrique.
        val q = floatArrayOf(100f, 120f, 340f, 140f, 320f, 400f, 90f, 380f)
        val p = QuadPose.pose(q)
        val back = QuadPose.compose(QuadPose.shape(q, p), p)
        for (i in 0 until 8) assertEquals("axe $i", q[i], back[i], 0.02f)
    }

    @Test
    fun `une similitude ne change pas la forme`() {
        // Même rectangle 2:3 : translaté, tourné et zoomé. La forme canonique doit être identique.
        val a = rect(300f, 400f, 200f, 300f)
        val b = rect(800f, 100f, 500f, 750f, deg = 27f)
        val sa = QuadPose.shape(a, QuadPose.pose(a))
        val sb = QuadPose.shape(b, QuadPose.pose(b))
        for (i in 0 until 8) assertEquals("axe $i", sa[i], sb[i], 0.02f)
    }

    @Test
    fun `une perspective change la forme`() {
        // Trapèze : haut plus court que le bas. Les deux coins hauts doivent être plus proches
        // du centre que leurs homologues bas dans le repère canonique.
        val q = floatArrayOf(100f, 100f, 300f, 100f, 340f, 400f, 60f, 400f)
        val s = QuadPose.shape(q, QuadPose.pose(q))
        val top = absOf(s[0])
        val bottom = absOf(s[6])
        assertNotEquals("la perspective doit survivre au prior rigide", top, bottom, 0.02f)
        assertTrue("haut ($top) doit être plus étroit que bas ($bottom)", top < bottom)
    }

    private fun absOf(v: Float): Float = kotlin.math.abs(v)

    @Test
    fun `blendPose prend le chemin le plus court`() {
        val from = floatArrayOf(0f, 0f, (Math.PI - 0.1).toFloat(), 1f)
        val to = floatArrayOf(0f, 0f, (-Math.PI + 0.1f).toFloat(), 1f)
        val out = QuadPose.blendPose(from, to, 0.5f)
        // Par le chemin court, l'angle intermédiaire est proche de ±π (jamais proche de 0).
        assertTrue("angle intermédiaire = ${out[2]}", absOf(out[2]) > 3f)
    }
}
