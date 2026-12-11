package com.ric.scantoutv5.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * Verrouille le pré-remplissage OCR → fiche NDF ([ticketFromRecord]) et la détection « NDF »
 * ([texteEstNdf]). Kotlin pur, JVM uniquement.
 */
class TicketPrefillTest {

    private fun record(
        lieu: String? = "Esso La Ciotat",
        ville: String? = "La Ciotat",
        paiement: Paiement? = Paiement.CB,
        categorie: Categorie = Categorie.STATION_SERVICE,
        tva: List<TvaLigne> = listOf(TvaLigne(20.0, 1.40)),
    ) = ReceiptRecord(
        lieu = lieu,
        lieuBrut = "ESSO LA CIOTAT",
        ville = ville,
        type = "Carburant",
        categorie = categorie,
        sousType = null,
        date = LocalDate.of(2026, 12, 10),
        mois = YearMonth.of(2026, 12),
        heure = LocalTime.of(14, 32),
        montantTtc = 8.58,
        tva = tva.firstOrNull(),
        tvaParTaux = tva,
        paiement = paiement,
        referenceExterne = null,
        confiance = Confiance.HAUTE,
        alternativesMontant = emptyList(),
    )

    @Test
    fun `record nul donne une fiche vide`() {
        assertEquals(TicketFiche(), ticketFromRecord(null))
    }

    @Test
    fun `record complet est recopie sans invention`() {
        val f = ticketFromRecord(record())
        assertEquals(LocalDate.of(2026, 12, 10), f.date)
        assertEquals(LocalTime.of(14, 32), f.heure)
        assertEquals("Esso La Ciotat", f.lieu)
        assertEquals("La Ciotat", f.ville)
        assertEquals("Carburant", f.type)
        assertEquals(8.58, f.ttc!!, 1e-9)
        assertEquals(listOf(TicketsTva(20.0, 1.40)), f.tvaParTaux)
        assertEquals(true, f.carte)
        // les notes dynamiques et l'anomalie ne sont jamais inventées
        assertTrue(f.champs.isEmpty())
        assertNull(f.noteAnomalie)
        assertNull(f.refExterne)
    }

    @Test
    fun `paiement especes et inconnu sont traduits`() {
        assertEquals(false, ticketFromRecord(record(paiement = Paiement.ESPECES)).carte)
        assertNull(ticketFromRecord(record(paiement = null)).carte)
    }

    @Test
    fun `texte non vide classe en ticket est NDF`() {
        val texte = "ESSO LA CIOTAT\nSTATION SERVICE\n12/03/2026\nTOTAL TTC 8,58\nTVA 20% 1,40"
        assertTrue(texteEstNdf(texte))
    }

    @Test
    fun `texte vide ou non classable n'est pas NDF`() {
        assertFalse(texteEstNdf(null))
        assertFalse(texteEstNdf("   "))
        assertFalse(texteEstNdf("bonjour tout le monde"))
    }
}
