package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DragDropTest {

    private fun r(l: Float, t: Float, rr: Float, b: Float) = DragDrop.DragRect(l, t, rr, b)

    @Test
    fun `zone de defilement haut bas milieu`() {
        assertEquals(-1, DragDrop.zoneEdge(110f, 100f, 1000f, 160f))
        assertEquals(1, DragDrop.zoneEdge(900f, 100f, 1000f, 160f))
        assertEquals(0, DragDrop.zoneEdge(500f, 100f, 1000f, 160f))
        // bornes
        assertEquals(0, DragDrop.zoneEdge(260f, 100f, 1000f, 160f))
        assertEquals(1, DragDrop.zoneEdge(841f, 100f, 1000f, 160f))
        // liste absente / zone nulle
        assertEquals(0, DragDrop.zoneEdge(50f, 100f, 100f, 160f))
        assertEquals(0, DragDrop.zoneEdge(50f, 100f, 500f, 0f))
    }

    @Test
    fun `cible groupe simple`() {
        val t = DragDrop.resolve(
            50f, 50f,
            groups = mapOf("g1" to r(0f, 0f, 100f, 100f)),
            pages = mapOf("p1" to r(0f, 120f, 100f, 170f)),
            dragSourceGroup = "src", dragGroupId = "g2",
        )
        assertEquals("g1", t.groupId)
        assertNull(t.pageName)
    }

    @Test
    fun `cible page dans un groupe deplie`() {
        // en-tête du groupe parent en haut, ligne enfant plus bas
        val t = DragDrop.resolve(
            50f, 150f,
            groups = mapOf("parent" to r(0f, 0f, 100f, 56f)),
            pages = mapOf("enf" to r(0f, 130f, 100f, 180f)),
            dragSourceGroup = null, dragGroupId = null,
        )
        assertEquals("enf", t.pageName)
        assertNull(t.groupId)
    }

    @Test
    fun `chevauchement la plus petite zone gagne`() {
        val t = DragDrop.resolve(
            10f, 10f,
            groups = mapOf("g" to r(0f, 0f, 300f, 300f)),
            pages = mapOf("p" to r(0f, 0f, 100f, 60f)),
        )
        assertEquals("p", t.pageName)
        assertNull(t.groupId)
        // et l'inverse : l'en-tête de groupe est plus petit que la carte qui le contient
        val t2 = DragDrop.resolve(
            10f, 10f,
            groups = mapOf("g" to r(0f, 0f, 100f, 50f)),
            pages = mapOf("p" to r(0f, 0f, 300f, 300f)),
        )
        assertEquals("g", t2.groupId)
        assertNull(t2.pageName)
    }

    @Test
    fun `cibles exclues et hors cible`() {
        val t = DragDrop.resolve(
            50f, 50f,
            groups = mapOf("g" to r(0f, 0f, 100f, 100f), "desc" to r(0f, 0f, 100f, 100f)),
            pages = mapOf("p" to r(0f, 0f, 100f, 100f)),
            excludedGroups = setOf("desc"),
            excludedPages = setOf("p"),
            dragGroupId = "g",
        )
        assertNull(t.groupId)
        assertNull(t.pageName)
        val hors = DragDrop.resolve(500f, 500f, mapOf("g" to r(0f, 0f, 100f, 100f)), emptyMap())
        assertNull(hors.groupId)
        assertNull(hors.pageName)
    }
}
