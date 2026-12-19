package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * C2 — socle de données de la synchro d'une table liée à un classeur.
 *
 * Deux niveaux, volontairement séparés :
 * - [SyncSettings] : les **réglages** de la liaison, persistés dans `base_schema.json` sous
 *   `TableDef.sync` (petit, relu à chaque ouverture du schéma).
 * - [SyncState] : le **journal** de synchro, les empreintes de lignes, les lignes archivées et le
 *   verrou, persistés dans `filesDir/base_sync_<tableId>.json` — jamais dans `base_schema.json`
 *   (un journal de 50 entrées n'a rien à faire dans le fichier le plus critique de l'app).
 *
 * Confidentialité : ni [SyncSettings] ni [SyncState] ne portent l'URI, l'URL ou le nom du
 * classeur (unique propriété de [TableSource]). Les messages de journal sont écrits par
 * l'appelant et ne doivent jamais contenir d'URI ni de nom de classeur — l'URI ne quitte pas
 * `base_schema.json`, le journal n'en reçoit donc rien.
 */

/** Réglages de synchro d'une table liée. Sérialisé sous `TableDef.sync` ; absent = table non synchronisée. */
data class SyncSettings(
    /** Champ clé de la table servant à rapprocher une ligne du classeur (obligatoire pour synchroniser). */
    val keyFieldId: String? = null,
    /** Déclencheur : à l'ouverture de l'app (défaut Ric), à l'ouverture de la table, ou manuel seul. */
    val mode: String = MODE_APP_OPEN,
    /** Conflit ligne modifiée locale + fichier : le fichier gagne (défaut) ou la saisie locale gagne. */
    val conflictPolicy: String = CONFLICT_FILE_WINS,
    /** Plafond de taille du classeur (garde-fou réseau et mémoire). */
    val sizeLimitBytes: Long = DEFAULT_SIZE_LIMIT,
    /** `last_modified` relevé par la sonde au dernier contrôle, 0 = jamais relevé. */
    val lastModified: Long = 0L,
    /** `size` relevé par la sonde au dernier contrôle, 0 = jamais relevé. */
    val lastSize: Long = 0L,
    /** Statut du dernier contrôle : OK, INDÉTERMINÉ ou ÉCHEC ; null = jamais contrôlé. */
    val lastCheckStatus: String? = null,
    /** Horodatage du dernier contrôle, 0 = jamais. */
    val lastCheckAt: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        keyFieldId?.let { put("keyFieldId", it) }
        put("mode", mode)
        put("conflictPolicy", conflictPolicy)
        put("sizeLimitBytes", sizeLimitBytes)
        if (lastModified != 0L) put("lastModified", lastModified)
        if (lastSize != 0L) put("lastSize", lastSize)
        lastCheckStatus?.let { put("lastCheckStatus", it) }
        if (lastCheckAt != 0L) put("lastCheckAt", lastCheckAt)
    }

    companion object {
        const val MODE_APP_OPEN = "app_open"
        const val MODE_TABLE_OPEN = "table_open"
        const val MODE_MANUAL = "manual"
        const val CONFLICT_FILE_WINS = "file"
        const val CONFLICT_LOCAL_WINS = "local"
        const val DEFAULT_SIZE_LIMIT = 20L * 1024L * 1024L

        /** Relit des réglages ; les clés absentes prennent les défauts (rétro-compatibilité). */
        fun fromJson(o: JSONObject): SyncSettings = SyncSettings(
            keyFieldId = o.optString("keyFieldId").ifBlank { null },
            mode = o.optString("mode").ifBlank { MODE_APP_OPEN },
            conflictPolicy = o.optString("conflictPolicy").ifBlank { CONFLICT_FILE_WINS },
            sizeLimitBytes = o.optLong("sizeLimitBytes", DEFAULT_SIZE_LIMIT),
            lastModified = o.optLong("lastModified", 0L),
            lastSize = o.optLong("lastSize", 0L),
            lastCheckStatus = o.optString("lastCheckStatus").ifBlank { null },
            lastCheckAt = o.optLong("lastCheckAt", 0L),
        )
    }
}

/** Une entrée du journal de synchro : date, statut, durée, compteurs, message court (sans URI). */
data class SyncLogEntry(
    val at: Long,
    val status: String,
    val message: String? = null,
    val durationMs: Long = 0L,
    val added: Int = 0,
    val updated: Int = 0,
    val archived: Int = 0,
    val unchanged: Int = 0,
    val conflicts: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("at", at).put("status", status)
        .apply {
            message?.let { put("message", it) }
            put("durationMs", durationMs)
            put("added", added).put("updated", updated).put("archived", archived)
            put("unchanged", unchanged).put("conflicts", conflicts)
        }

    companion object {
        const val STATUS_OK = "OK"
        const val STATUS_FAILED = "ÉCHEC"
        const val STATUS_RUNNING = "EN COURS"
        const val STATUS_INDETERMINATE = "INDÉTERMINÉ"

        fun fromJson(o: JSONObject): SyncLogEntry = SyncLogEntry(
            at = o.optLong("at", 0L),
            status = o.optString("status", ""),
            message = o.optString("message").ifBlank { null },
            durationMs = o.optLong("durationMs", 0L),
            added = o.optInt("added", 0),
            updated = o.optInt("updated", 0),
            archived = o.optInt("archived", 0),
            unchanged = o.optInt("unchanged", 0),
            conflicts = o.optInt("conflicts", 0),
        )
    }
}

/** Ligne locale absente du classeur : archivée (jamais supprimée), rapprochée par valeur de clé. */
data class ArchivedKey(val since: Long, val valuesHash: String? = null)

