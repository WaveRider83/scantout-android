package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Une préférence qui désigne une table supprimée fait ressurgir un passé effacé : c'est le fantôme
 * qu'on ne veut plus. La purge ne touche jamais un nom, un modèle (`tpl_…`) ni un profil (UUID).
 */
class PrefsPurgeTest {

    private val live = setOf("t_aaaa1111", "t_bbbb2222")

    @Test
    fun `une preference pointant une table morte est retiree`() {
        val valeurs = mapOf(
            "clients_table_id" to "t_cccc3333",
            "import_default_table_id" to "t_aaaa1111",
            "technician" to "prenom nom",
        )
        assertEquals(listOf("clients_table_id"), PrefsPurge.staleKeys(valeurs, live))
    }

    @Test
    fun `les autres preferences ne sont jamais touchees`() {
        val valeurs = mapOf(
            "default_template_id" to "tpl_70eb4f5d10c5",
            "wo_profile" to "01d7f0d7-d498-4bd4-91f7-09b16db7dc31",
            "contract" to "Full Risk",
            "une_valeur_vide" to null,
        )
        assertTrue(PrefsPurge.staleKeys(valeurs, live).isEmpty())
    }

    @Test
    fun `un identifiant de table vivant est conserve`() {
        assertTrue(PrefsPurge.staleKeys(mapOf("k" to "t_bbbb2222"), live).isEmpty())
    }
}
