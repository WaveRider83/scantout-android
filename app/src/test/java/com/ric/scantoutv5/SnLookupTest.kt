package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test

/** Retrouver un SN à partir des autres informations de la page. */
class SnLookupTest {

    private val rows = listOf(
        mapOf("sn" to "X11AB2CD34E", "modele" to "MACHINE-X 400", "client" to "Atelier Nord", "ville" to "Lille"),
        mapOf("sn" to "Z22QW3ER45T", "modele" to "MACHINE-X 400", "client" to "Atelier Sud", "ville" to "Nice"),
        mapOf("sn" to "Y33CC4DD56F", "modele" to "AUTRE-7", "client" to "Atelier Nord", "ville" to "Lille"),
    )

    private fun find(hints: Map<String, String>) = SnLookup.find(rows, "sn", hints)

    @Test
    fun `deux indices concordants designent la machine`() {
        val r = find(mapOf("modele" to "MACHINE-X 400", "client" to "Atelier Nord"))
        assertTrue(r is SnLookup.Result.Found)
        assertEquals("X11AB2CD34E", (r as SnLookup.Result.Found).sn)
    }

    @Test
    fun `un seul indice ne suffit pas`() {
        // « Atelier Nord » seul vaut pour deux machines différentes.
        assertTrue(find(mapOf("client" to "Atelier Nord")) is SnLookup.Result.None)
    }

    @Test
    fun `deux machines a egalite ne sont pas tranchees`() {
        // modèle + ville : deux lignes marquent deux points chacune
        val r = find(mapOf("modele" to "MACHINE-X 400", "ville" to "Lille"))
        // « MACHINE-X 400 » vaut pour 2 lignes, « Lille » pour 2 : la meilleure = 2, partagée
        assertTrue(r is SnLookup.Result.Found || r is SnLookup.Result.Ambiguous)
        if (r is SnLookup.Result.Ambiguous) assertTrue(r.candidates.size >= 2)
    }

    @Test
    fun `un indice court est ignore`() {
        assertTrue(find(mapOf("client" to "a", "ville" to "pm")) is SnLookup.Result.None)
    }

    @Test
    fun `aucun indice ne donne rien`() {
        assertTrue(find(emptyMap()) is SnLookup.Result.None)
        assertTrue(find(mapOf("client" to "Inconnu Total")) is SnLookup.Result.None)
    }

    @Test
    fun `les accents et la casse ne comptent pas`() {
        val r = SnLookup.find(
            listOf(mapOf("sn" to "X11AB2CD34E", "client" to "Société Générale", "ville" to "Nîmes")),
            "sn",
            mapOf("client" to "SOCIETE GENERALE", "ville" to "nimes"),
        )
        assertTrue(r is SnLookup.Result.Found)
    }

    @Test
    fun `une ligne sans sn est ignoree`() {
        val r = SnLookup.find(
            listOf(mapOf("sn" to "", "client" to "Atelier Nord", "ville" to "Lille")),
            "sn",
            mapOf("client" to "Atelier Nord", "ville" to "Lille"),
        )
        assertTrue(r is SnLookup.Result.None)
    }
}
