package com.ric.scantoutv5.receipt

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rendu HTML du partage (carte NDF 11) : tests JVM, sans Android — même doctrine que le reste
 * du package `receipt`.
 */
class RecapHtmlTest {

    private fun fiche(
        date: LocalDate? = LocalDate.of(2026, 12, 8),
        heure: LocalTime? = LocalTime.of(12, 45),
        lieu: String? = "ESSO",
        ttc: Double? = 42.5,
        tva: List<TicketsTva> = listOf(TicketsTva(20.0, 7.08), TicketsTva(5.5, 0.42)),
    ) = TicketFiche(date = date, heure = heure, lieu = lieu, ville = "Ville", type = "Carburant",
        ttc = ttc, tvaParTaux = tva, carte = true, refExterne = "T-001")

    @Test
    fun echapper_neutraliseLesBalisesEtAttributs() {
        assertEquals("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;",
            RecapHtml.echapper("<script>alert('x')</script>"))
        assertEquals("a &amp; b &quot;c&quot;", RecapHtml.echapper("a & b \"c\""))
        // Le & doit être échappé en premier, sinon « &lt; » deviendrait « &amp;lt; ».
        assertEquals("&amp;lt;", RecapHtml.echapper("&lt;"))
    }

    @Test
    fun montantEtTaux_suiventLaLocaleFrancaise() {
        assertEquals("12,40 €", RecapHtml.montant(12.4))
        assertEquals("—", RecapHtml.montant(null))
        assertEquals("—", RecapHtml.montant(Double.NaN))
        assertEquals("20 %", RecapHtml.pourcent(20.0))
        assertEquals("5,5 %", RecapHtml.pourcent(5.5))
    }

    @Test
    fun rendu_inclutImageMontantTvaEtNotes() {
        val html = RecapHtml.render(
            titre = "Décembre",
            sections = listOf(
                HtmlSection(
                    titre = null,
                    notes = null,
                    captures = listOf(
                        HtmlCapture(
                            nom = "2026-12-08_ESSO.jpg",
                            imageDataUri = "data:image/jpeg;base64,AAAA",
                            fiche = fiche(),
                            notes = listOf(TicketChamp("Projet", "Client A"), TicketChamp(null, "à refacturer")),
                            ocr = "ESSO GROUPE\nTOTAL 42,50",
                        )
                    )
                )
            ),
            genereLe = "Généré le 11/12/2026 à 01:30",
        )
        assertTrue(html.startsWith("<!doctype html>"))
        assertTrue(html.contains("data:image/jpeg;base64,AAAA"))
        assertTrue(html.contains("42,50 €"))
        assertTrue(html.contains("TVA 20 %"))
        assertTrue(html.contains("7,08 €"))
        assertTrue(html.contains("TVA 5,5 %"))
        assertTrue(html.contains("Projet : Client A"))
        assertTrue(html.contains("à refacturer"))
        assertTrue(html.contains("Décembre 2026"))
        // Le texte OCR est là, sans libellé à effacer avant de coller, et copiable d'un appui.
        assertTrue(html.contains("ESSO GROUPE"))
        assertTrue(html.contains("sCopier"))
        assertTrue(html.contains("class=\"ocr\""))
        assertTrue(html.contains("Généré le 11/12/2026 à 01:30"))
        // Aucune ressource externe : le document doit rester autonome.
        assertFalse(html.contains("http://"))
        assertFalse(html.contains("https://"))
        assertFalse(html.contains("<script src"))
        // La visionneuse est un script inclus, pas une ressource distante.
        assertTrue(html.contains("<script>"))
    }

    @Test
    fun totaux_sommentLesFichesSansDedoubler() {
        val html = RecapHtml.render(
            titre = "t",
            sections = listOf(
                HtmlSection("Groupe A", "notes de groupe", listOf(
                    HtmlCapture("a.jpg", fiche = fiche(ttc = 10.0, tva = listOf(TicketsTva(20.0, 1.67)))),
                    HtmlCapture("b.jpg", fiche = fiche(ttc = 5.5, tva = listOf(TicketsTva(20.0, 0.92)))),
                ))
            ),
            genereLe = "g",
        )
        assertTrue(html.contains("<td>Tickets</td><td>2</td>"))
        assertTrue(html.contains("<td>TTC</td><td>15,50 €</td>"))
        assertTrue(html.contains("<td>TVA 20 %</td><td>2,59 €</td>"))
        assertTrue(html.contains("notes de groupe"))
    }

    @Test
    fun lesNotesDeGroupeSontAfficheesMemeSansTitreDeSection() {
        val html = RecapHtml.renderCapture(
            titre = "t",
            sections = listOf(HtmlSection(null, "à refacturer au client", listOf(HtmlCapture("a.jpg")))),
            genereLe = "g",
        )
        assertTrue(html.contains("à refacturer au client"))
    }

    @Test
    fun ocrHostile_estEchappe() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("c.jpg", ocr = "<img src=x onerror=alert(1)>")
            ))),
            genereLe = "g",
        )
        assertTrue(html.contains("&lt;img src=x onerror=alert(1)&gt;"))
        assertFalse(html.contains("<img src=x"))
    }

    @Test
    fun sansFiche_pasDeBlocTvaNiDeTotauxInventes() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(HtmlCapture("sans_ocr.jpg")))),
            genereLe = "g",
        )
        assertTrue(html.contains("sans_ocr.jpg"))
        assertFalse(html.contains("class=\"totaux\""))
        assertFalse(html.contains("TVA"))
        assertFalse(html.contains("class=\"ocr\""))
    }

    @Test
    fun chaqueImagePorteUnLienDeTelechargementSansDupliquerSonPoids() {
        val uri = "data:image/jpeg;base64,AAAA"
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(HtmlCapture("a.jpg", imageDataUri = uri)))),
            genereLe = "g",
        )
        // Un lien par image, et un seul : le data URI n'est écrit qu'une fois (src de l'image).
        assertEquals(1, html.split("sEnr(this)").size - 1)
        assertEquals(1, html.split(uri).size - 1)
    }

    @Test
    fun laBarreProposeLeTelechargementDeToutesLesImagesDuGroupe() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("a.jpg", imageDataUri = "data:image/jpeg;base64,AA"),
                HtmlCapture("b.jpg", imageDataUri = "data:image/jpeg;base64,BB"),
                HtmlCapture("texte_seul.jpg"),
            ))),
            genereLe = "g",
        )
        assertTrue(html.contains("sTout(this)"))
        assertTrue(html.contains("Télécharger les 2 image(s) du groupe"))
    }

    @Test
    fun sansImagePasDeBarreDeTelechargement() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(HtmlCapture("sans.jpg")))),
            genereLe = "g",
        )
        assertFalse(html.contains("class=\"dlbar\""))
    }
}
