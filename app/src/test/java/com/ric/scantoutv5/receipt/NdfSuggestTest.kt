package com.ric.scantoutv5.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Suggestions par date de la fiche NDF : groupes ayant une capture le même jour. */
class NdfSuggestTest {

    private val jour = LocalDate.of(2026, 12, 18)
    private val groupes = listOf(
        GroupeDate("g1", "Chantier A", null, listOf("a1.jpg", "a2.jpg")),
        GroupeDate("g2", "Chantier B", "WOFR-00012345", listOf("b1.jpg")),
        GroupeDate("g3", "Chantier C", "WOFR-00054321", listOf("c1.jpg")),
        GroupeDate("g4", "Hier", "WOFR-00011111", listOf("d1.jpg")),
    )
    private val dates = mapOf(
        "a1.jpg" to jour,
        "a2.jpg" to jour,
        "b1.jpg" to jour,
        "c1.jpg" to jour,
        "d1.jpg" to jour.minusDays(1),
    )

    @Test
    fun `date nulle - aucune suggestion`() {
        assertTrue(NdfSuggest.groupesDuJour(null, groupes, dateDeCapture = { dates[it] }).isEmpty())
    }

    @Test
    fun `ne renvoie que les groupes du meme jour, WO en tete`() {
        val r = NdfSuggest.groupesDuJour(jour, groupes, dateDeCapture = { dates[it] })
        assertEquals(listOf("g2", "g3", "g1"), r.map { it.id })
        assertEquals("WOFR-00012345", r.first().refWo)
    }

    @Test
    fun `le groupe exclu (celui de la capture) n'est pas suggere`() {
        val r = NdfSuggest.groupesDuJour(jour, groupes, dateDeCapture = { dates[it] }, exclureId = "g2")
        assertEquals(listOf("g3", "g1"), r.map { it.id })
    }

    @Test
    fun `compte les captures du jour par groupe`() {
        val r = NdfSuggest.groupesDuJour(jour, groupes, dateDeCapture = { dates[it] })
        assertEquals(2, r.first { it.id == "g1" }.nbCaptures)
        assertEquals(1, r.first { it.id == "g2" }.nbCaptures)
    }

    @Test
    fun `refWo vide vaut absence de reference`() {
        val g = listOf(GroupeDate("x", "X", "", listOf("x.jpg")))
        val r = NdfSuggest.groupesDuJour(jour, g, dateDeCapture = { jour })
        assertEquals(1, r.size)
        assertEquals(null, r.first().refWo)
    }
}
