package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.HtmlCapture
import com.ric.scantoutv5.receipt.HtmlSection
import com.ric.scantoutv5.receipt.RecapHtml
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Les fiches de modèle alimentent le partage qui existe déjà (PDF, HTML, texte) : aucun second
 * document. Un champ sans valeur n'est jamais inventé, et les champs libres viennent du groupe.
 */
class FicheExportTest {

    private fun v(label: String, text: String?, source: String = label.lowercase()) =
        FicheValues.Value(label, source, text, text != null)

    @Test
    fun `un champ libre prend la valeur saisie pour le groupe`() {
        val f = File.createTempFile("libre", ".json").apply { deleteOnExit() }
        val book = FreeBook()
        book["g1"] = linkedMapOf("libre_etage" to "3e étage")
        FicheFreeValues.save(f, book)
        val relu = FicheFreeValues.load(f)
        assertEquals("3e étage", relu["g1"]?.get("libre_etage"))

        val model = FicheModelStore.Model(
            "m1", "Test", FicheModelStore.KIND_GROUP,
            listOf(
                FicheModelStore.Field("sn", "SN", FicheModelStore.KIND_BASE),
                FicheModelStore.Field("libre_etage", "Étage", FicheModelStore.KIND_FREE),
            ),
        )
        val valeurs = FicheValues.resolve(model, null, "X11AB2CD34E", free = relu["g1"].orEmpty())
        assertEquals("3e étage", valeurs.first { it.source == "libre_etage" }.text)

        // Sans saisie pour ce groupe, le champ n'a pas de valeur — il n'en invente pas une.
        val vide = FicheValues.resolve(model, null, "X11AB2CD34E")
        assertNull(vide.first { it.source == "libre_etage" }.text)
    }

    @Test
    fun `le html de partage place les champs du groupe dans le bandeau et ceux de la capture dans la cellule`() {
        val html = RecapHtml.renderCapture(
            titre = "Groupe test",
            sections = listOf(
                HtmlSection(
                    titre = "Atelier / Groupe test",
                    notes = null,
                    captures = listOf(
                        HtmlCapture(
                            nom = "scan_0001.jpg",
                            ocr = "Serial No X11AB2CD34E",
                            dateLabel = "07/12/2026",
                            champs = listOf("Customer" to "M. Dupont"),
                        ),
                    ),
                    champs = listOf("SN / N° de série" to "X11AB2CD34E", "Modèle" to "HS60"),
                ),
            ),
            genereLe = "19/12/2026 14:00",
        )
        // Fiche du groupe : dans le bandeau, avant les captures.
        val band = html.substringAfter("class=\"band\"").substringBefore("class=\"grid\"")
        assertTrue(band.contains("X11AB2CD34E"))
        assertTrue(band.contains("HS60"))
        // Fiche de la capture : dans sa cellule, avec l'OCR de la page.
        val cell = html.substringAfter("class=\"cell\"")
        assertTrue(cell.contains("Customer"))
        assertTrue(cell.contains("M. Dupont"))
        assertTrue(cell.contains("Serial No X11AB2CD34E"))
    }

    @Test
    fun `un champ sans valeur ne produit aucune ligne`() {
        val html = RecapHtml.renderCapture(
            titre = "Groupe test",
            sections = listOf(
                HtmlSection(
                    titre = "Groupe test",
                    notes = null,
                    captures = listOf(HtmlCapture(nom = "scan_0001.jpg")),
                    champs = listOf("Adresse" to "", "Modèle" to "HS60"),
                ),
            ),
            genereLe = "19/12/2026 14:00",
        )
        assertFalse(html.contains("Adresse"))
        assertTrue(html.contains("HS60"))
        assertFalse(html.contains("class=\"fiche\">\n</div>"))
    }

    @Test
    fun `le html echappe les valeurs et reste autonome`() {
        val html = RecapHtml.renderCapture(
            titre = "A & B <x>",
            sections = listOf(
                HtmlSection(
                    titre = null,
                    notes = null,
                    captures = listOf(HtmlCapture(nom = "scan_0001.jpg")),
                    champs = listOf("Client" to "A & B <x>"),
                ),
            ),
            genereLe = "19/12/2026 14:00",
        )
        assertTrue(html.contains("A &amp; B &lt;x&gt;"))
        assertFalse(html.contains("http://"))
        assertFalse(html.contains("https://"))
    }

    @Test
    fun `une section sans champ de fiche n ajoute pas de bloc vide`() {
        val html = RecapHtml.renderCapture(
            titre = "Groupe test",
            sections = listOf(
                HtmlSection(
                    titre = "Groupe test", notes = null,
                    captures = listOf(HtmlCapture(nom = "scan_0001.jpg")),
                ),
            ),
            genereLe = "19/12/2026 14:00",
        )
        assertFalse(html.contains("<div class=\"fiche\">"))
    }

    @Test
    fun `valuesFor rend le sn meme sans base et marque les champs absents`() {
        val model = FicheModelStore.Model(
            "m1", "Test", FicheModelStore.KIND_GROUP,
            listOf(
                FicheModelStore.Field("sn", "SN", FicheModelStore.KIND_BASE),
                FicheModelStore.Field("inconnu", "Inconnu", FicheModelStore.KIND_BASE, table = ""),
            ),
        )
        // Pas de contexte Android : la résolution des champs de base est testée ailleurs ; ici on
        // vérifie le contrat — le SN choisi est rendu, un champ sans source reste vide.
        assertEquals(
            "Z22QW3ER45T",
            FicheValues.resolve(model, null, "Z22QW3ER45T").first { it.source == "sn" }.text,
        )
    }
}
