package com.ric.scantoutv5

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Distinction « jamais analysé » / « analysé, sélection vide validée » et règle « la sélection
 * validée par l'utilisateur n'est jamais réécrite par l'analyse automatique » (trace `#ocr`).
 *
 * Sans la trace explicite, une capture dont l'utilisateur a désélectionné toutes les zones
 * (texte `""`) a un `textOf` nul — indiscernable d'une capture jamais OCRisée — et le prochain
 * `NdfAuto.analyserCapture` / partage / renommage relançait `ocrCaptureFile` en ré-sélectionnant
 * toutes les zones.
 */
class OcrSelectionAnalyseTest {

    private fun json(entries: Map<String, Any?>): JSONObject {
        val obj = JSONObject()
        entries.forEach { (k, v) ->
            when (v) {
                null -> {}
                is List<*> -> obj.put(k, JSONArray(v))
                else -> obj.put(k, v)
            }
        }
        return obj
    }

    @Test
    fun captureJamaisAnalysee_aBesoinDUnOcr() {
        val obj = json(mapOf("a.jpg#rot" to "90", "a.jpg#quad" to "0.1,0.1,0.9,0.9"))
        assertFalse(OcrSelectionStore.analysee(obj, "a.jpg"))
        assertTrue(OcrSelectionStore.peutEcrireOcr(obj, "a.jpg"))
        assertNull(OcrSelectionStore.texteDe(obj, "a.jpg"))
    }

    @Test
    fun texteVideValide_estAnalyseMaisResteSansTexte() {
        // L'utilisateur a désélectionné toutes les zones : zones absentes, texte "", trace #ocr.
        val obj = json(mapOf("b.jpg#text" to "", "b.jpg#ocr" to true))
        assertNull(OcrSelectionStore.texteDe(obj, "b.jpg"))
        assertFalse("le texte vide ne fabrique pas une entrée OCR", OcrSelectionStore.textsOf(obj).containsKey("b.jpg"))
        // …mais la capture ne doit PAS être confondue avec « jamais analysée ».
        assertTrue(OcrSelectionStore.analysee(obj, "b.jpg"))
        assertFalse("l'OCR automatique ne doit pas réécrire une sélection vide validée",
            OcrSelectionStore.peutEcrireOcr(obj, "b.jpg"))
    }

    @Test
    fun texteVideSansTrace_resteIndistinguableEtRelanceUnOcr() {
        // Ancien état (avant la trace) : `#text` vide sans `#ocr` — on ne peut pas savoir si
        // c'est une désélection ou une écriture parasite, l'OCR redevient possible.
        val obj = json(mapOf("c.jpg#text" to "   "))
        assertNull(OcrSelectionStore.texteDe(obj, "c.jpg"))
        assertFalse(OcrSelectionStore.analysee(obj, "c.jpg"))
        assertTrue(OcrSelectionStore.peutEcrireOcr(obj, "c.jpg"))
    }

    @Test
    fun selectionPartielleValidée_nePEtEtreReecriteParLOcrAuto() {
        val obj = json(mapOf("d.jpg" to listOf("LIGNE 1"), "d.jpg#text" to "LIGNE 1", "d.jpg#ocr" to true))
        assertEquals("LIGNE 1", OcrSelectionStore.texteDe(obj, "d.jpg"))
        assertTrue(OcrSelectionStore.analysee(obj, "d.jpg"))
        assertFalse(OcrSelectionStore.peutEcrireOcr(obj, "d.jpg"))
    }

    @Test
    fun legacyAvecTexte_estAnalyseSansTrace() {
        // Capture d'avant la trace : un texte non vide suffit à considérer la capture analysée.
        val obj = json(mapOf("e.jpg" to listOf("ZONE A", "ZONE B")))
        assertEquals("ZONE A\nZONE B", OcrSelectionStore.texteDe(obj, "e.jpg"))
        assertTrue(OcrSelectionStore.analysee(obj, "e.jpg"))
        assertFalse(OcrSelectionStore.peutEcrireOcr(obj, "e.jpg"))
    }

    @Test
    fun traceSeule_neFabriquePasDeTexte_etSuffixeConnu() {
        val obj = json(mapOf("f.jpg#ocr" to true))
        assertTrue(OcrSelectionStore.textsOf(obj).isEmpty())
        assertNull(OcrSelectionStore.texteDe(obj, "f.jpg"))
        assertTrue(OcrSelectionStore.analysee(obj, "f.jpg"))
        assertTrue("le suffixe doit survivre à remove/renameKeys",
            OcrSelectionStore.SUFFIXES.contains(OcrSelectionStore.SUFFIX_ANALYZED))
    }
}
