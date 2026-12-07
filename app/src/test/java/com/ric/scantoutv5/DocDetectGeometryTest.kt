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
 * Tests JVM purs de la géométrie de détection document (aucun Android, aucun OpenCV).
 * Lancés par `./gradlew :app:testDebugUnitTest`.
 */
class DocDetectGeometryTest {

    private fun rect(w: Float, h: Float, cx: Float = 0f, cy: Float = 0f): List<Pt> =
        listOf(Pt(cx - w / 2, cy - h / 2), Pt(cx + w / 2, cy - h / 2), Pt(cx + w / 2, cy + h / 2), Pt(cx - w / 2, cy + h / 2))

    private fun rotate(pts: List<Pt>, deg: Float): List<Pt> {
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return pts.map { Pt(it.x * c - it.y * s, it.x * s + it.y * c) }
    }

    @Test
    fun orderCorners_remetLes4CoinsDansLordre() {
        val shuffled = listOf(Pt(90f, 80f), Pt(10f, 20f), Pt(10f, 80f), Pt(90f, 20f))
        val ordered = DocGeometry.orderCorners(shuffled)
        assertEquals(Pt(10f, 20f), ordered[0]) // haut-gauche
        assertEquals(Pt(90f, 20f), ordered[1]) // haut-droit
        assertEquals(Pt(90f, 80f), ordered[2]) // bas-droit
        assertEquals(Pt(10f, 80f), ordered[3]) // bas-gauche
    }

    @Test
    fun quadTilt_horizontalEstZero() {
        assertEquals(0f, DocGeometry.quadTiltDeg(rect(400f, 200f)), 0.001f)
    }

    @Test
    fun quadTilt_suitLaRotationJusqua45Degres() {
        val tilt = DocGeometry.quadTiltDeg(rotate(rect(400f, 200f), 3f))
        assertEquals(3f, tilt, 0.01f)
    }

    @Test
    fun quadTilt_replieUneAreteVerticaleSurLHorizontal() {
        // Document « debout » (tourné de 90°) : ses lignes restent horizontales pour l'utilisateur.
        val tilt = DocGeometry.quadTiltDeg(rotate(rect(400f, 200f), 90f))
        assertEquals(0f, abs(tilt), 0.01f)
    }

    @Test
    fun quadTilt_robusteALOrdreDesCoins() {
        val pts = rotate(rect(400f, 200f), 2.5f)
        val shuffled = listOf(pts[2], pts[0], pts[3], pts[1])
        assertEquals(2.5f, DocGeometry.quadTiltDeg(shuffled), 0.01f)
    }

    @Test
    fun isAligned_seuilDe2DegresInclus() {
        assertTrue(DocGeometry.isAligned(0f))
        assertTrue(DocGeometry.isAligned(2f))
        assertTrue(DocGeometry.isAligned(-2f))
        assertFalse(DocGeometry.isAligned(2.01f))
        assertFalse(DocGeometry.isAligned(-2.01f))
        assertFalse(DocGeometry.isAligned(Float.NaN))
    }

    @Test
    fun isConvexQuad_detecteUnQuadrilatereConcave() {
        val concave = listOf(Pt(0f, 0f), Pt(100f, 0f), Pt(50f, 20f), Pt(0f, 100f))
        assertFalse(DocGeometry.isConvexQuad(concave))
        assertTrue(DocGeometry.isConvexQuad(rect(100f, 60f)))
        assertTrue(DocGeometry.isConvexQuad(rotate(rect(100f, 60f), 12f)))
    }

    @Test
    fun rotateToUpright_90DegresRedresseEtEchangeLesDimensions() {
        val buffer = rect(40f, 20f, cx = 320f, cy = 180f) // buffer 640x360, pixels
        val (upright, dims) = DocGeometry.rotateToUpright(buffer, 90, 640, 360)
        assertEquals(360, dims.first)
        assertEquals(640, dims.second)
        val (tl, _, br, _) = DocGeometry.orderCorners(upright)
        // Buffer 640x360, quad 40x20 centré (320,180) ; rotation 90° : (x,y) -> (359-y, x)
        // TL (300,170) -> (189,300) ; le quad redressé va de x=169..189, y=300..340.
        assertEquals(169f, tl.x, 0.01f)
        assertEquals(300f, tl.y, 0.01f)
        assertEquals(189f, br.x, 0.01f)
        assertEquals(340f, br.y, 0.01f)
    }

