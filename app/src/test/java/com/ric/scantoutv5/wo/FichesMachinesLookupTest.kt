package com.ric.scantoutv5.wo

import com.ric.scantoutv5.FicheLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Mapping source de fiche → colonne réelle de la table des machines, puis recherche
 * insensible casse/accents/espaces (SN, Customer, GTIN, Model(MES)).
 */
class FichesMachinesLookupTest {

    private fun champ(id: String, label: String, key: Boolean = false) =
        FieldDef(id = id, label = label, type = FieldType.TEXT, key = key)

    private val table = TableDef(
        id = "t_x", label = "Machines",
        fields = listOf(
            champ("a1", "Serial No.", key = true),
            champ("b2", "Customer"),
            champ("c3", "Code(s) produit (GTIN)"),
            champ("d4", "Model(MES)"),
        ),
    )
    private val cols = FichesMachines.colsFor(table)
    private val rows = listOf(
        BaseRow("r1", mapOf("a1" to "SN12345", "b2" to "Acme Énergie", "c3" to "01234567890128", "d4" to "MES-500"), 0L, 0L),
        BaseRow("r2", mapOf("a1" to "SN99999", "b2" to "Beta SARL", "c3" to "4006381333931", "d4" to "MES-700"), 0L, 0L),
    )

    private fun find(source: String, value: String): BaseRow? =
        FichesMachines.columnFor(source, table, cols)?.let { FicheLookup.find(rows, it, value) }

    @Test
    fun `chaque source de fiche vise la bonne colonne`() {
        assertEquals("a1", FichesMachines.columnFor("sn", table, cols))
        assertEquals("b2", FichesMachines.columnFor("customer", table, cols))
        assertEquals("b2", FichesMachines.columnFor("client_nom", table, cols))
        assertEquals("c3", FichesMachines.columnFor("gtin", table, cols))
        assertEquals("d4", FichesMachines.columnFor("modele", table, cols))
        // Un id de colonne passe tel quel (colonnes proposées par BaseSchema.all).
        assertEquals("c3", FichesMachines.columnFor("c3", table, cols))
        assertNull(FichesMachines.columnFor("inconnu", table, cols))
    }

    @Test
    fun `recherche par sn casse et espaces`() {
        assertEquals("r1", find("sn", "sn12345")?.id)
        assertEquals("r1", find("sn", "  SN12345 ")?.id)
        assertNull(find("sn", "SN00000"))
    }

    @Test
    fun `recherche par customer accents casse espaces`() {
        assertEquals("r1", find("customer", "acme energie")?.id)
        assertEquals("r2", find("customer", "BETA  sarl")?.id)
        assertNull(find("customer", "Acme"))
    }

    @Test
    fun `recherche par gtin`() {
        assertEquals("r1", find("gtin", "01234567890128")?.id)
        assertEquals("r1", find("gtin", " 01234567890128 ")?.id)
        assertEquals("r2", find("gtin", "4006381333931")?.id)
        assertNull(find("gtin", "123"))
    }

    @Test
    fun `recherche par model mes insensible a la casse`() {
        assertEquals("r1", find("modele", "mes-500")?.id)
        assertEquals("r1", find("modele", "  MES-500 ")?.id)
        assertEquals("r2", find("modele", "MES-700")?.id)
        assertNull(find("modele", "MES-999"))
    }

    @Test
    fun `source inconnue ou valeur vide ne trouve rien`() {
        assertNull(find("inconnu", "SN12345"))
        assertNull(find("sn", "   "))
    }
}
