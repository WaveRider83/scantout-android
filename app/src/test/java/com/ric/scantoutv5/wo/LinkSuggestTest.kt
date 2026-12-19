package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La liaison entre deux tables utilisateur se propose à partir des INDEX réels : la colonne dont
 * les valeurs recouvrent celles du champ, puis le sens du libellé. Fixtures inventées.
 */
class LinkSuggestTest {

    private val index = listOf(
        LinkSuggest.Index("t_wo", "wo", "f_ser", "Serial No.", listOf("SN-AAAA-0001", "SN-AAAA-0002", "SN-BBBB-0003")),
        LinkSuggest.Index("t_cli", "Clients", "f_nom", "Nom", listOf("Client A", "Client B")),
        LinkSuggest.Index("t_ville", "Villes", "f_cp", "Code postal", listOf("75001", "13001")),
    )

    @Test
    fun `les valeurs reelles designent la table d'accueil`() {
        val champs = listOf("SN-AAAA-0001", "SN-AAAA-0002", "SN-AAAA-0001")
        val top = LinkSuggest.rank("SN wo", champs, index, "t_sondes").first()
        assertEquals("t_wo", top.tableId)
        assertEquals("f_ser", top.fieldId)
        assertEquals(1.0, top.overlap, 0.001)
        assertTrue(top.reason().contains("100 %"))
    }

    @Test
    fun `a defaut de valeurs, le sens du libelle suffit`() {
        val top = LinkSuggest.rank("Code(s) produit (GTIN)", emptyList(), index, "t_sondes")
        // Aucun recouvrement mesurable : rien de pertinent ne doit être proposé.
        assertTrue(top.isEmpty())
        val nom = LinkSuggest.rank("Nom du client", emptyList(), index, "t_sondes").first()
        assertEquals("t_cli", nom.tableId)
        assertTrue(nom.byLabel)
    }

    @Test
    fun `un recouvrement partiel prime sur un libelle trompeur`() {
        val champs = listOf("SN-AAAA-0001", "SN-AAAA-0002", "INCONNU-9999", "AUTRE-8888")
        val top = LinkSuggest.rank("CP", champs, index, "t_sondes")
        assertEquals("t_wo", top.first().tableId)
        assertEquals(0.5, top.first().overlap, 0.001)
    }

    @Test
    fun `la table du champ n'est jamais sa propre cible`() {
        val candidats = LinkSuggest.rank("Serial No.", listOf("SN-AAAA-0001"), index, "t_wo")
        assertTrue(candidats.none { it.tableId == "t_wo" })
    }

    @Test
    fun `des valeurs trop courtes ne prouvent rien`() {
        val indexCourt = listOf(
            LinkSuggest.Index("t_x", "X", "f_x", "X", listOf("1", "2", "3")),
        )
        val candidats = LinkSuggest.rank("Y", listOf("1", "2"), indexCourt, null)
        assertTrue(candidats.isEmpty())
    }
}
