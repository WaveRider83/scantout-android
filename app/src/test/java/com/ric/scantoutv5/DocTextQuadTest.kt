package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tests JVM purs de la géométrie « union des boîtes de texte → quad » (ML Kit).
 * Aucun Android, aucun ML Kit réel : on teste uniquement les règles d'acceptation et le calcul.
 * Lancés par `./gradlew :app:testDebugUnitTest`.
 */
class DocTextQuadTest {

    private fun box(l: Float, t: Float, r: Float, b: Float) = TextBox(l, t, r, b)

    // --- union -------------------------------------------------------------------------------

    @Test
    fun union_englobeToutesLesBoites() {
        val u = DocTextQuad.union(listOf(box(10f, 10f, 110f, 60f), box(200f, 100f, 300f, 200f)))
        assertNotNull(u)
        assertEquals(10f, u!!.left, 0.001f)
        assertEquals(10f, u.top, 0.001f)
        assertEquals(300f, u.right, 0.001f)
        assertEquals(200f, u.bottom, 0.001f)
    }

    @Test
    fun union_ignoreLesBoitesDegeneres() {
        val u = DocTextQuad.union(listOf(box(50f, 50f, 50f, 80f), box(10f, 20f, 90f, 120f)))
        assertNotNull(u)
        assertEquals(10f, u!!.left, 0.001f)
        assertEquals(120f, u.bottom, 0.001f)
    }

    @Test
    fun union_videSiAucuneBoiteValide() {
        assertNull(DocTextQuad.union(emptyList()))
        assertNull(DocTextQuad.union(listOf(box(5f, 5f, 5f, 5f))))
    }

    // --- quad : géométrie ---------------------------------------------------------------------

    @Test
    fun quad_ordonneLesCoinsEnTL_TR_BR_BL() {
        // Frame 1000×500, boîte 200..800 × 100..400 (surface 18 %).
        val quad = DocTextQuad.quad(listOf(box(200f, 100f, 800f, 400f)), 40, 1000, 500)
        assertNotNull(quad)
        assertEquals(4, quad!!.size)
        // Marge 6 % : 36 px en X (6 % de 600), 18 px en Y (6 % de 300).
        assertEquals(164f, quad[0].x, 0.001f) // TL
        assertEquals(82f, quad[0].y, 0.001f)
        assertEquals(836f, quad[1].x, 0.001f) // TR
        assertEquals(82f, quad[1].y, 0.001f)
        assertEquals(836f, quad[2].x, 0.001f) // BR
        assertEquals(418f, quad[2].y, 0.001f)
        assertEquals(164f, quad[3].x, 0.001f) // BL
        assertEquals(418f, quad[3].y, 0.001f)
    }

    @Test
    fun quad_estAxisAligned_doncTiltNulEtAligne() {
        val quad = DocTextQuad.quad(listOf(box(200f, 100f, 800f, 400f)), 40, 1000, 500)!!
        val tilt = DocGeometry.quadTiltDeg(quad)
        assertEquals(0f, tilt, 0.001f)
        assertEquals(true, DocGeometry.isAligned(tilt))
    }

    @Test
    fun quad_margeBorneeALImage() {
        // Boîte collée au bord haut-gauche : la marge ne doit pas sortir de l'image.
        val quad = DocTextQuad.quad(listOf(box(0f, 0f, 400f, 250f)), 30, 1000, 500)!!
        assertEquals(0f, quad[0].x, 0.001f)
        assertEquals(0f, quad[0].y, 0.001f)
        assertEquals(424f, quad[2].x, 0.001f) // 400 + 6 % de 400
        assertEquals(265f, quad[2].y, 0.001f) // 250 + 6 % de 250
    }

    @Test
    fun quad_margeParDefautEstSixPourCent() {
        assertEquals(0.06f, DocTextQuad.MARGIN_RATIO, 1e-6f)
        val serree = DocTextQuad.quad(listOf(box(200f, 100f, 800f, 400f)), 40, 1000, 500, marginRatio = 0f)!!
        assertEquals(200f, serree[0].x, 0.001f)
        assertEquals(400f, serree[2].y, 0.001f)
    }

    // --- quad : règles de rejet ---------------------------------------------------------------

    @Test
    fun quad_rejetteTexteTropCourt() {
        // 11 caractères (sous le seuil de 12), surface pourtant suffisante.
        assertNull(DocTextQuad.quad(listOf(box(200f, 100f, 800f, 400f)), 11, 1000, 500))
        // Exactement 12 caractères ⇒ accepté.
        assertNotNull(DocTextQuad.quad(listOf(box(200f, 100f, 800f, 400f)), 12, 1000, 500))
    }

    @Test
    fun quad_rejetteSurfaceSous5PourCent() {
        // Frame 1000×1000 (1e6) ; 5 % = 50 000. Boîte 200×200 = 40 000 ⇒ rejet.
        assertNull(DocTextQuad.quad(listOf(box(100f, 100f, 300f, 300f)), 40, 1000, 1000))
        // Boîte 300×300 = 90 000 ⇒ accepté.
        assertNotNull(DocTextQuad.quad(listOf(box(100f, 100f, 400f, 400f)), 40, 1000, 1000))
    }

    @Test
    fun quad_rejetteAucunBlocDeTexte() {
        assertNull(DocTextQuad.quad(emptyList(), 40, 1000, 500))
    }

    @Test
    fun quad_rejetteFrameDegeneree() {
        assertNull(DocTextQuad.quad(listOf(box(10f, 10f, 900f, 400f)), 40, 0, 500))
        assertNull(DocTextQuad.quad(listOf(box(10f, 10f, 900f, 400f)), 40, 1000, 0))
    }

    @Test
    fun quad_acceptePlusieursBlocsDeTexte() {
        // Deux blocs dont l'union (300×300) couvre 12 % d'une frame 900×800.
        val quad = DocTextQuad.quad(
            listOf(box(100f, 100f, 200f, 400f), box(300f, 150f, 400f, 250f)),
            60, 900, 800
        )
        assertNotNull(quad)
        assertEquals(100f - 300f * 0.06f, quad!![0].x, 0.001f)
    }
}