    @Test
    fun rotateToUpright_puisTilt_aligneLeDocumentAvecLHorizontaleEcran() {
        // Document incliné de -4° dans le buffer capteur (paysage) : la rotation 90° doit produire
        // un écart de -4° par rapport à l'horizontale écran (portrait), donc non aligné.
        val buffer = rotate(rect(400f, 260f, 320f, 180f), -4f)
        val (upright, _) = DocGeometry.rotateToUpright(buffer, 90, 640, 360)
        val tilt = DocGeometry.quadTiltDeg(upright)
        assertEquals(-4f, tilt, 0.05f)
        assertFalse(DocGeometry.isAligned(tilt))

        val (flat, _) = DocGeometry.rotateToUpright(rect(400f, 260f, 320f, 180f), 90, 640, 360)
        val flatTilt = DocGeometry.quadTiltDeg(flat)
        assertEquals(0f, flatTilt, 0.01f)
        assertTrue(DocGeometry.isAligned(flatTilt))
    }

    @Test
    fun unrotateToRaw_inverseExactDeRotateToUpright_pourLesQuatreRotations() {
        val srcW = 640
        val srcH = 360
        val raws = listOf(Pt(10f, 20f), Pt(320f, 180f), Pt(639f, 359f), Pt(0f, 359f))
        for (rot in intArrayOf(0, 90, 180, 270)) {
            for (raw in raws) {
                val (upright, _) = DocGeometry.rotateToUpright(listOf(raw), rot, srcW, srcH)
                val back = DocGeometry.unrotateToRaw(upright.first(), rot, srcW, srcH)
                assertEquals("rot=$rot x", raw.x, back.x, 0.01f)
                assertEquals("rot=$rot y", raw.y, back.y, 0.01f)
            }
        }
    }

    @Test
    fun mapToView_fillCenterSansDistorsion() {
        // Analyse 640x360 (16:9) dans une vue 1080x2400 : échelle = 2400/360, décalage horizontal négatif (crop).
        val quad = rect(640f, 360f, 320f, 180f)
        val mapped = DocGeometry.mapToView(quad, 640, 360, 1080f, 2400f)
        assertEquals(4, mapped.size)
        val scale = 2400f / 360f
        assertEquals(640f * scale + (1080f - 640f * scale) / 2f, mapped[2].x, 0.01f)
        assertEquals(360f * scale + 0f, mapped[2].y, 0.01f)
        // Le centre de l'image tombe au centre de la vue
        val center = DocGeometry.mapToView(listOf(Pt(320f, 180f)), 640, 360, 1080f, 2400f)[0]
        assertEquals(540f, center.x, 0.01f)
        assertEquals(1200f, center.y, 0.01f)
    }

    @Test
    fun mapToView_vuePlusLargeQueLimage_cropVertical() {
        // Analyse 640x360 dans une vue 1000x400 : échelle = 1000/640, crop vertical.
        val mapped = DocGeometry.mapToView(listOf(Pt(0f, 0f)), 640, 360, 1000f, 400f)
        assertEquals(0f, mapped[0].x, 0.01f)
        val scale = 1000f / 640f
        assertEquals((400f - 360f * scale) / 2f, mapped[0].y, 0.01f)
    }

    @Test
    fun mapToView_tailleInvalideNePlantePas() {
        assertTrue(DocGeometry.mapToView(rect(10f, 10f), 0, 0, 100f, 100f).isEmpty())
        assertTrue(DocGeometry.mapToView(rect(10f, 10f), 640, 360, 0f, 0f).isEmpty())
    }

    @Test
    fun pointInPolygon_centreDedansBordDehors() {
        val quad = rect(100f, 60f, cx = 50f, cy = 50f) // x 0..100, y 20..80
        assertTrue(DocGeometry.pointInPolygon(Pt(50f, 50f), quad))
        assertTrue(DocGeometry.pointInPolygon(Pt(5f, 25f), quad))
        assertFalse(DocGeometry.pointInPolygon(Pt(150f, 50f), quad))
        assertFalse(DocGeometry.pointInPolygon(Pt(50f, 10f), quad))
        assertFalse(DocGeometry.pointInPolygon(Pt(0f, 0f), quad))
        // quad tourné de 45° autour de l'origine : le centre reste dedans, un point au-delà des
        // sommets reste dehors (bbox non axis-aligned)
        val turned = rotate(rect(100f, 60f), 45f)
        assertTrue(DocGeometry.pointInPolygon(Pt(0f, 0f), turned))
        assertFalse(DocGeometry.pointInPolygon(Pt(0f, -100f), turned))
        assertFalse(DocGeometry.pointInPolygon(Pt(0f, 62f), turned))
        assertFalse(DocGeometry.pointInPolygon(Pt(0f, 0f), listOf(Pt(0f, 0f), Pt(1f, 1f))))
    }

