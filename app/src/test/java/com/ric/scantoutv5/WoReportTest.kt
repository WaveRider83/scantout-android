package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Extraction n° WO / date d'un rapport d intervention (PDF reçu par mail).
 * Texte synthétique : aucun contenu client réel dans le dépôt public.
 */
class WoReportTest {

    private val texteRapport = """
        RAPPORT D INTERVENTION
        N° du rapport :123456	N° de la demande :	N° du Work Order :WOFR-00012345
        Nom de l'ingénieur : Description de l'intervention : Début Fin Total
        Camille Test Déplacement 18/12/2026 11:40 18/12/2026 13:20 01h 40m
        Signature, date et heure : 18/12/2026 14:16
    """.trimIndent()

    @Test
    fun `numero de WO et date d'intervention lus sur un rapport d intervention`() {
        val e = WoReport.extraire(texteRapport, "WOFR-00012345_123456_CLI000415_MACH00001_2026-12-18.pdf")
        assertEquals("WOFR-00012345", e.wo)
        assertEquals(LocalDate.of(2026, 12, 18), e.date)
        assertEquals("123456", e.rapport)
    }

    @Test
    fun `texte sans nom de fichier reconnaissable donne quand meme WO et date`() {
        val e = WoReport.extraire(texteRapport, null)
        assertEquals("WOFR-00012345", e.wo)
        assertEquals(LocalDate.of(2026, 12, 18), e.date)
    }

    @Test
    fun `OCR bruite - espaces autour du tiret et No a la place de N°`() {
        val t = "No du Work Order : WOFR - 00012345\nDébut 03/01/2027"
        val e = WoReport.extraire(t, null)
        assertEquals("WOFR-00012345", e.wo)
        assertEquals(LocalDate.of(2027, 1, 3), e.date)
    }

    @Test
    fun `repli sur le nom de fichier quand le texte ne porte pas le numero`() {
        val e = WoReport.extraire("Rapport d'intervention illisible", "WOFR-00012345_123456_CLI000415_MACH00001_2026-12-18.pdf")
        assertEquals("WOFR-00012345", e.wo)
        assertEquals(LocalDate.of(2026, 12, 18), e.date)
    }

    @Test
    fun `la date du nom de fichier prime sur une date plus ancienne du texte`() {
        val t = "N° du Work Order :WOFR-00012345\nDébut 17/12/2026"
        val e = WoReport.extraire(t, "WOFR-00012345_123456_2026-12-18.pdf")
        assertEquals(LocalDate.of(2026, 12, 18), e.date)
    }

    @Test
    fun `document sans WO ni date - champs nuls`() {
        val e = WoReport.extraire("bonjour ceci n'est pas un rapport", "facture.pdf")
        assertNull(e.wo)
        assertNull(e.date)
        assertNull(e.rapport)
    }

    @Test
    fun `validation du format saisi a la main`() {
        assertTrue(WoReport.estWoValide("WOFR-00012345"))
        assertTrue(WoReport.estWoValide("  wofr-00012345 "))
        assertFalse(WoReport.estWoValide("12345"))
        assertFalse(WoReport.estWoValide(""))
    }

    @Test
    fun `normalisation - espaces retires, tiret court, majuscules`() {
        assertEquals("WOFR-00012345", WoReport.normaliserWo("wofr–00012 345"))
    }
}