/** Verrou de synchro : périmé au-delà de [SyncStore.LOCK_STALE_MS] (un process tué ne bloque pas la table). */
data class SyncLock(val since: Long, val token: String)

/** État de synchro d'une table : journal (≤ 50 entrées), empreintes, lignes archivées, verrou. */
data class SyncState(
    val log: List<SyncLogEntry> = emptyList(),
    /** Valeur de clé → empreinte des valeurs à la dernière synchro appliquée (détection de conflit). */
    val appliedHashes: Map<String, String> = emptyMap(),
    /** Valeur de clé → archive (ligne absente du classeur, contenu conservé dans base_data). */
    val archivedKeys: Map<String, ArchivedKey> = emptyMap(),
    val lock: SyncLock? = null,
) {
    /** Ajoute une entrée et plafonne le journal à [SyncStore.MAX_LOG_ENTRIES] (les plus récentes). */
    fun withLog(entry: SyncLogEntry): SyncState = copy(log = (log + entry).takeLast(SyncStore.MAX_LOG_ENTRIES))

    /** true si un verrou non périmé est posé à l'instant [now]. */
    fun isRunning(now: Long = System.currentTimeMillis()): Boolean =
        lock?.let { now - it.since < SyncStore.LOCK_STALE_MS } ?: false
}

/** Sérialisation de [SyncState] (pure, donc testable en JVM). */
object SyncStateCodec {
    private const val VERSION = 1

    fun encode(state: SyncState): String = JSONObject().apply {
        put("version", VERSION)
        put("log", JSONArray().also { a -> state.log.forEach { a.put(it.toJson()) } })
        put("appliedHashes", JSONObject().also { o -> state.appliedHashes.forEach { (k, v) -> o.put(k, v) } })
        put("archivedKeys", JSONObject().also { o ->
            state.archivedKeys.forEach { (k, a) ->
                o.put(k, JSONObject().put("since", a.since).apply { a.valuesHash?.let { put("valuesHash", it) } })
            }
        })
        state.lock?.let { put("lock", JSONObject().put("since", it.since).put("token", it.token)) }
    }.toString()

    /** Relit un état ; un fichier illisible rend un état vide (le journal ne doit jamais bloquer l'app). */
    fun decode(text: String): SyncState = runCatching {
        val o = JSONObject(text)
        val logArray = o.optJSONArray("log")
        val log = if (logArray == null) emptyList()
        else (0 until logArray.length()).mapNotNull { runCatching { SyncLogEntry.fromJson(logArray.getJSONObject(it)) }.getOrNull() }
        val hashes = o.optJSONObject("appliedHashes")?.let { h ->
            h.keys().asSequence().associateWith { k -> h.optString(k, "") }
        } ?: emptyMap()
        val archived = o.optJSONObject("archivedKeys")?.let { a ->
            a.keys().asSequence().associateWith { k ->
                val e = a.optJSONObject(k) ?: JSONObject()
                ArchivedKey(e.optLong("since", 0L), e.optString("valuesHash").ifBlank { null })
            }
        } ?: emptyMap()
        val lock = o.optJSONObject("lock")?.let { SyncLock(it.optLong("since", 0L), it.optString("token", "")) }
        SyncState(log.takeLast(SyncStore.MAX_LOG_ENTRIES), hashes, archived, lock)
    }.getOrElse { e ->
        runCatching { android.util.Log.e("SyncStore", "base_sync illisible — état de synchro réinitialisé", e) }
        SyncState()
    }
}

/**
 * Fichier d'état de synchro d'une table : `filesDir/base_sync_<tableId>.json`.
 *
 * Écriture via [BaseSchema.atomicWrite] (temp + rename, `.bak` de l'ancienne version) et
 * **jamais** si le contenu est identique : rouvrir l'app ne change pas le mtime.
 */
object SyncStore {
    const val MAX_LOG_ENTRIES = 50
    const val LOCK_STALE_MS = 10L * 60L * 1000L

    fun fileName(tableId: String) = "base_sync_$tableId.json"

    fun file(filesDir: File, tableId: String) = File(filesDir, fileName(tableId))

    /** Lit l'état d'une table (vide si le fichier n'existe pas ou est illisible). */
    fun read(filesDir: File, tableId: String): SyncState {
        val f = file(filesDir, tableId)
        if (!f.exists()) return SyncState()
        return SyncStateCodec.decode(runCatching { f.readText() }.getOrDefault(""))
    }

    /** Écrit l'état ; aucune écriture (et donc aucun changement de mtime) si le contenu est identique. */
    fun write(filesDir: File, tableId: String, state: SyncState): Boolean {
        val target = file(filesDir, tableId)
        val json = SyncStateCodec.encode(state)
        val current = if (target.exists()) runCatching { target.readText() }.getOrNull() else null
        if (current == json) return true
        return BaseSchema.atomicWrite(target, json)
    }

    /** Purge le fichier d'état (et son `.bak`) : appelé par `deleteTable`. */
    fun delete(filesDir: File, tableId: String): Boolean {
        val target = file(filesDir, tableId)
        val bak = File(filesDir, target.name + ".bak")
        val tmp = File(filesDir, target.name + ".tmp")
        runCatching { tmp.delete() }
        val bakGone = !bak.exists() || bak.delete()
        val mainGone = !target.exists() || target.delete()
        return bakGone && mainGone
    }

    fun read(ctx: Context, tableId: String): SyncState = read(ctx.filesDir, tableId)
    fun write(ctx: Context, tableId: String, state: SyncState): Boolean = write(ctx.filesDir, tableId, state)
    fun delete(ctx: Context, tableId: String): Boolean = delete(ctx.filesDir, tableId)
}
