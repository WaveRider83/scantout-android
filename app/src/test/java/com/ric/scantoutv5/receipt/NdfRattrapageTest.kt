package com.ric.scantoutv5.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/**
 * Verrouille le rattrapage NDF (groupe déclaré NDF ⇒ fiche d'office même si le classifieur dit
 * non) : sur le ticket de parking réel qui avait échoué sur S22 (« ndf decembre »), la date du
 * ticket doit être lue par [ReceiptParser] et donner le nom `2026-12-18_CHU`.
 *
 * JVM pure : classifieur + parseur + pré-remplissage + nommage, sans Android.
 */
class NdfRattrapageTest {

    /** Texte OCR exact de la capture 1 du groupe « ndf decembre » (S22, 21/12/2026). */
    private val texteParking = listOf(
        "Nimes CHU P7",
        "ENTREE LE 18/12/26 A 08:43",
        "EQUIPEMENT: E2P7 N:2",
        "TICKET ID :57942",
    ).joinToString("\n")

    @Test
    fun `parking - classifieur negatif mais date du ticket lue et nomme`() {
        // Le classifieur ne reconnaît pas un ticket (pas de montant) : hors groupe NDF il n'y a
        // rien, dans un groupe NDF la fiche est écrite d'office (forceNdf).
        assertFalse(ReceiptClassifier.classer(texteParking).estTicket)

        val r = ReceiptParser.parse(texteParking)
        assertEquals(LocalDate.of(2026, 12, 18), r.date)
        assertEquals("Parking", r.type)
        assertEquals("Nimes CHU P7", r.lieu)
        assertNull(r.ville)

        val fiche = ticketFromRecord(r)
        assertEquals(LocalDate.of(2026, 12, 18), fiche.date)
        assertEquals("Parking", fiche.type)

        // Même avec une date photo différente (21/12), la date du ticket gagne.
        assertEquals(
            "2026-12-18_CHU",
            NdfName.proposer(texteParking, LocalDate.of(2026, 12, 21), fiche.ville),
        )
    }

    @Test
    fun `parking - texte OCR complet releve sur S22, meme verdict et meme nom`() {
        val complet = listOf(
            "L témoin trim", "1", "Nimes CHU P7", "siméti",
            "ENTREE LE 18/12/26 A 08:43", "EQUIPEMENT: E2P7 N:2", "TICKET ID :57942",
            "SCANNER VOTRE TITRE", "CODE BARRE VERS LE HAUT", "NOGE",
        ).joinToString("\n")
        assertFalse(ReceiptClassifier.classer(complet).estTicket)
        val r = ReceiptParser.parse(complet)
        assertEquals(LocalDate.of(2026, 12, 18), r.date)
        assertEquals("Parking", r.type)
        val fiche = ticketFromRecord(r)
        assertEquals("2026-12-18_CHU", NdfName.proposer(complet, LocalDate.of(2026, 12, 21), fiche.ville))
    }

    @Test
    fun `parking - sans date sur le ticket, la date photo sert de repli`() {
        val texte = "Nimes CHU P7\nEQUIPEMENT: E2P7 N:2\nTICKET ID :57942"
        val photo = LocalDate.of(2026, 12, 21)
        assertNull(ReceiptParser.parse(texte).date)
        assertEquals("2026-12-21_CHU", NdfName.proposer(texte, photo, null))
    }
}
