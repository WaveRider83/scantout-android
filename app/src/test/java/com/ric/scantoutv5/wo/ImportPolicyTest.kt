package com.ric.scantoutv5.wo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Politique de lecture/provenance à l'import : un import local sur une table déjà liée
 * ne doit ni lever la lecture seule en silence, ni laisser une provenance périmée.
 */
class ImportPolicyTest {

    private val linkedReadOnly = TableDef(
        "t_link", "Planning", emptyList(), 0L,
        source = TableSource(TableSource.TYPE_SAF, uri = "content://p/1", displayName = "Planning.xlsx", lastSyncAt = 5L),
        readOnly = true,
    )
    private val linkedEditable = linkedReadOnly.copy(readOnly = false)
    private val free = TableDef("t_free", "Machines", emptyList(), 0L)

    @Test
    fun `defaut lecture seule - table libre`() {
        assertFalse(ImportPolicy.defaultReadOnly(ImportPolicy.KIND_LOCAL, free))
        assertTrue(ImportPolicy.defaultReadOnly(TableSource.TYPE_SAF, free))
        assertTrue(ImportPolicy.defaultReadOnly(TableSource.TYPE_LINK, free))
        assertFalse(ImportPolicy.defaultReadOnly(ImportPolicy.KIND_LOCAL, null))
        assertTrue(ImportPolicy.defaultReadOnly(TableSource.TYPE_SAF, null))
    }

    @Test
    fun `defaut lecture seule - table liee conserve la politique en vigueur`() {
        assertTrue(ImportPolicy.defaultReadOnly(ImportPolicy.KIND_LOCAL, linkedReadOnly))
        assertTrue(ImportPolicy.defaultReadOnly(ImportPolicy.KIND_LOCAL, linkedEditable).not())
        assertTrue(ImportPolicy.defaultReadOnly(TableSource.TYPE_SAF, linkedEditable).not())
    }

    @Test
    fun `un import local sur une table liee la detache`() {
        assertTrue(ImportPolicy.detachesSource(ImportPolicy.KIND_LOCAL, linkedReadOnly))
        assertTrue(ImportPolicy.detachesSource(ImportPolicy.KIND_LOCAL, linkedEditable))
        assertFalse(ImportPolicy.detachesSource(ImportPolicy.KIND_LOCAL, free))
        assertFalse(ImportPolicy.detachesSource(TableSource.TYPE_SAF, linkedReadOnly))
        assertFalse(ImportPolicy.detachesSource(TableSource.TYPE_LINK, linkedReadOnly))
    }

    @Test
    fun `confirmation exigee pour detacher meme en gardant la lecture seule`() {
        assertTrue(ImportPolicy.requiresConfirmation(ImportPolicy.KIND_LOCAL, linkedReadOnly, readOnlyChoice = true))
        assertTrue(ImportPolicy.requiresConfirmation(ImportPolicy.KIND_LOCAL, linkedReadOnly, readOnlyChoice = false))
    }

    @Test
    fun `confirmation exigee quand la lecture seule d'une table liee est levee`() {
        assertTrue(ImportPolicy.requiresConfirmation(TableSource.TYPE_SAF, linkedReadOnly, readOnlyChoice = false))
        assertFalse(ImportPolicy.requiresConfirmation(TableSource.TYPE_SAF, linkedReadOnly, readOnlyChoice = true))
    }

    @Test
    fun `aucune confirmation pour un premier import`() {
        assertFalse(ImportPolicy.requiresConfirmation(ImportPolicy.KIND_LOCAL, free, readOnlyChoice = false))
        assertFalse(ImportPolicy.requiresConfirmation(TableSource.TYPE_SAF, free, readOnlyChoice = true))
        assertFalse(ImportPolicy.requiresConfirmation(TableSource.TYPE_SAF, free, readOnlyChoice = false))
        assertFalse(ImportPolicy.requiresConfirmation(TableSource.TYPE_LINK, linkedEditable, readOnlyChoice = false))
    }

    @Test
    fun `message de confirmation - detachement nomme le classeur et Recharger`() {
        val msg = ImportPolicy.confirmationMessage(ImportPolicy.KIND_LOCAL, linkedReadOnly, readOnlyChoice = true)
        assertNotNull(msg)
        assertTrue(msg!!.contains("Planning.xlsx"))
        assertTrue(msg.contains("détacher"))
        assertTrue(msg.contains("Recharger"))
        assertFalse(msg.contains("prochaine synchro"))
    }

    @Test
    fun `message de confirmation - detachement + levee de la lecture seule`() {
        val msg = ImportPolicy.confirmationMessage(ImportPolicy.KIND_LOCAL, linkedReadOnly, readOnlyChoice = false)!!
        assertTrue(msg.contains("détacher"))
        assertTrue(msg.contains("prochaine synchro remplacera les valeurs"))
        assertTrue(msg.contains("n'écrit jamais dans le classeur"))
    }

    @Test
    fun `message de confirmation - levee seule, sans nom de classeur`() {
        val msg = ImportPolicy.confirmationMessage(TableSource.TYPE_SAF, linkedReadOnly, readOnlyChoice = false)!!
        assertTrue(msg.contains("prochaine synchro remplacera les valeurs"))
        assertFalse(msg.contains("détacher"))
    }

    @Test
    fun `aucun message quand rien ne change`() {
        assertNull(ImportPolicy.confirmationMessage(ImportPolicy.KIND_LOCAL, free, readOnlyChoice = false))
        assertNull(ImportPolicy.confirmationMessage(TableSource.TYPE_SAF, linkedReadOnly, readOnlyChoice = true))
    }
}
