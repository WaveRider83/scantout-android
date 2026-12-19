package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cibles d'import : une table automatique (« Captures OCR ») n'en est jamais une, et une
 * préférence `import_default_table_id` qui pointe sur une table absente vaut « absente ».
 *
 * Depuis C11 la table « Système » n'existe plus du tout : elle n'est plus dans le schéma,
 * donc `resolve("t_scantout")` rend null par absence, sans drapeau dédié.
 */
class ImportTargetsTest {

    private val auto = TableDef("t_ocr_captures", "Captures OCR", emptyList(), 0L, auto = true)
    private val free = TableDef("t_free", "IB", emptyList(), 0L).copy(fields = listOf(FieldDef("sn", "SN", key = true)))
    private val otherFree = TableDef("t_free2", "Machines", emptyList(), 0L)
    private val schema = listOf(auto, free, otherFree)

    @Test
    fun `une table automatique n est pas une cible, une table libre oui`() {
        assertFalse(ImportTargets.isTarget(auto))
        assertTrue(ImportTargets.isTarget(free))
        assertTrue(ImportTargets.isTarget(otherFree))
    }

    @Test
    fun `la liste des cibles ne contient que les tables libres`() {
        val targets = ImportTargets.of(schema)
        assertEquals(listOf("t_free", "t_free2"), targets.map { it.id })
        assertTrue(targets.none { it.auto })
    }

    @Test
    fun `un schema sans table libre ne propose aucune cible`() {
        assertTrue(ImportTargets.of(listOf(auto)).isEmpty())
    }

    @Test
    fun `la table heritee Systeme est absente du schema et jamais resolue`() {
        assertNull(ImportTargets.resolve(schema, BaseSchema.LEGACY_SYSTEM_TABLE_ID))
        assertNull(ImportTargets.resolveId(schema, BaseSchema.LEGACY_SYSTEM_TABLE_ID))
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
        assertTrue(ImportTargets.NO_TARGET_HINT.contains("automatique"))
        assertTrue(ImportTargets.NO_TARGET_HINT.contains("Choisis une table libre"))
    }
}
