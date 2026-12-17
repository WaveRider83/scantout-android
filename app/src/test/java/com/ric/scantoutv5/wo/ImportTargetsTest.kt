package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cibles d'import : une table système (« Système ») ou automatique (Captures OCR) n'en est
 * jamais une, et une préférence `import_default_table_id` qui pointe dessus vaut « absente ».
 * Régression : un import écrit par erreur dans « Système » a pollué le schéma de 31 champs
 * et la suppression de la table ne produisait aucun effet visible.
 */
class ImportTargetsTest {

    private val system = TableDef("t_scantout", "Système", emptyList(), 0L, auto = false, manualRows = true, system = true)
    private val auto = TableDef("t_ocr_captures", "Captures OCR", emptyList(), 0L, auto = true)
    private val free = TableDef("t_free", "IB", emptyList(), 0L).copy(fields = listOf(FieldDef("sn", "SN", key = true)))
    private val otherFree = TableDef("t_free2", "Machines", emptyList(), 0L)
    private val schema = listOf(system, auto, free, otherFree)

    @Test
    fun `les tables systeme et automatique ne sont pas des cibles`() {
        assertFalse(ImportTargets.isTarget(system))
        assertFalse(ImportTargets.isTarget(auto))
        assertTrue(ImportTargets.isTarget(free))
    }

    @Test
    fun `la liste des cibles ne contient que les tables libres`() {
        val targets = ImportTargets.of(schema)
        assertEquals(listOf("t_free", "t_free2"), targets.map { it.id })
        assertTrue(targets.none { it.system || it.auto })
    }

    @Test
    fun `un schema sans table libre ne propose aucune cible`() {
        assertTrue(ImportTargets.of(listOf(system, auto)).isEmpty())
    }

    @Test
    fun `resolution de la table par defaut - table systeme vaut absente`() {
        assertNull(ImportTargets.resolve(schema, "t_scantout"))
        assertNull(ImportTargets.resolveId(schema, "t_scantout"))
    }

    @Test
    fun `resolution de la table par defaut - table automatique vaut absente`() {
        assertNull(ImportTargets.resolve(schema, "t_ocr_captures"))
    }

    @Test
    fun `resolution de la table par defaut - table disparue vaut absente`() {
        assertNull(ImportTargets.resolve(schema, "t_supprimee"))
        assertNull(ImportTargets.resolve(schema, null))
        assertNull(ImportTargets.resolve(schema, ""))
    }

    @Test
    fun `resolution de la table par defaut - table libre retenue`() {
        assertEquals("t_free", ImportTargets.resolve(schema, "t_free")?.id)
        assertEquals("t_free", ImportTargets.resolveId(schema, "t_free"))
        assertEquals("t_free2", ImportTargets.resolveId(schema, "t_free2"))
    }

    @Test
    fun `l absence de cible est expliquee`() {
        assertTrue(ImportTargets.NO_TARGET_HINT.contains("système"))
        assertTrue(ImportTargets.NO_TARGET_HINT.contains("Choisis une table libre"))
    }
}
