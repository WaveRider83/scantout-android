package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Bandeau « Groupe actif » : construction du chemin racine → groupe (séparateur « › »).
 * Fonction pure, vérifiée sans Android ni disque.
 */
class GroupPathLabelTest {
    private fun g(id: String, name: String, parent: String? = null) =
        CaptureGroup(id = id, name = name, createdAt = 0L, pages = emptyList(), parentId = parent)

    @Test
    fun chemin_racine_vers_feuille() {
        val groups = listOf(g("a", "SITE ALPHA"), g("b", "Service 1", "a"), g("c", "Service 2", "b"))
        assertEquals("SITE ALPHA › Service 1 › Service 2", groupPathLabel(groups, "c"))
        assertEquals("SITE ALPHA › Service 1", groupPathLabel(groups, "b"))
        assertEquals("SITE ALPHA", groupPathLabel(groups, "a"))
    }

    @Test
    fun sans_groupe_ou_groupe_supprime_rend_null() {
        assertNull(groupPathLabel(listOf(g("a", "A")), null))
        assertNull(groupPathLabel(listOf(g("a", "A")), "inconnu"))
    }

    @Test
    fun cycle_ne_part_pas_en_boucle_infinie() {
        val groups = listOf(g("a", "A", "b"), g("b", "B", "a"))
        assertNotNull(groupPathLabel(groups, "a"))
    }
}
