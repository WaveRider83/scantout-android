package com.ric.scantoutv5.wo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * C2 — persistance de la liaison xlsx et journal de synchro.
 *
 * Deux invariants sont vérifiés ici, en JVM pure (aucun `Context`) :
 * 1. un `base_schema.json` hérité (sans `sync`) se relit et se réécrit **au caractère près** ;
 * 2. `base_sync_<id>.json` n'est pas réécrit quand rien ne change, son journal est plafonné à
 *    50 entrées, il est purgé avec la table et son verrou périme.
 */
class SyncPersistenceTest {

    private fun settings() = SyncSettings(
        keyFieldId = "f_siren",
        mode = SyncSettings.MODE_TABLE_OPEN,
        conflictPolicy = SyncSettings.CONFLICT_LOCAL_WINS,
        sizeLimitBytes = 5L * 1024L * 1024L,
        lastModified = 1_700_000_000_000L,
        lastSize = 42_000L,
        lastCheckStatus = SyncLogEntry.STATUS_OK,
        lastCheckAt = 1_700_000_100_000L,
    )

    // --- TableDef.sync : rétro-compatibilité stricte -------------------------------

    @Test
    fun `un schema herite sans sync se relit sans etre altere`() {
        // Forme d'un `base_schema.json` écrit avant C2 : aucune clé `sync`.
        val legacy = "{\"id\":\"t_1\",\"label\":\"Clients\",\"createdAt\":0,\"auto\":false," +
            "\"manualRows\":false,\"fields\":[{\"id\":\"f_1\",\"label\":\"SIREN\",\"type\":\"TEXT\",\"key\":true}]}"

        val def = TableDef.fromJson(JSONObject(legacy))
        assertNull(def.sync)
        val rewritten = def.toJson()
        assertFalse(rewritten.has("sync"))
        // Mêmes clés, mêmes valeurs : rien d'ajouté, rien de perdu. (org.json ne garantit pas
        // l'ordre des clés ; l'identité vérifiée est donc sémantique, objet par objet.)
        assertEquals(JSONObject(legacy).toString(), rewritten.toString())
    }

    @Test
    fun `TableDef avec sync survit a l aller-retour`() {
        val t = TableDef(
            "t_2", "Planning", emptyList(), 0L,
            source = TableSource(TableSource.TYPE_SAF, uri = "content://p/1", displayName = "p.xlsx", lastSyncAt = 5L),
            readOnly = true,
            sync = settings(),
        )
        val json = t.toJson()
        assertTrue(json.has("sync"))
        assertEquals(t, TableDef.fromJson(json))
        // La provenance n'est jamais recopiée dans le bloc sync : une seule source de vérité.
        val syncObj = json.getJSONObject("sync")
        assertFalse(syncObj.has("uri"))
        assertFalse(syncObj.has("url"))
        assertFalse(syncObj.has("displayName"))
        assertFalse(syncObj.has("readOnly"))
    }

    @Test
    fun `reglages absents prennent les defauts decides par Ric`() {
        val s = SyncSettings.fromJson(JSONObject())
        assertNull(s.keyFieldId)
        assertEquals(SyncSettings.MODE_APP_OPEN, s.mode)
        assertEquals(SyncSettings.CONFLICT_FILE_WINS, s.conflictPolicy)
        assertEquals(SyncSettings.DEFAULT_SIZE_LIMIT, s.sizeLimitBytes)
        assertEquals(0L, s.lastModified)
        assertNull(s.lastCheckStatus)
    }

    // --- base_sync_<id>.json : écriture, mtime, .bak ------------------------------

