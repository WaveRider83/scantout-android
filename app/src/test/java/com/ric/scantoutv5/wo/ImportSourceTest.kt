package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Normalisation des liens de partage + classification des échecs (pur, JVM). */
class ImportSourceTest {

    private val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)

    @Test
    fun `sharepoint xlsx reçoit download=1 sans perdre le jeton`() {
        val url = "https://acme.sharepoint.com/:x:/g/personal/ric_acme_onmicrosoft_com/EaBcD?e=SECRET"
        val out = ImportSource.normalizeShareUrl(url)!!
        assertTrue(out.contains("download=1"))
        assertTrue(out.contains("e=SECRET"))
        assertTrue(out.startsWith("https://acme.sharepoint.com/:x:/g/"))
    }

    @Test
    fun `download déjà présent est remplacé, pas dupliqué`() {
        val out = ImportSource.normalizeShareUrl("https://acme.sharepoint.com/:x:/g/abc?download=0&e=t")!!
        assertEquals(1, Regex("download=").findAll(out).count())
        assertTrue(out.contains("download=1"))
        assertTrue(out.contains("e=t"))
    }

    @Test
    fun `google sheets devient un export xlsx`() {
        val out = ImportSource.normalizeShareUrl("https://docs.google.com/spreadsheets/d/1AbC-d_ef9/edit#gid=0")!!
        assertEquals("https://docs.google.com/spreadsheets/d/1AbC-d_ef9/export?format=xlsx", out)
    }

    @Test
    fun `1drv ms est laissé aux redirections`() {
        val url = "https://1drv.ms/x/s!AbCdEf"
        assertEquals(url, ImportSource.normalizeShareUrl(url))
    }

    @Test
    fun `lien non http rejeté`() {
        assertNull(ImportSource.normalizeShareUrl(""))
        assertNull(ImportSource.normalizeShareUrl("   "))
        assertNull(ImportSource.normalizeShareUrl("file:///sdcard/x.xlsx"))
    }

    @Test
    fun `magic zip reconnu`() {
        assertTrue(ImportSource.isXlsxZip(zip))
        assertFalse(ImportSource.isXlsxZip(byteArrayOf(0x25, 0x50, 0x44, 0x46))) // %PDF
        assertFalse(ImportSource.isXlsxZip(byteArrayOf(0x50, 0x4B)))
        assertFalse(ImportSource.isXlsxZip("<!doctype html>".toByteArray()))
    }

    @Test
    fun `401 et 403 sont des liens protégés`() {
        assertEquals(LinkFailure.PROTECTED, ImportSource.classifyFetchFailure(401, "https://x", null, false))
        assertEquals(LinkFailure.PROTECTED, ImportSource.classifyFetchFailure(403, "https://x", null, false))
    }

    @Test
    fun `redirection vers une page de connexion est un lien protégé`() {
        assertEquals(
            LinkFailure.PROTECTED,
            ImportSource.classifyFetchFailure(200, "https://login.microsoftonline.com/common/oauth2", "text/html", false),
        )
        assertEquals(
            LinkFailure.PROTECTED,
            ImportSource.classifyFetchFailure(200, "https://accounts.google.com/ServiceLogin", "text/html", false),
        )
    }

    @Test
    fun `page HTML SharePoint non téléchargée est un lien protégé`() {
        assertEquals(
            LinkFailure.PROTECTED,
            ImportSource.classifyFetchFailure(200, "https://acme.sharepoint.com/:x:/g/abc", "text/html; charset=utf-8", false),
        )
    }

    @Test
    fun `html ou pdf hors cloud ne sont pas un xlsx`() {
        assertEquals(LinkFailure.NOT_XLSX, ImportSource.classifyFetchFailure(200, "https://exemple.fr/f.pdf", "application/pdf", false))
        assertEquals(LinkFailure.NOT_XLSX, ImportSource.classifyFetchFailure(200, "https://exemple.fr/a", "text/html", false))
    }

    @Test
    fun `réponse zip valide`() {
        assertNull(ImportSource.classifyFetchFailure(200, "https://acme.sharepoint.com/x", "application/octet-stream", true))
    }

    @Test
    fun `erreur réseau ou serveur`() {
        assertEquals(LinkFailure.NETWORK, ImportSource.classifyFetchFailure(0, null, null, false))
        assertEquals(LinkFailure.NETWORK, ImportSource.classifyFetchFailure(500, "https://x", "text/html", false))
    }

    @Test
    fun `nom de cache stable et nom affiché`() {
        val a = ImportSource.cacheFileName("https://x/y")
        assertEquals(a, ImportSource.cacheFileName("https://x/y"))
        assertTrue(a.startsWith("import_link_"))
        assertTrue(a.endsWith(".xlsx"))
        assertEquals("Classeur%20test.xlsx".let { java.net.URLDecoder.decode(it, "UTF-8") },
            ImportSource.displayNameFromUrl("https://x/Classeur%20test.xlsx?download=1"))
        assertEquals("classeur partagé.xlsx", ImportSource.displayNameFromUrl("https://x/:x:/g/token"))
    }
}
