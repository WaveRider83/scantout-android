package com.ric.scantoutv5

import com.ric.scantoutv5.wo.BaseRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FicheLookupTest {

    private val rows = listOf(
        BaseRow("r1", mapOf("sn" to "SN12345", "customer" to "Acme Énergie", "gtin" to "01234567890128", "modele" to "MES-500"), 0L, 0L),
        BaseRow("r2", mapOf("sn" to "SN99999", "customer" to "Beta SARL", "gtin" to "4006381333931", "modele" to "MES-700"), 0L, 0L),
    )

    @Test
    fun `recherche par sn`() {
        assertEquals("r1", FicheLookup.find(rows, "sn", "SN12345")?.id)
        assertEquals("r1", FicheLookup.find(rows, "sn", "  sn12345 ")?.id)
        assertNull(FicheLookup.find(rows, "sn", "SN00000"))
    }

    @Test
    fun `recherche par customer accents et casse`() {
        assertEquals("r1", FicheLookup.find(rows, "customer", "acme energie")?.id)
        assertEquals("r2", FicheLookup.find(rows, "customer", "BETA  sarl")?.id)
        assertNull(FicheLookup.find(rows, "customer", "Acme"))
    }

    @Test
    fun `recherche par gtin`() {
        assertEquals("r2", FicheLookup.find(rows, "gtin", "4006381333931")?.id)
        assertEquals("r1", FicheLookup.find(rows, "gtin", " 01234567890128 ")?.id)
        assertNull(FicheLookup.find(rows, "gtin", "123"))
    }

    @Test
    fun `recherche par model`() {
        assertEquals("r1", FicheLookup.find(rows, "modele", "MES-500")?.id)
        assertEquals("r1", FicheLookup.find(rows, "modele", "  mes-500 ")?.id)
        assertEquals("r2", FicheLookup.find(rows, "modele", "mes-700")?.id)
        assertNull(FicheLookup.find(rows, "modele", "mes-999"))
    }

    @Test
    fun `champ absent ou valeur vide ne trouve rien`() {
        assertNull(FicheLookup.find(rows, "inconnu", "SN12345"))
        assertNull(FicheLookup.find(rows, "sn", "   "))
        assertNull(FicheLookup.find(rows, "sn", ""))
    }
}
