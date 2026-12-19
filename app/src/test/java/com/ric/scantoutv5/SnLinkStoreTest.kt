package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Liaison groupe → SN : le SN appartient au groupe, toutes ses captures en héritent, et un SN
 * n'est proposé qu'en cas de majorité nette.
 */
class SnLinkStoreTest {

    @Test
    fun `un sn lu deux fois est propose`() {
        val d = SnLinkStore.vote(listOf("TEST123456789", "TEST123456789", null))
        assertNotNull(d)
        assertEquals("TEST123456789", d!!.sn)
        assertEquals(2, d.votes)
    }

    @Test
    fun `une seule lecture ne suffit pas`() {
        assertNull(SnLinkStore.vote(listOf("ABC123456", null, null)))
    }

    @Test
    fun `deux sn concurrents a egalite ne donnent rien`() {
        // Deux lectures, deux numéros différents : c'est deux erreurs d'OCR, pas une information.
        assertNull(SnLinkStore.vote(listOf("ABC123456", "ABC123457")))
        assertNull(SnLinkStore.vote(listOf("ABC123456", "ABC123457", "ABC123456", "ABC123457")))
    }

    @Test
    fun `la majorite nette gagne`() {
        val d = SnLinkStore.vote(listOf("ABC123456", "ABC123456", "ABC123456", "ABC999999", null))
        assertEquals("ABC123456", d!!.sn)
        assertEquals(3, d.votes)
        assertEquals(4, d.total)
    }

    @Test
    fun `la liaison se relit apres ecriture`() {
        val f = File.createTempFile("snlink", ".json").also { it.delete() }
        try {
            SnLinkStore.save(f, mapOf("g1" to SnLinkStore.Link("TEST123456789", 42L)))
            val m = SnLinkStore.load(f)
            assertEquals("TEST123456789", m["g1"]?.sn)
            assertEquals(42L, m["g1"]?.atMs)
        } finally {
            f.delete()
        }
    }

    @Test
    fun `un fichier absent ou casse ne fait pas echouer`() {
        val absent = File("/tmp/nexistepas_" + System.nanoTime() + ".json")
        assertTrue(SnLinkStore.load(absent).isEmpty())
        val casse = File.createTempFile("snlink_bad", ".json")
        try {
            casse.writeText("{pas du json")
            assertTrue(SnLinkStore.load(casse).isEmpty())
        } finally {
            casse.delete()
        }
    }
}
