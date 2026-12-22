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
    fun `heure de debut lue sur la ligne Debut ou premiere date-heure du rapport`() {
        val e = WoReport.extraire(texteRapport, "WOFR-00012345_123456_2026-12-18.pdf")
        assertEquals("11:40", e.heure)
        assertEquals("11:40", WoReport.extraire("N° du Work Order :WOFR-00012345\nDébut 18/12/2026 11:40\nFin 18/12/2026 13:20", null).heure)
        // Sans heure dans le texte : aucune valeur inventée.
        assertNull(WoReport.extraire("N° du Work Order :WOFR-00012345\nDébut 17/12/2026", null).heure)
        // Heure hors bornes ignorée.
        assertNull(WoReport.extraire("N° du Work Order :WOFR-00012345\n18/12/2026 27:90", null).heure)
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

    @Test
    fun `motif par defaut - forme underscore du PDF (WOFR_00012345)`() {
        val e = WoReport.extraire("N° du Work Order :WOFR_00012345", null)
        assertEquals("WOFR_00012345", e.wo)
    }

    @Test
    fun `motif par defaut - tiret dans le nom de fichier`() {
        val e = WoReport.extraire("Rapport illisible", "WOFR-00012345_123456_CLI000415_MACH00001_2026-12-18.pdf")
        assertEquals("WOFR-00012345", e.wo)
    }

    @Test
    fun `motif par defaut - espace entre prefixe et chiffres normalise en tiret`() {
        val e = WoReport.extraire("N° du Work Order : WOFR 00012345", null)
        assertEquals("WOFR-00012345", e.wo)
        assertEquals("WOFR-00012345", WoReport.normaliserWo("WOFR 00012345"))
    }

    @Test
    fun `motif par defaut - underscore conserve a la normalisation`() {
        assertEquals("WOFR_00012345", WoReport.normaliserWo("wofr_00012345"))
    }

    @Test
    fun `motif par defaut - ne matche pas un suffixe alphanumerique colle ni un mot qui contient WO`() {
        assertNull(WoReport.extraire("reference WOFR00012345x", null).wo)
        assertNull(WoReport.extraire("reference WOFR-00012345x", null).wo)
        assertNull(WoReport.extraire("AWOFR-00012345", null).wo)
        assertNull(WoReport.extraire("DEWOFR_00012345", null).wo)
    }

    @Test
    fun `motif personnalise applique au texte et au nom de fichier`() {
        val e = WoReport.extraire("Rapport REF-1234 du 18/12/2026", "autre.pdf", """REF-\d{4}""")
        assertEquals("REF-1234", e.wo)
        val f = WoReport.extraire("Rapport sans reference", "REF-5678_2026-12-18.pdf", """REF-\d{4}""")
        assertEquals("REF-5678", f.wo)
        assertTrue(WoReport.estWoValide("REF-1234", """REF-\d{4}"""))
        assertFalse(WoReport.estWoValide("WOFR-00012345", """REF-\d{4}"""))
    }

    @Test
    fun `motif invalide - aucun numero extrait, aucun crash`() {
        val e = WoReport.extraire("N° du Work Order :WOFR_00012345", "WOFR-00012345_2026-12-18.pdf", "(")
        assertNull(e.wo)
        assertEquals(LocalDate.of(2026, 12, 18), e.date)
        assertFalse(WoReport.estWoValide("WOFR-00012345", "("))
        assertFalse(WoReport.motifValide("("))
        assertTrue(WoReport.motifValide(""))
        assertTrue(WoReport.motifValide("   "))
    }

    @Test
    fun `numero de serie extrait de la ligne dediee sans confondre le matricule`() {
        val t = texteRapport + "\nNuméro de série :            X11AB2CD34E\nMatricule:                   CLI-000415\nDébut 18/12/2026 11:40"
        val e = WoReport.extraire(t, "WOFR-00012345_123456_CLI000415_MACH00001_2026-12-18.pdf")
        assertEquals("X11AB2CD34E", e.sn)
        assertEquals("WOFR-00012345", e.wo)
        assertEquals("123456", e.rapport)
    }

    @Test
    fun `OCR deux colonnes - libelle accentue segmente, valeur sur une autre ligne`() {
        // Relevé OCR réel d'un rapport à deux colonnes : « sếrie » (e circonflexe + accent),
        // puis la colonne de gauche s'intercale entre le libellé et sa valeur.
        val t = "Matricule:\nALFR-MACH0001\ntel\nNuméro de sếrie :\nEmail du Client :\nX11AB2CD34E\nen.com\nhme@exemple\n" +
            "N° du Work Order :WOFR-00012345"
        val e = WoReport.extraire(t, null)
        assertEquals("X11AB2CD34E", e.sn)
        assertEquals("WOFR-00012345", e.wo)
    }

    @Test
    fun `ligne de serie - un mot sans chiffre ni la reference WO n'est pris pour un SN`() {
        val t = "Numero de serie :\nEmail du Client :\nService\nWOFR-00012345\nX11AB2CD34E"
        assertEquals("X11AB2CD34E", WoReport.extraire(t, null).sn)
    }

    @Test
    fun `OCR sans accent - Numero de serie, casse et espaces`() {
        val t = "Numero de serie :   z22qw3er45t\nN° du Work Order :WOFR-00012345"
        val e = WoReport.extraire(t, null)
        assertEquals("Z22QW3ER45T", e.sn)
        assertEquals("WOFR-00012345", e.wo)
    }

    @Test
    fun `la ligne de serie prime sur le matricule quand les deux portent une forme de SN`() {
        val t = "Matricule: X11AB2CD34E\nNumero de serie : Z22QW3ER45T\nN° du Work Order :WOFR-00012345"
        val formes = SnFormat.shapesOf(listOf("X11AB2CD34E"))
        val e = WoReport.extraire(t, null, null, formes)
        assertEquals("Z22QW3ER45T", e.sn)
    }

    @Test
    fun `repli par forme connue de la base quand la ligne de serie manque`() {
        val formes = SnFormat.shapesOf(listOf("X11AB2CD34E"))
        val t = "Rapport d'intervention\nMachine X11AB2CD34E\nN° du Work Order :WOFR-00012345"
        val e = WoReport.extraire(t, null, null, formes)
        assertEquals("X11AB2CD34E", e.sn)
    }

    @Test
    fun `le matricule n'est jamais pris pour un numero de serie`() {
        val formes = SnFormat.shapesOf(listOf("X11AB2CD34E"))
        val t = "N° du Work Order :WOFR-00012345\nMatricule: X11AB2CD34E\n"
        val e = WoReport.extraire(t, null, null, formes)
        assertNull(e.sn)
        // Sans forme connue ni ligne de série : aucun SN inventé.
        assertNull(WoReport.extraire("bonjour", null).sn)
    }

    @Test
    fun `comparaison de SN - casse et espaces ignores`() {
        assertTrue(WoReport.memeSn("x11ab2cd34e", " X11AB2CD34E "))
        assertTrue(WoReport.memeSn("X11 AB2 CD34E", "X11AB2CD34E"))
        assertFalse(WoReport.memeSn("X11AB2CD34E", "Z22QW3ER45T"))
        assertFalse(WoReport.memeSn(null, "X11AB2CD34E"))
        assertFalse(WoReport.memeSn("", ""))
        assertEquals("X11AB2CD34E", WoReport.normaliserSn(" x11ab2cd34e "))
    }
}
