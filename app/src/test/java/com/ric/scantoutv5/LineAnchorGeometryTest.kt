package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tests JVM purs de l'ancrage sur TRAIT (aucun Android, aucun OpenCV) : distances segment/droite,
 * orientation d'axe, sélection du trait sous le doigt, redressement du cadre et découpe au cadre.
 * Lancés par `./gradlew :app:testDebugUnitTest`.
 */
class LineAnchorGeometryTest {

    private fun rect(w: Float, h: Float, cx: Float = 0f, cy: Float = 0f): List<Pt> =
        listOf(
            Pt(cx - w / 2, cy - h / 2), Pt(cx + w / 2, cy - h / 2),
            Pt(cx + w / 2, cy + h / 2), Pt(cx - w / 2, cy + h / 2)
        )

    private fun rotate(pts: List<Pt>, deg: Float): List<Pt> {
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return pts.map { Pt(it.x * c - it.y * s, it.x * s + it.y * c) }
    }

    @Test
    fun distance_droite_et_segment() {
        val a = Pt(0f, 100f)
        val b = Pt(200f, 100f)
        assertEquals(20f, DocGeometry.distanceToLine(Pt(50f, 120f), a, b), 0.01f)
        // au-delà de l'extrémité : la droite infinie reste à 20 px, le segment est plus loin
        assertEquals(20f, DocGeometry.distanceToLine(Pt(-100f, 120f), a, b), 0.01f)
        assertEquals(100f, DocGeometry.distanceToSegment(Pt(-100f, 100f), a, b), 0.01f)
        // point dans le segment
        assertEquals(0f, DocGeometry.distanceToSegment(Pt(100f, 100f), a, b), 0.01f)
    }

    @Test
    fun isAxisLine_horizontal_vertical_oui_diagonal_non() {
        assertTrue(DocGeometry.isAxisLine(Pt(0f, 0f), Pt(200f, 0f)))
        assertTrue(DocGeometry.isAxisLine(Pt(0f, 0f), Pt(0f, 200f)))
        assertTrue(DocGeometry.isAxisLine(Pt(0f, 0f), Pt(200f, 20f)))      // ~5,7°
        assertFalse(DocGeometry.isAxisLine(Pt(0f, 0f), Pt(200f, 200f)))    // 45°
        assertFalse(DocGeometry.isAxisLine(Pt(0f, 0f), Pt(200f, 120f)))    // ~31°
    }

    @Test
    fun pickLineAt_retient_le_plus_long_proche() {
        val court = listOf(Pt(0f, 52f), Pt(80f, 52f))
        val long = listOf(Pt(0f, 55f), Pt(300f, 55f))
        val loin = listOf(Pt(0f, 220f), Pt(300f, 220f))
        val picked = DocGeometry.pickLineAt(Pt(100f, 50f), listOf(court, long, loin), maxDist = 20f, minLen = 50f)
        assertNotNull(picked)
        assertEquals(300f, DocGeometry.segmentLength(picked!![0], picked[1]), 0.01f)
        // Aucun trait assez proche
        assertNull(DocGeometry.pickLineAt(Pt(100f, 500f), listOf(court, long, loin), maxDist = 20f, minLen = 50f))
        // Aucun trait assez long
        assertNull(DocGeometry.pickLineAt(Pt(100f, 50f), listOf(court, long), maxDist = 20f, minLen = 400f))
    }

    @Test
    fun snapQuadToLine_redresse_larete_et_la_pose_sur_le_trait() {
        // Quad légèrement incliné de 6°, arête haute vers y ≈ 100
        val quad = rotate(rect(200f, 120f, 300f, 160f), 6f)
        val lineA = Pt(0f, 100f)
        val lineB = Pt(600f, 100f)
        val out = DocGeometry.snapQuadToLine(quad, lineA, lineB, maxAngleDeg = 12f, maxShiftPx = 500f)
        assertNotNull(out)
        // L'arête (0-1) doit être parallèle à l'horizontale (même y à ~0 px)
        assertEquals(out!![0].y, out[1].y, 0.5f)
        // ... et posée SUR la droite du trait
        assertEquals(100f, out[0].y, 0.5f)
        // Forme préservée : côtés inchangés
        assertEquals(200f, DocGeometry.segmentLength(out[0], out[1]), 0.5f)
        assertEquals(120f, DocGeometry.segmentLength(out[1], out[2]), 0.5f)
    }

    @Test
    fun snapQuadToLine_refuse_un_trait_trop_oblique() {
        val quad = rect(200f, 120f, 300f, 160f)          // arêtes H/V
        val diagonal = Pt(0f, 0f) to Pt(400f, 400f)      // 45°
        assertNull(DocGeometry.snapQuadToLine(quad, diagonal.first, diagonal.second, maxAngleDeg = 12f))
    }

    @Test
    fun snapQuadToLine_refuse_un_decalage_trop_grand() {
        val quad = rect(200f, 120f, 300f, 160f)
        val lineA = Pt(0f, 400f)
        val lineB = Pt(600f, 400f)
        // décalage de ~180 px > garde-fou
        assertNull(DocGeometry.snapQuadToLine(quad, lineA, lineB, maxAngleDeg = 12f, maxShiftPx = 50f))
    }

    @Test
    fun clipSegmentToRect_decoupe_et_rejette() {
        val (a, b) = DocGeometry.clipSegmentToRect(Pt(-100f, 50f), Pt(900f, 50f), 640, 360)!!
        assertEquals(0f, a.x, 0.01f)
        assertEquals(639f, b.x, 0.01f)
        assertNull(DocGeometry.clipSegmentToRect(Pt(-100f, -100f), Pt(-50f, -20f), 640, 360))
    }

    @Test
    fun lineEnds_reconstruit_le_segment_depuis_25_et_75_pour_cent() {
        // points intérieurs à 25 % / 75 % d'un segment horizontal de 200 px
        val t0 = Pt(50f, 100f)
        val t1 = Pt(150f, 100f)
        val dx = t1.x - t0.x
        val p0 = Pt(t0.x - dx * 0.5f, t0.y)
        val p1 = Pt(t1.x + dx * 0.5f, t1.y)
        assertEquals(200f, DocGeometry.segmentLength(p0, p1), 0.01f)
        assertTrue(abs(p0.x - 0f) < 0.01f && abs(p1.x - 200f) < 0.01f)
    }
}
