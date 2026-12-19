package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * C11 — la table « Système » a été supprimée du produit : plus aucune création, et une
 * installation héritée la perd à la première lecture du schéma (migration idempotente),
 * ses données étant archivées dans `files/_removed/`.
 *
 * [BaseSchema.dropLegacySystemTable] est la fonction exacte que `BaseSchema.all()` applique :
 * ces tests tournent donc en JVM pure, sans `Context`.
 */
class SystemTableRemovalTest {

    private fun t(id: String, label: String = id) = TableDef(id, label)

    @Test
    fun `un schema sans table Systeme n est pas recree`() {
        val schema = listOf(t("t_free", "IB"), t("t_ocr_captures", "Captures OCR").copy(auto = true))
        assertEquals(schema, BaseSchema.dropLegacySystemTable(schema))
        assertTrue(BaseSchema.dropLegacySystemTable(emptyList()).isEmpty())
    }

    @Test
    fun `une table heritee t_scantout est retiree et le reste conserve`() {
        val free = t("t_free", "IB")
        val legacy = t(BaseSchema.LEGACY_SYSTEM_TABLE_ID, "Système")
        assertEquals(listOf(free), BaseSchema.dropLegacySystemTable(listOf(legacy, free)))
    }

    @Test
    fun `migration idempotente - deux passes donnent le meme resultat`() {
        val once = BaseSchema.dropLegacySystemTable(listOf(t(BaseSchema.LEGACY_SYSTEM_TABLE_ID), t("t_a")))
        val twice = BaseSchema.dropLegacySystemTable(once)
        // Comparaison sur les identifiants : `createdAt` est l'heure de construction et peut
        // différer d'une milliseconde entre deux passes, ce qui ne dit rien de l'idempotence.
        assertEquals(once.map { it.id }, twice.map { it.id })
        assertEquals(listOf("t_a"), twice.map { it.id })
    }

    @Test
    fun `le fichier de donnees herite est archive, jamais efface`() {
        assertEquals(
            "base_data_t_scantout_20261217-101500.json",
            BaseSchema.removedDataArchiveName("base_data_t_scantout.json", "20261217-101500"),
        )
        assertEquals(
            "base_data_t_scantout_20261217-101500.json.bak",
            BaseSchema.removedDataArchiveName("base_data_t_scantout.json.bak", "20261217-101500"),
        )
    }

    @Test
    fun `l archivage deplace les donnees dans _removed sans les perdre, et se rejoue sans effet`() {
        val files = Files.createTempDirectory("c11-files").toFile()
        try {
            File(files, "base_data_t_scantout.json").writeText("[]")
            File(files, "base_data_t_scantout.json.bak").writeText("[{\"id\":\"r_1\"}]")
            File(files, "base_data_t_autre.json").writeText("[]")

            BaseSchema.archiveLegacyData(files, "20261217-101500")

            assertFalse(File(files, "base_data_t_scantout.json").exists())
            assertFalse(File(files, "base_data_t_scantout.json.bak").exists())
            assertEquals("[]", File(files, "_removed/base_data_t_scantout_20261217-101500.json").readText())
            assertEquals("[{\"id\":\"r_1\"}]", File(files, "_removed/base_data_t_scantout_20261217-101500.json.bak").readText())
            // Le reste de la base n'est jamais touché.
            assertEquals("[]", File(files, "base_data_t_autre.json").readText())

            // Rejouée, la migration ne crée ni ne détruit plus rien.
            BaseSchema.archiveLegacyData(files, "20261217-101600")
            assertEquals(
                listOf("base_data_t_scantout_20261217-101500.json", "base_data_t_scantout_20261217-101500.json.bak"),
                File(files, "_removed").list()!!.sorted(),
            )

            // Aucun fichier hérité : rien à archiver, aucun dossier créé.
            val vide = Files.createTempDirectory("c11-vide").toFile()
            try {
                BaseSchema.archiveLegacyData(vide, "20261217-101700")
                assertFalse(File(vide, "_removed").exists())
            } finally { vide.deleteRecursively() }
        } finally {
            files.deleteRecursively()
        }
    }
}
