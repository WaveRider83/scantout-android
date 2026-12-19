package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.ReceiptClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le memo du classifieur ne doit jamais servir un verdict périmé : la valeur n'est réutilisée que
 * si le texte OCR de la capture est identique. Ces tests vérifient le contrat, pas l'implémentation.
 */
class NdfAutoMemoTest {

    private val ticket = listOf(
        "BOULANGERIE DUPONT",
        "12 RUE DE LA PAIX 75002 PARIS",
        "TICKET 1234",
        "01/12/2026",
        "TVA 20% 2,08",
        "TOTAL TTC 12,50",
        "CB 12,50",
    ).joinToString("\n")

    private val pasUnTicket = "Recette de cuisine\nFaire revenir les oignons dix minutes."

    @Test
    fun `verdict stable sur appels repetes`() {
        val premier = NdfAuto.estTicket("stable.jpg", ticket)
        repeat(20) { assertEquals(premier, NdfAuto.estTicket("stable.jpg", ticket)) }
        assertTrue("le memo doit avoir enregistre la capture", NdfAuto.memoSize() >= 1)
    }

    @Test
    fun `texte different reclassifie au lieu de resservir le memo`() {
        val avant = NdfAuto.estTicket("x.jpg", ticket)
        val attenduApres = ReceiptClassifier.classer(pasUnTicket).estTicket
        val apres = NdfAuto.estTicket("x.jpg", pasUnTicket)
        assertEquals(attenduApres, apres)
        // Les deux textes sont bien des entrées distinctes : aucune contamination croisée.
        assertEquals(avant, NdfAuto.estTicket("x.jpg", ticket))
    }

    @Test
    fun `texte vide ou absent jamais classe ticket`() {
        assertFalse(NdfAuto.estTicket("null.jpg", null))
        assertFalse(NdfAuto.estTicket("blank.jpg", "   \n \n"))
    }

    @Test
    fun `captures distinctes ne partagent pas leur verdict`() {
        val a = NdfAuto.estTicket("a.jpg", ticket)
        NdfAuto.estTicket("b.jpg", pasUnTicket)
        assertEquals(a, NdfAuto.estTicket("a.jpg", ticket))
        assertEquals(ReceiptClassifier.classer(pasUnTicket).estTicket, NdfAuto.estTicket("b.jpg", pasUnTicket))
    }
}
