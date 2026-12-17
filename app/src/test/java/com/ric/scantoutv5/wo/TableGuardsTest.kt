package com.ric.scantoutv5.wo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Refus explicites : aucune opération de schéma ne se contente de « ne rien faire ».
 * La suppression d'une table système renvoie un motif affichable au lieu de sortir en silence.
 */
class TableGuardsTest {

    private val system = TableDef("t_scantout", "Système", emptyList(), 0L, manualRows = true, system = true)
    private val auto = TableDef("t_ocr_captures", "Captures OCR", emptyList(), 0L, auto = true)
    private val free = TableDef("t_free", "IB", listOf(FieldDef("sn", "SN", key = true), FieldDef("modality", "Modality")))

    @Test
    fun `suppression d'une table systeme refusee avec motif`() {
        val reason = TableGuards.deleteRefusal(system)
        assertNotNull(reason)
        assertTrue(reason!!.contains("non supprimable"))
        assertTrue(reason.contains("Système"))
    }

    @Test
    fun `suppression d'une table automatique refusee avec motif`() {
        val reason = TableGuards.deleteRefusal(auto)
        assertNotNull(reason)
        assertTrue(reason!!.contains("non supprimable"))
    }

    @Test
    fun `suppression d'une table libre permise`() {
        assertNull(TableGuards.deleteRefusal(free))
    }

    @Test
    fun `suppression d'une table introuvable refusee avec motif`() {
        val reason = TableGuards.deleteRefusal(null)
        assertNotNull(reason)
        assertTrue(reason!!.contains("introuvable"))
    }

    @Test
    fun `champ introuvable - motif au lieu du silence`() {
        assertNull(TableGuards.fieldRefusal(free, "sn"))
        assertNotNull(TableGuards.fieldRefusal(free, "f_absent"))
        assertTrue(TableGuards.fieldRefusal(free, "f_absent")!!.contains("Champ introuvable"))
        assertTrue(TableGuards.fieldRefusal(null, "sn")!!.contains("Table introuvable"))
    }

    @Test
    fun `creation de champ - libelle vide ou table absente refusees`() {
        assertNull(TableGuards.addFieldRefusal(free, "Serial No."))
        assertNotNull(TableGuards.addFieldRefusal(free, "   "))
        assertTrue(TableGuards.addFieldRefusal(null, "X")!!.contains("Table introuvable"))
    }

    @Test
    fun `resultat d'operation - succes et refus portent leur motif`() {
        val ok: SchemaOp<Unit> = SchemaOp.Ok(Unit)
        assertTrue(ok.succeeded)
        assertNull(ok.refusal)

        val refused: SchemaOp<Unit> = SchemaOp.Refused("Table système — non supprimable")
        assertFalse(refused.succeeded)
        assertTrue(refused.refusal!!.contains("non supprimable"))
        assertNull(refused.valueOrNull)

        val created: SchemaOp<FieldDef> = SchemaOp.Ok(FieldDef("f_1", "SN"))
        assertTrue(created.valueOrNull?.id == "f_1")
    }
}