    @Test
    fun `reecrire un etat identique ne change ni le mtime ni le bak`() {
        val dir = Files.createTempDirectory("c2-sync").toFile()
        try {
            val state = SyncState(log = listOf(SyncLogEntry(1L, SyncLogEntry.STATUS_OK)))
            assertTrue(SyncStore.write(dir, "t_1", state))
            val f = SyncStore.file(dir, "t_1")
            assertEquals("base_sync_t_1.json", f.name)

            val stamp = 1_600_000_000_000L
            assertTrue(f.setLastModified(stamp))
            assertTrue(SyncStore.write(dir, "t_1", state))   // contenu identique

            assertEquals(stamp, f.lastModified())
            assertFalse(File(dir, "base_sync_t_1.json.bak").exists())
            assertEquals(state, SyncStore.read(dir, "t_1"))
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `un etat different est ecrit atomiquement et l ancien est sauve en bak`() {
        val dir = Files.createTempDirectory("c2-sync").toFile()
        try {
            val first = SyncState(log = listOf(SyncLogEntry(1L, SyncLogEntry.STATUS_OK)))
            SyncStore.write(dir, "t_1", first)
            val second = first.copy(lock = SyncLock(9L, "jeton"))
            assertTrue(SyncStore.write(dir, "t_1", second))

            val bak = File(dir, "base_sync_t_1.json.bak")
            assertTrue(bak.exists())
            assertEquals(SyncStateCodec.encode(first), bak.readText())
            assertEquals(second, SyncStore.read(dir, "t_1"))
            assertFalse(File(dir, "base_sync_t_1.json.tmp").exists())
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `fichier absent ou illisible rend un etat vide sans planter`() {
        val dir = Files.createTempDirectory("c2-sync").toFile()
        try {
            assertEquals(SyncState(), SyncStore.read(dir, "t_absent"))
            File(dir, "base_sync_t_casse.json").writeText("pas du json")
            assertEquals(SyncState(), SyncStore.read(dir, "t_casse"))
        } finally { dir.deleteRecursively() }
    }

    // --- Journal plafonné --------------------------------------------------------

    @Test
    fun `le journal est plafonne a 50 entrees, les plus recentes`() {
        var state = SyncState()
        (1..60).forEach { i -> state = state.withLog(SyncLogEntry(i.toLong(), SyncLogEntry.STATUS_OK, message = "essai $i")) }

        assertEquals(SyncStore.MAX_LOG_ENTRIES, state.log.size)
        assertEquals(11L, state.log.first().at)
        assertEquals(60L, state.log.last().at)

        // Le plafond tient aussi à la relecture et au décodage d'un fichier trop bavard.
        assertEquals(50, SyncStateCodec.decode(SyncStateCodec.encode(state)).log.size)
        val tooLong = JSONObject().put("log", org.json.JSONArray().also { a ->
            (1..70).forEach { i -> a.put(JSONObject().put("at", i).put("status", "OK")) }
        })
        assertEquals(50, SyncStateCodec.decode(tooLong.toString()).log.size)
    }

    @Test
    fun `empreintes, archives et verrou survivent a l aller-retour`() {
        val state = SyncState(
            appliedHashes = mapOf("SIREN-1" to "abc123"),
            archivedKeys = mapOf("SIREN-9" to ArchivedKey(5L, "def456")),
            lock = SyncLock(7L, "jeton-1"),
        )
        assertEquals(state, SyncStateCodec.decode(SyncStateCodec.encode(state)))
    }

    @Test
    fun `le verrou perime apres dix minutes`() {
        val now = 1_000_000_000L
        assertTrue(SyncState(lock = SyncLock(now - 60_000L, "j")).isRunning(now))
        assertFalse(SyncState(lock = SyncLock(now - SyncStore.LOCK_STALE_MS - 1L, "j")).isRunning(now))
        assertFalse(SyncState().isRunning(now))
    }

    // --- Purge avec la table -----------------------------------------------------

    @Test
    fun `la purge d une table efface son etat de synchro mais laisse ses donnees`() {
        val dir = Files.createTempDirectory("c2-sync").toFile()
        try {
            val data = File(dir, "base_data_t_1.json").apply { writeText("[]") }
            SyncStore.write(dir, "t_1", SyncState(log = listOf(SyncLogEntry(1L, "OK"))))
            SyncStore.write(dir, "t_1", SyncState(log = listOf(SyncLogEntry(2L, "OK"))))  // crée un .bak
            assertTrue(File(dir, "base_sync_t_1.json.bak").exists())

            assertTrue(SyncStore.delete(dir, "t_1"))

            assertFalse(File(dir, "base_sync_t_1.json").exists())
            assertFalse(File(dir, "base_sync_t_1.json.bak").exists())
            assertTrue(data.exists())
            assertEquals("[]", data.readText())
            // Rejouer la purge ne casse rien.
            assertTrue(SyncStore.delete(dir, "t_1"))
        } finally { dir.deleteRecursively() }
    }
}
