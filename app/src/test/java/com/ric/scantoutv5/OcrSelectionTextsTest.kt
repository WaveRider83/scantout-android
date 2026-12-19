package com.ric.scantoutv5

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `OcrSelectionStore.textsOf` : extrait les textes de TOUTES les captures d'un
 * `ocr_selection.json` déjà parsé, en une seule passe (avant : un `readText()` + `JSONObject`
 * du fichier entier par capture — bloquant en composition des badges NDF).
 *
 * Même sémantique que `textOf` : texte validé (`#text`) sinon zones sélectionnées jointes.
 */
class OcrSelectionTextsTest {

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
    fun texteValide_prioritaireSurZones() {
        val obj = json(
            mapOf(
                "a.jpg" to listOf("ZONE1", "ZONE2"),
                "a.jpg#text" to "TEXTE VALIDÉ",
            )
        )
        assertEquals(mapOf("a.jpg" to "TEXTE VALIDÉ"), OcrSelectionStore.textsOf(obj))
    }

    @Test
    fun sansTexteValide_zonesJointes() {
        val obj = json(mapOf("b.jpg" to listOf("LIGNE 1", "LIGNE 2")))
        assertEquals(mapOf("b.jpg" to "LIGNE 1\nLIGNE 2"), OcrSelectionStore.textsOf(obj))
    }

    @Test
    fun rotationEtCrop_nePolluentPasLesCles() {
        val obj = json(
            mapOf(
                "c.jpg#text" to "TEXTE C",
                "c.jpg#rot" to "90",
                "c.jpg#crop" to "0.1,0.1,0.9,0.9",
                "c.jpg#quad" to "0.1,0.2,0.7,0.2,0.7,0.9,0.1,0.9",
            )
        )
        val out = OcrSelectionStore.textsOf(obj)
        assertEquals(setOf("c.jpg"), out.keys)
        assertEquals("TEXTE C", out["c.jpg"])
    }

    @Test
    fun quadSeul_neFabriquePasDeTexte_etSurvitALaSuppression() {
        // Une capture sans OCR mais avec un quad (#quad) ne doit pas apparaître dans les textes…
        val obj = json(mapOf("f.jpg#quad" to "0.1,0.2,0.7,0.2,0.7,0.9,0.1,0.9"))
        assertTrue(OcrSelectionStore.textsOf(obj).isEmpty())
        // …et son suffixe doit être connu de la liste UNIQUE (remove/renameKeys s'appuient dessus).
        assertTrue(OcrSelectionStore.SUFFIXES.contains("#quad"))
    }

    @Test
    fun quadBrut_releveMaisJamaisAppliqueAuRendu() {
        // Cadre non fiable : les quatre coins sont mémorisés (#quadraw) mais ne doivent JAMAIS
        // entrer dans le recadrage automatique — la photo est gardée telle quelle.
        val obj = json(mapOf("g.jpg#quadraw" to "0.1,0.2,0.7,0.2,0.7,0.9,0.1,0.9"))
        assertTrue(OcrSelectionStore.quadsOf(obj).isEmpty())
        assertTrue(OcrSelectionStore.effectiveCrops(emptyMap(), OcrSelectionStore.quadsOf(obj)).isEmpty())
        // …et le suffixe doit survivre à remove/renameKeys (liste UNIQUE).
        assertTrue(OcrSelectionStore.SUFFIXES.contains("#quadraw"))
        // Un texte OCR de la même capture ne doit pas être confondu avec une clé de quad.
        assertEquals(setOf("g.jpg"), OcrSelectionStore.textsOf(json(mapOf(
            "g.jpg#text" to "TEXTE G",
            "g.jpg#quadraw" to "0.1,0.2,0.7,0.2,0.7,0.9,0.1,0.9",
        ))).keys)
    }

    @Test
    fun sansTexteNiZones_absentDeLaMap() {
        val obj = json(mapOf("d.jpg#rot" to "0", "e.jpg" to "", "e.jpg#text" to "   "))
        assertFalse(OcrSelectionStore.textsOf(obj).containsKey("d.jpg"))
        assertFalse(OcrSelectionStore.textsOf(obj).containsKey("e.jpg"))
        assertTrue(OcrSelectionStore.textsOf(obj).isEmpty())
    }
}
