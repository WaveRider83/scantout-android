package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C11 — formules `{systeme.champ}` après la suppression de la table « Système » :
 * la syntaxe reste reconnue, la valeur vaut vide (champ calculé laissé vide) et aucune
 * exception n'est levée ; l'éditeur signale clairement que la table n'existe plus.
 *
 * Tests en JVM pure : ni [android.content.Context] ni table réelle.
 */
class ComputedFieldsLegacySystemTest {

    private val table = TableDef(
        "t_x", "Machines",
        listOf(FieldDef("sn", "SN"), FieldDef("ville", "Ville")),
    )

    @Test
    fun `formule systeme reconnue mais valeur vide, sans exception`() {
        val seen = mutableListOf<String>()
        val out = ComputedFields.applyFormula("{systeme.tva}") { key -> seen += key; "" }
        assertEquals("", out)
        assertEquals(listOf("systeme.tva"), seen)
    }

    @Test
    fun `formule mixte - la partie locale survit, la partie systeme manque`() {
        val out = ComputedFields.applyFormula("{systeme.tva}, {sn}") { key -> if (key == "sn") "ABC" else "" }
        assertEquals("ABC", out)
    }

    @Test
    fun `message clair quand la table Systeme n existe plus`() {
        val issues = ComputedFields.formulaIssues(table, "{systeme.tva}") { null }
        assertEquals(1, issues.size)
        assertTrue(issues[0].contains("Système"))
        assertTrue(issues[0].contains("n'existe plus"))
    }

    @Test
    fun `une formule sur un champ local ne produit aucun motif`() {
        assertTrue(ComputedFields.formulaIssues(table, "{sn}") { null }.isEmpty())
    }

    @Test
    fun `syntaxe toujours valide si un schema importe porte encore la table`() {
        val legacy = TableDef(BaseSchema.LEGACY_SYSTEM_TABLE_ID, "Système", listOf(FieldDef("tva", "TVA intracom")))
        assertTrue(ComputedFields.formulaIssues(table, "{systeme.tva}") { legacy }.isEmpty())
        assertEquals(
            listOf("« systeme.tva » : champ inexistant dans Système"),
            ComputedFields.formulaIssues(table, "{systeme.tva}") { TableDef("t_scantout", "Système") },
        )
    }
}
