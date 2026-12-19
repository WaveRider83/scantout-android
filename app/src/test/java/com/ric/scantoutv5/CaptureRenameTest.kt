package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Verrouille la partie pure du helper de renommage unique ([CaptureRename]) : assainissement du
 * nom et choix d'une cible libre (`base.jpg`, `base_2.jpg`…). La propagation des stores demande
 * un `Context` Android et n'est pas testable en JVM — elle est couverte par les tests de
 * [TicketsStore] et la vérification device.
 */
class CaptureRenameTest {

    @Test
    fun `baseSure retire les caracteres interdits par le systeme de fichiers`() {
        assertEquals("a-b-c", CaptureRename.baseSure("a/b:c"))
        assertEquals("2026-11-04_ESSO", CaptureRename.baseSure("  2026-11-04_ESSO  "))
        assertEquals("", CaptureRename.baseSure("   "))
        assertEquals("", CaptureRename.baseSure("///"))
        assertEquals(80, CaptureRename.baseSure("x".repeat(200)).length)
    }

    @Test
    fun `cibleLibre evite les collisions avec suffixe croissant`() {
        val dir = Files.createTempDirectory("capture-rename").toFile()
        try {
            val libre = CaptureRename.cibleLibre(dir, "2026-11-04_ESSO")
            assertEquals("2026-11-04_ESSO.jpg", libre?.name)

            File(dir, "2026-11-04_ESSO.jpg").writeText("1")
            assertEquals("2026-11-04_ESSO_2.jpg", CaptureRename.cibleLibre(dir, "2026-11-04_ESSO")?.name)

            File(dir, "2026-11-04_ESSO_2.jpg").writeText("2")
            assertEquals("2026-11-04_ESSO_3.jpg", CaptureRename.cibleLibre(dir, "2026-11-04_ESSO")?.name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `cibleLibre renvoie null pour un nom vide`() {
        val dir = Files.createTempDirectory("capture-rename-vide").toFile()
        try {
            assertNull(CaptureRename.cibleLibre(dir, "   "))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `seriesNames numerote dans l ordre d affichage`() {
        assertEquals(listOf("base", "base_2", "base_3"), CaptureRename.seriesNames("base", 3))
        assertEquals(listOf("2026-11-04_ESSO"), CaptureRename.seriesNames("2026-11-04_ESSO", 1))
        // assainissement appliqué au nom de base, jamais aux suffixes
        assertEquals(listOf("a-b", "a-b_2"), CaptureRename.seriesNames(" a/b ", 2))
        assertEquals(emptyList<String>(), CaptureRename.seriesNames("   ", 3))
        assertEquals(emptyList<String>(), CaptureRename.seriesNames("base", 0))
    }

    @Test
    fun `cibleLibre fonctionne sur un dossier existant`() {
        val dir = Files.createTempDirectory("capture-rename-ok").toFile()
        try {
            assertNotNull(CaptureRename.cibleLibre(dir, "photo"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
