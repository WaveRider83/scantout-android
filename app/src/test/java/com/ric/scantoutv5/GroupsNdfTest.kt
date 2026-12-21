package com.ric.scantoutv5

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verrouille le groupe déclaré « notes de frais » : persistance tolérante `ndf` dans
 * `groups.json` (clé écrite seulement si vrai, absente = false) et héritage par `parentId`.
 * JVM pure (lecture/sérialisation sans Context).
 */
class GroupsNdfTest {

    private fun groupe(id: String, parentId: String? = null, ndf: Boolean = false) =
        CaptureGroup(id = id, name = "G-$id", createdAt = 1L, pages = emptyList(), parentId = parentId, ndf = ndf)

    // ------------------------------------------------------------ persistance

    @Test
    fun serialize_ecritNdfSeulementSiVrai() {
        val arr = GroupsStore.serializeGroups(listOf(groupe("a", ndf = true), groupe("b", ndf = false)))
        assertTrue(arr.getJSONObject(0).getBoolean("ndf"))
        assertFalse(arr.getJSONObject(1).has("ndf"))
    }

    @Test
    fun parse_absentVautFaux_etRelitNdfVrai() {
        val legacy = """{"groups":[{"id":"a","name":"Ancien","createdAt":5,"pages":[]}]}"""
        assertFalse(GroupsStore.parseGroups(legacy).single().ndf)

        val raw = JSONObject().put("groups", GroupsStore.serializeGroups(listOf(groupe("a", ndf = true)))).toString()
        assertTrue(GroupsStore.parseGroups(raw).single().ndf)
    }

    @Test
    fun allerRetour_conserveNdfEtLeReste() {
        val originaux = listOf(
            groupe("p", ndf = true).copy(notes = "n", pages = listOf("x.jpg")),
            groupe("c", parentId = "p"),
        )
        val raw = JSONObject().put("groups", GroupsStore.serializeGroups(originaux)).toString()
        val relus = GroupsStore.parseGroups(raw)
        assertEquals(originaux, relus)
    }

    // -------------------------------------------------------------- héritage

    @Test
    fun estNdf_direct_ou_heriteDuParent() {
        val groups = listOf(
            groupe("racine", ndf = true),
            groupe("enfant", parentId = "racine"),
            groupe("petit", parentId = "enfant"),
            groupe("autre"),
            groupe("autre-enfant", parentId = "autre"),
        )
        assertTrue(GroupsStore.estNdf(groups, "racine"))
        assertTrue(GroupsStore.estNdf(groups, "enfant"))
        assertTrue(GroupsStore.estNdf(groups, "petit"))
        assertFalse(GroupsStore.estNdf(groups, "autre"))
        assertFalse(GroupsStore.estNdf(groups, "autre-enfant"))
        assertFalse(GroupsStore.estNdf(groups, null))
    }

    @Test
    fun estNdf_neBouclePasSurUnCycleDeParents() {
        val groups = listOf(
            groupe("a", parentId = "b"),
            groupe("b", parentId = "a"),
        )
        assertFalse(GroupsStore.estNdf(groups, "a"))
    }
}
