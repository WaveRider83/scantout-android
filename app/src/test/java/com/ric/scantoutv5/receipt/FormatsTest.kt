package com.ric.scantoutv5.receipt

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** Formats d'affichage uniques (fiches NDF, récap HTML) : rendu identique avant/après. */
class FormatsTest {

    @Test
    fun euros_formateEnFrancais() {
        assertEquals("12,40 €", Formats.euros(12.4))
        assertEquals("0,00 €", Formats.euros(0.0))
        assertEquals("—", Formats.euros(null))
        assertEquals("—", Formats.euros(Double.NaN))
        assertEquals("—", Formats.euros(Double.POSITIVE_INFINITY))
    }

    @Test
    fun pourcent_entierSansDecimaleInutile() {
        assertEquals("18,5 %", Formats.pourcent(18.5))
        assertEquals("20 %", Formats.pourcent(20.0))
        assertEquals("5,5 %", Formats.pourcent(5.5))
    }

    @Test
    fun dateHeure_respecteLesFormats() {
        val fiche = TicketFiche(date = LocalDate.of(2026, 12, 8), heure = LocalTime.of(9, 5))
        assertEquals("08/12/2026 · 09:05", Formats.dateHeure(fiche))
        assertEquals("08/12/2026", Formats.dateHeure(TicketFiche(date = LocalDate.of(2026, 12, 8))))
        assertEquals("date ?", Formats.dateHeure(TicketFiche()))
    }
}
