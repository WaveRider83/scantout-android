package com.ric.scantoutv5

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Recadrage EFFECTIF (NDF 7b) : `#crop` manuel fait foi, sinon rectangle englobant du quad
 * `#quad` mémorisé par la détection (NDF 7a). C'est la seule règle que consomment l'affichage,
 * le partage image/PDF et les exports : si elle dérive, tous les rendus dérivent.
 */
class EffectiveCropTest {

    /** Quad normalisé TL, TR, BR, BL. */
    private fun quad(tl: Pair<Float, Float>, tr: Pair<Float, Float>, br: Pair<Float, Float>, bl: Pair<Float, Float>) =
        floatArrayOf(tl.first, tl.second, tr.first, tr.second, br.first, br.second, bl.first, bl.second)

    @Test
    fun sansCropSansQuad_renduInchange() {
        assertNull(OcrSelectionStore.effectiveCrop(null, null))
    }

    @Test
    fun cropManuel_faitFoiMemeAvecQuad() {
        val crop = floatArrayOf(0.1f, 0.2f, 0.7f, 0.9f)
        val quad = quad(0f to 0f, 0.5f to 0f, 0.5f to 0.5f, 0f to 0.5f)
        assertArrayEquals(crop, OcrSelectionStore.effectiveCrop(crop, quad), 0f)
    }

    @Test
    fun quadSeul_donneRectangleEnglobant() {
        // Quad légèrement incliné : le recadrage est la boîte englobante, pas un warp.
        val quad = quad(0.12f to 0.08f, 0.88f to 0.15f, 0.92f to 0.90f, 0.08f to 0.83f)
        assertArrayEquals(
            floatArrayOf(0.08f, 0.08f, 0.92f, 0.90f),
            OcrSelectionStore.effectiveCrop(null, quad),
            1e-6f
        )
    }

    @Test
    fun quadHorsChamp_borneALaPhoto() {
        // En FILL_CENTER un coin peut sortir de la vue : il est borné à [0,1] (aucun pixel au-delà).
        val quad = quad(-0.2f to -0.1f, 0.9f to -0.1f, 0.9f to 0.8f, -0.2f to 0.8f)
        assertArrayEquals(
            floatArrayOf(0f, 0f, 0.9f, 0.8f),
            OcrSelectionStore.effectiveCrop(null, quad),
            1e-6f
        )
    }

    @Test
    fun quadCouvrantTouteLaPhoto_aucunRecadrage() {
        val quad = quad(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)
        assertNull(OcrSelectionStore.effectiveCrop(null, quad))
    }

    @Test
    fun quadDegenere_aucunRecadrage() {
        // Quad d'épaisseur nulle (tous les points sur une ligne) : recadrer à 1 px n'a aucun sens.
        val quad = quad(0.2f to 0.5f, 0.8f to 0.5f, 0.8f to 0.5f, 0.2f to 0.5f)
        assertNull(OcrSelectionStore.effectiveCrop(null, quad))
    }

    @Test
    fun quadMalforme_aucunRecadrage() {
        assertNull(OcrSelectionStore.effectiveCrop(null, floatArrayOf(0.1f, 0.1f, 0.9f, 0.9f)))
        assertNull(OcrSelectionStore.effectiveCrop(null, FloatArray(0)))
    }

    @Test
    fun cartes_fusion_cropManuelGagneEtQuadComplete() {
        val crops = mapOf("manuel.jpg" to floatArrayOf(0.1f, 0.1f, 0.9f, 0.9f))
        val quads = mapOf(
            "manuel.jpg" to quad(0f to 0f, 0.4f to 0f, 0.4f to 0.4f, 0f to 0.4f), // écrasé par le crop
            "auto.jpg" to quad(0.2f to 0.2f, 0.8f to 0.2f, 0.8f to 0.8f, 0.2f to 0.8f),
            "pleinepage.jpg" to quad(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f),  // ignoré : plein cadre
        )
        val out = OcrSelectionStore.effectiveCrops(crops, quads)
        assertEquals(setOf("manuel.jpg", "auto.jpg"), out.keys)
        assertArrayEquals(floatArrayOf(0.1f, 0.1f, 0.9f, 0.9f), out["manuel.jpg"]!!, 0f)
        assertArrayEquals(floatArrayOf(0.2f, 0.2f, 0.8f, 0.8f), out["auto.jpg"]!!, 1e-6f)
    }

    @Test
    fun cartes_sansQuad_rendLaCarteDesCropsTelleQuelle() {
        val crops = mapOf("a.jpg" to floatArrayOf(0.1f, 0.1f, 0.5f, 0.5f))
        assertEquals(crops, OcrSelectionStore.effectiveCrops(crops, emptyMap()))
    }
}
