package com.ric.scantoutv5.wo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Provenance d'une table : sérialisation et rétro-compatibilité. */
class TableSourceTest {

    @Test
    fun `aller-retour JSON complet`() {
        val src = TableSource(
            type = TableSource.TYPE_SAF,
            uri = "content://com.microsoft.skydrive.documents/document/abc",
            displayName = "Planning 2027.xlsx",
            sheetName = "Janvier",
            signature = "deadbeef",
            lastSyncAt = 1_700_000_000_000L,
            persistable = true,
        )
        val back = TableSource.fromJson(src.toJson())!!
        assertEquals(src, back)
    }

    @Test
    fun `lien de partage sans uri`() {
        val src = TableSource(type = TableSource.TYPE_LINK, url = "https://exemple.sharepoint.com/:x:/g/xyz", lastSyncAt = 42L)
        val json = src.toJson()
        assertFalse(json.has("uri"))
        assertFalse(json.has("persistable"))
        assertEquals(src, TableSource.fromJson(json))
    }

    @Test
    fun `accepte les clés historiques snake_case`() {
        val o = JSONObject()
            .put("type", "saf")
            .put("uri", "content://x/y")
            .put("display_name", "Classeur.xlsx")
            .put("sheet_name", "Feuille 1")
            .put("last_sync", 99L)
        val src = TableSource.fromJson(o)!!
        assertEquals("Classeur.xlsx", src.displayName)
        assertEquals("Feuille 1", src.sheetName)
        assertEquals(99L, src.lastSyncAt)
    }

    @Test
    fun `type absent ou vide renvoie null`() {
        assertNull(TableSource.fromJson(JSONObject()))
        assertNull(TableSource.fromJson(JSONObject().put("type", " ")))
    }

    @Test
    fun `TableDef sans liaison ne réécrit pas de clés`() {
        val t = TableDef("t_1", "Machines", emptyList(), 0L)
        val json = t.toJson()
        assertFalse(json.has("source"))
        assertFalse(json.has("readOnly"))
        assertEquals(t, TableDef.fromJson(json))
    }

    @Test
    fun `TableDef liée en lecture seule survit à l'aller-retour`() {
        val t = TableDef(
            "t_2", "Planning", emptyList(), 0L, auto = false, manualRows = false, system = false,
            source = TableSource(TableSource.TYPE_SAF, uri = "content://p/1", displayName = "p.xlsx", lastSyncAt = 5L),
            readOnly = true,
        )
        val json = t.toJson()
        assertTrue(json.has("source"))
        assertTrue(json.getBoolean("readOnly"))
        assertEquals(t, TableDef.fromJson(json))
    }

    @Test
    fun `BaseRow marque une saisie locale et reste rétro-compatible`() {
        val legacy = JSONObject().put("id", "r_1").put("createdAt", 1L).put("updatedAt", 1L)
            .put("values", JSONObject().put("f_x", "v"))
        assertFalse(BaseRow.fromJson(legacy).localEdit)
        val row = BaseRow.fromJson(legacy).copy(localEdit = true)
        assertTrue(row.toJson().getBoolean("localEdit"))
        assertTrue(BaseRow.fromJson(row.toJson()).localEdit)
    }
}