    @Test
    fun unmapFromView_inverseExactementMapToView() {
        val src = listOf(Pt(120f, 80f), Pt(300f, 90f), Pt(310f, 220f), Pt(110f, 210f))
        val mapped = DocGeometry.mapToView(src, 640, 360, 1080f, 2400f)
        val back = mapped.map { DocGeometry.unmapFromView(it, 640, 360, 1080f, 2400f)!! }
        assertEquals(src.size, back.size)
        src.indices.forEach { i ->
            assertEquals(src[i].x, back[i].x, 0.01f)
            assertEquals(src[i].y, back[i].y, 0.01f)
        }
        assertEquals(null, DocGeometry.unmapFromView(Pt(1f, 1f), 0, 360, 1080f, 2400f))
    }

    @Test
    fun pickBestAt_doigtSurUneEtiquette_choisitLaPagePasLeRectangleInterne() {
        // Page 400x300 et étiquette 120x40 toutes deux sous le doigt : la PAGE doit gagner,
        // alors que le choix du plus petit quad ancrait l'étiquette (retour terrain 07/12).
        val page = rect(400f, 300f, cx = 200f, cy = 150f)
        val etiquette = rect(120f, 40f, cx = 210f, cy = 160f)
        val doigt = Pt(205f, 158f)
        assertTrue(DocGeometry.pointInPolygon(doigt, page))
        assertTrue(DocGeometry.pointInPolygon(doigt, etiquette))
        assertEquals(page, DocGeometry.pickBestAt(doigt, listOf(etiquette, page)) { it })
        assertEquals(page, DocGeometry.pickBestAt(doigt, listOf(page, etiquette)) { it })
        // même règle sur la structure de lastCands (capteur → écran) : on renvoie le couple entier
        val cands = listOf(etiquette to etiquette, page to page)
        assertEquals(page, DocGeometry.pickBestAt(doigt, cands) { it.second }?.first)
    }

    @Test
    fun pickBestAt_doigtDansLeSeulRectangleInterne_choisitCeRectangle() {
        // Page décalée (le doigt est dehors) : l'étiquette est le seul candidat contenant le point.
        val page = rect(400f, 300f, cx = 200f, cy = 150f)      // x 0..400, y 0..300
        val etiquette = rect(120f, 40f, cx = 600f, cy = 160f)   // x 540..660
        val doigt = Pt(605f, 158f)
        assertEquals(etiquette, DocGeometry.pickBestAt(doigt, listOf(page, etiquette)) { it })
    }

    @Test
    fun pickBestAt_sansCandidatContenant_repliCentroideDansLeRayon() {
        val a = rect(100f, 100f, cx = 0f, cy = 0f)     // centroïde (0,0)
        val b = rect(100f, 100f, cx = 300f, cy = 0f)   // centroïde (300,0)
        val doigt = Pt(110f, 0f)                       // dehors des deux
        // centroïde le plus proche = a (110 px) → retenu si ≤ rayon
        assertEquals(a, DocGeometry.pickBestAt(doigt, listOf(a, b), 200f) { it })
        // rayon trop court → aucun ancrage
        assertEquals(null, DocGeometry.pickBestAt(doigt, listOf(a, b), 100f) { it })
        // sans rayon de repli (défaut) → aucun ancrage hors contenance
        assertEquals(null, DocGeometry.pickBestAt(doigt, listOf(a, b)) { it })
    }

    @Test
    fun pickBestAt_listeVideOuPointsDegeneres() {
        assertEquals(null, DocGeometry.pickBestAt(Pt(0f, 0f), emptyList<List<Pt>>()) { it })
        // polygone de moins de 3 points : jamais « contenant »
        assertEquals(null, DocGeometry.pickBestAt(Pt(0f, 0f), listOf(listOf(Pt(0f, 0f))), 10f) { it })
        assertEquals(Float.MAX_VALUE, DocGeometry.centroidDist(emptyList(), Pt(0f, 0f)), 0f)
        assertEquals(50f, DocGeometry.centroidDist(rect(100f, 100f), Pt(50f, 0f)), 0.01f)
    }

