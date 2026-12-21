package com.ric.scantoutv5

import com.ric.scantoutv5.wo.BaseRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `candidats gtin depuis le texte ocr`() {
        val ocr = "Ticket EAN 4006381333931\nref 01234567890128 code 12345678"
        val c = FicheLookup.candidates(ocr, emptyList(), "gtin")
        assertTrue(c.contains("4006381333931"))
        assertTrue(c.contains("01234567890128"))
        assertTrue(c.contains("12345678"))
        assertFalse(c.any { it == "123" })
    }

    @Test
    fun `candidats sn depuis le groupe et l ocr`() {
        val c = FicheLookup.candidates("SN: SN12345", listOf("SN12345", "SN99999"), "sn")
        assertEquals(listOf("SN12345", "SN99999"), c)
    }

    @Test
    fun `candidats wo depuis l ocr et le groupe`() {
        val c = FicheLookup.candidates(
            "N° du Work Order :WOFR-00012345",
            listOf("WOFR_00099999"),
            "wo_numero",
        )
        assertTrue(c.contains("WOFR-00012345"))
        assertTrue(c.contains("WOFR_00099999"))
    }

    @Test
    fun `candidats dedoublonnes casse accents espaces`() {
        val ocr = "EAN 4006381333931\n4006381333931"
        val c = FicheLookup.candidates(ocr, listOf("  4006381333931 "), "gtin")
        assertEquals(listOf("4006381333931"), c)

        val noms = FicheLookup.candidates("", listOf("Acme Énergie", "acme energie", "  ACME  ÉNERGIE "), "customer")
        assertEquals(listOf("Acme Énergie"), noms)
    }

    @Test
    fun `aucun candidat quand rien a proposer`() {
        assertTrue(FicheLookup.candidates(null, emptyList(), "sn").isEmpty())
        assertTrue(FicheLookup.candidates("", emptyList(), "gtin").isEmpty())
        assertTrue(FicheLookup.candidates("pas de chiffres ici", emptyList(), "gtin").isEmpty())
        assertTrue(FicheLookup.candidates("", emptyList(), "wo_numero").isEmpty())
        assertTrue(FicheLookup.candidates("", emptyList(), "customer").isEmpty())
    }

    @Test
    fun `cles de persistance du champ lie`() {
        // Fiche groupe : préfixe « grp: », distinct de la fiche capture du même groupe.
        assertEquals("grp:g1", FicheLookupKeys.groupe("g1"))
        assertEquals("g1", FicheLookupKeys.capture("g1", "2026-12-21_ACME.jpg"))
        assertFalse(FicheLookupKeys.groupe("g1") == FicheLookupKeys.capture("g1", "x.jpg"))
        // Fiche capture : forme historique — id du groupe, sinon nom de fichier.
        assertEquals("photo.jpg", FicheLookupKeys.capture(null, "photo.jpg"))
        assertEquals("photo.jpg", FicheLookupKeys.capture("  ", "photo.jpg"))
    }
}
