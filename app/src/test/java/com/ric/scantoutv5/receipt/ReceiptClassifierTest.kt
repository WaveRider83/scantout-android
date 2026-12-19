package com.ric.scantoutv5.receipt

import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verrouille le classifieur de tickets ([ReceiptClassifier]) : scores additifs, seuil, et les
 * textes qui ne doivent **jamais** déclencher de fiche NDF.
 *
 * Fixtures = textes OCR réels de `qa/ndf-fixtures/` (mêmes que [ReceiptParserTest]).
 */
class ReceiptClassifierTest {

    private fun fixture(nom: String): String {
        val candidats = listOf(
            File("../qa/ndf-fixtures/$nom"),
            File("qa/ndf-fixtures/$nom"),
        )
        val f = candidats.firstOrNull { it.exists() }
        // qa/ est hors git (tickets réels = données perso) : hors poste de Ric, ces tests sont ignorés.
        assumeTrue("fixture qa/ndf-fixtures/$nom absente (hors dépôt, données perso) — test ignoré", f != null)
        return f!!.readText()
    }

    // ------------------------------------------------------------ tickets réels

    @Test
    fun `les trois tickets de reference sont detectes`() {
        for (nom in listOf("esso.txt", "chu_440.txt", "chu_1000.txt")) {
            val d = ReceiptClassifier.classer(fixture(nom))
            assertTrue("$nom doit être un ticket (score=${d.score}, indices=${d.indices})", d.estTicket)
            assertTrue("$nom doit largement dépasser le seuil", d.score >= ReceiptClassifier.SEUIL + 3)
        }
    }

    @Test
    fun `un ticket d'un lieu absent de la table reste un ticket`() {
        // Boulangerie inconnue de LieuxTable : aucun indice d'en-tête, la décision vient du total,
        // de la date et du contexte ticket.
        val d = ReceiptClassifier.classer(fixture("inconnu.txt"))
        assertTrue(d.estTicket)
        assertFalse("entete" in d.indices.joinToString())
    }

    @Test
    fun `les indices sont traces pour l'audit`() {
        val d = ReceiptClassifier.classer(fixture("esso.txt"))
        val trace = d.indices.joinToString("|")
        assertTrue(trace.contains("date"))
        assertTrue(trace.contains("total"))
        assertTrue(trace.contains("entete"))
    }

    // ------------------------------------------------------------ factures

    @Test
    fun `une facture avec date et total est detectee`() {
        // Ric 19/12 : NDF en auto si détection d'un ticket OU d'une facture.
        val d = ReceiptClassifier.classer("FACTURE N° 2026-041\nDate 12/03/2026\nTOTAL TTC 120,00")
        assertTrue("score=${d.score}, indices=${d.indices}", d.estTicket)
        assertTrue("mot-ticket" in d.indices.joinToString())
    }

    @Test
    fun `une facture sans date ou sans marqueur montant reste refusee`() {
        assertFalse(ReceiptClassifier.classer("FACTURE N° 2026-041\nTOTAL TTC 120,00").estTicket)
        assertFalse(ReceiptClassifier.classer("FACTURE N° 2026-041\nDate 12/03/2026\nAucun chiffre ici").estTicket)
    }

    // ------------------------------------------------------------ non-tickets

    @Test
    fun `texte vide ou prose ne sont pas des tickets`() {
        assertFalse(ReceiptClassifier.classer(null).estTicket)
        assertFalse(ReceiptClassifier.classer("   ").estTicket)
        assertFalse(ReceiptClassifier.classer("bonjour tout le monde").estTicket)
        assertFalse(ReceiptClassifier.classer("Réunion à 14 h, salle 3. Apporter le dossier.").estTicket)
    }

    @Test
    fun `un total et une date seuls restent sous le seuil`() {
        // 2 (total) + 2 (date) = 4 < 5 : il manque un indice corroborant (TVA, en-tête, paiement…).
        val d = ReceiptClassifier.classer("TOTAL TTC 12,30\n12/03/2026")
        assertFalse(d.estTicket)
        assertEquals(4, d.score)
    }

    @Test
    fun `une facture de type releve avec totaux et date n'est pas un ticket`() {
        // Cas limite volontairement bas : montants + date mais aucun contexte de ticket.
        val d = ReceiptClassifier.classer("RELEVE DE COMPTE\n2026\nTOTAL DES OPERATIONS 1450,00")
        assertFalse("score=${d.score}", d.estTicket)
    }

    @Test
    fun `score suffisant mais sans marqueur montant ni date ne cree pas de fiche`() {
        // En-tête + date + montant en bas, mais AUCUNE ligne TVA / TOTAL : rejeté par le verrou
        // « champs réels » (retour Ric 12/12 : une capture quelconque ne devient pas une NDF).
        val d = ReceiptClassifier.classer("BOULANGERIE DU COIN\n12/03/2026\nPAIN 2,50\nCROISSANT 1,20")
        assertFalse(d.estTicket)
    }

    @Test
    fun `total et date sans TVA ni second indice restent sous le seuil`() {
        // date(+2) + total(+2) = 4 < 5 : pas de fiche.
        val d = ReceiptClassifier.classer("TOTAL TTC 12,30\n12/03/2026")
        assertFalse(d.estTicket)
    }

    @Test
    fun `un nombre a deux decimales ne suffit jamais`() {
        val d = ReceiptClassifier.classer("Mesures : 12,30 puis 45,60")
        assertFalse(d.estTicket)
        assertEquals(0, d.score)
    }
}