    @Test
    fun polygonArea_rectangleEtTriangle() {
        assertEquals(400f * 200f, DocGeometry.polygonArea(rect(400f, 200f)), 0.01f)
        // orientation inverse (sens horaire) → toujours positive
        assertEquals(400f * 200f, DocGeometry.polygonArea(rect(400f, 200f).reversed()), 0.01f)
        val tri = listOf(Pt(0f, 0f), Pt(100f, 0f), Pt(0f, 100f))
        assertEquals(5000f, DocGeometry.polygonArea(tri), 0.01f)
        assertEquals(0f, DocGeometry.polygonArea(listOf(Pt(0f, 0f), Pt(1f, 1f))), 0.001f)
    }

    @Test
    fun maxAngleDeviation_quadDroitEstNul_etRejetteUnTrapezePrononce() {
        assertEquals(0f, DocGeometry.maxAngleDeviationDeg(rect(400f, 200f)), 0.01f)
        // document en perspective modérée : (0,0) (400,20) (400,200) (0,180)
        val perspective = listOf(Pt(0f, 0f), Pt(400f, 20f), Pt(400f, 200f), Pt(0f, 180f))
        assertTrue(DocGeometry.isRectangleLike(perspective, 25f))
        // parallélogramme cisaillé : angles à 63,4°/116,6° → écart 26,6°, rejeté à 25°
        val cisaillé = listOf(Pt(0f, 0f), Pt(100f, 0f), Pt(150f, 100f), Pt(50f, 100f))
        assertEquals(26.57f, DocGeometry.maxAngleDeviationDeg(cisaillé), 0.05f)
        assertFalse(DocGeometry.isRectangleLike(cisaillé, 25f))
        assertTrue(DocGeometry.isRectangleLike(cisaillé, 30f))
        assertTrue(DocGeometry.maxAngleDeviationDeg(listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f))).isNaN())
    }

    @Test
    fun interiorAngle_triangleRectangleEtSommetDegeneré() {
        val tri = listOf(Pt(0f, 0f), Pt(100f, 0f), Pt(0f, 100f))
        assertEquals(90f, DocGeometry.interiorAngleDeg(tri, 0), 0.01f)
        assertEquals(45f, DocGeometry.interiorAngleDeg(tri, 1), 0.01f)
        // sommet confondu avec son voisin → sommet dégénéré (180°) et non une exception
        val degeneré = listOf(Pt(0f, 0f), Pt(0f, 0f), Pt(0f, 50f), Pt(50f, 50f))
        assertEquals(180f, DocGeometry.interiorAngleDeg(degeneré, 0), 0.01f)
    }

    // --- Tolérance large : 4-6 sommets → quad ------------------------------------------------

    @Test
    fun minAreaRectArea_rectangleDroitEtTourne() {
        assertEquals(400f * 200f, DocGeometry.minAreaRectArea(rect(400f, 200f)), 0.5f)
        // même rectangle tourné de 30° : le minAreaRect garde l'aire 400×200
        val a = Math.toRadians(30.0)
        val rotated = rect(400f, 200f).map {
            Pt((it.x * Math.cos(a) - it.y * Math.sin(a)).toFloat(), (it.x * Math.sin(a) + it.y * Math.cos(a)).toFloat())
        }
        assertEquals(400f * 200f, DocGeometry.minAreaRectArea(rotated), 1f)
    }

    @Test
    fun maxSideRatio_detecteLesTranchesAberrantes() {
        assertEquals(2f, DocGeometry.maxSideRatio(rect(400f, 200f)), 0.01f)
        val tranche = listOf(Pt(0f, 0f), Pt(1000f, 0f), Pt(1000f, 10f), Pt(0f, 10f))
        assertEquals(100f, DocGeometry.maxSideRatio(tranche), 0.01f)
    }

    @Test
    fun quadFromPolygon_fusionneUnCoinArrondiEnQuad() {
        // pentagone = rectangle 400×200 dont le coin supérieur droit est coupé par un petit biseau
        val poly = listOf(
            Pt(0f, 0f), Pt(360f, 0f), Pt(400f, 40f), Pt(400f, 200f), Pt(0f, 200f)
        )
        val quad = DocGeometry.quadFromPolygon(poly)
        assertNotNull(quad)
        assertEquals(4, quad!!.size)
        assertTrue(DocGeometry.isConvexQuad(quad))
        assertTrue(DocGeometry.isRectangleLike(quad, 45f))
        // l'aire du quad reste proche de celle du rectangle nominal (le biseau est absorbé)
        assertTrue(DocGeometry.polygonArea(quad) > 0.94f * 400f * 200f)
    }

    @Test
    fun quadFromPolygon_rejetteUnTriangleEtUneTranche() {
        assertNull(DocGeometry.quadFromPolygon(listOf(Pt(0f, 0f), Pt(100f, 0f), Pt(0f, 100f))))
        // quadrilatère très allongé (rapport 50:1) : rejeté par le garde-fou de ratio
        assertNull(
            DocGeometry.quadFromPolygon(
                listOf(Pt(0f, 0f), Pt(1000f, 0f), Pt(1000f, 20f), Pt(0f, 20f)),
                maxDevDeg = 45f, minRectangularity = 0.55f, maxSideRatioLimit = 10f
            )
        )
    }

    // --- Ellipses ---------------------------------------------------------------------------

    @Test
    fun ellipseExtremes_et_retour() {
        val e = EllipseDetection(cx = 320f, cy = 180f, rx = 120f, ry = 60f, angleDeg = 30f)
        val pts = DocGeometry.ellipseExtremePoints(e)
        assertEquals(4, pts.size)
        val back = DocGeometry.ellipseFromExtremePoints(pts[0], pts[1], pts[2], pts[3])
        assertNotNull(back)
        assertEquals(e.cx, back!!.cx, 0.01f)
        assertEquals(e.cy, back.cy, 0.01f)
        assertEquals(e.rx, back.rx, 0.01f)
        assertEquals(e.ry, back.ry, 0.01f)
        assertEquals(e.angleDeg, back.angleDeg, 0.01f)
        // les points extrêmes sont bien sur l'ellipse (distance normalisée = 1)
        for (p in pts) {
            val dx = p.x - e.cx
            val dy = p.y - e.cy
            val a = Math.toRadians(e.angleDeg.toDouble())
            val u = dx * Math.cos(a) + dy * Math.sin(a)
            val v = -dx * Math.sin(a) + dy * Math.cos(a)
            val d = (u / e.rx) * (u / e.rx) + (v / e.ry) * (v / e.ry)
            assertEquals(1.0f, d.toFloat(), 0.01f)
        }
    }

    /**
     * Non-régression : l'ellipse émise est en repère CAPTEUR ; le passage en repère écran doit
     * rotationner ses 4 points extrêmes comme ceux d'un quad (sinon ellipse décalée à 90°/270°).
     */
    @Test
    fun ellipseExtremes_tourneParRotateToUpright() {
        val e = EllipseDetection(cx = 320f, cy = 180f, rx = 120f, ry = 60f, angleDeg = 30f)
        val (rotated, dims) = DocGeometry.rotateToUpright(
            DocGeometry.ellipseExtremePoints(e), rotationDegrees = 90, srcW = 640, srcH = 480
        )
        assertEquals(480, dims.first)
        assertEquals(640, dims.second)
        assertEquals(4, rotated.size)
        val back = DocGeometry.ellipseFromExtremePoints(rotated[0], rotated[1], rotated[2], rotated[3])
        assertNotNull(back)
        // rotation rigide : centre, demi-axes inchangés, angle décalé de 90°
        assertEquals(299f, back!!.cx, 0.5f)   // srcH-1-cy
        assertEquals(320f, back.cy, 0.5f)     // cx
        assertEquals(e.rx, back.rx, 0.5f)
        assertEquals(e.ry, back.ry, 0.5f)
        val delta = ((back.angleDeg - e.angleDeg) % 180f + 180f) % 180f
        assertEquals(90f, delta, 0.5f)
    }

    @Test
    fun circularity_cercleCarreEtLigne() {
        // cercle r=50 : aire πr², périmètre 2πr
        val area = (Math.PI * 50 * 50).toFloat()
        val per = (2 * Math.PI * 50).toFloat()
        assertEquals(1f, DocGeometry.circularity(area, per), 0.01f)
        // carré 100×100 : 4πA/P² = π/4
        assertEquals(0.785f, DocGeometry.circularity(10_000f, 400f), 0.01f)
        assertEquals(0f, DocGeometry.circularity(10_000f, 0f), 0.001f)
    }
}
