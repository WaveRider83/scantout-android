package com.ric.scantoutv5.wo

import org.json.JSONObject

/**
 * Provenance d'une table importée depuis un tableur.
 *
 * - [TYPE_SAF] : fichier lu via une URI `content://` obtenue avec `ACTION_OPEN_DOCUMENT`
 *   (la permission persistante est possible, cf. [persistable]).
 * - [TYPE_LINK] : fichier téléchargé depuis un lien de partage public ; l'URL est la
 *   provenance durable (le fichier en cache est volatile).
 *
 * L'URI/l'URL ne sert qu'à recharger la table : elle n'est jamais écrite dans un export,
 * un PDF ou un log, et ne quitte pas `base_schema.json`.
 */
data class TableSource(
    val type: String,
    val uri: String? = null,
    val url: String? = null,
    val displayName: String? = null,
    val sheetName: String? = null,
    /** Signature des en-têtes au dernier import : permet de signaler un mapping à revoir. */
    val signature: String? = null,
    val lastSyncAt: Long = 0L,
    /** true si `takePersistableUriPermission` a réussi (saf uniquement). */
    val persistable: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        uri?.let { put("uri", it) }
        url?.let { put("url", it) }
        displayName?.let { put("displayName", it) }
        sheetName?.let { put("sheetName", it) }
        signature?.let { put("signature", it) }
        put("lastSyncAt", lastSyncAt)
        if (persistable) put("persistable", true)
    }

    companion object {
        const val TYPE_SAF = "saf"
        const val TYPE_LINK = "link"

        /** Relit une provenance ; accepte les clés historiques en snake_case ; null si incohérente. */
        fun fromJson(o: JSONObject): TableSource? {
            val type = o.optString("type", "").trim()
            if (type.isEmpty()) return null
            return TableSource(
                type = type,
                uri = o.optString("uri").ifBlank { null },
                url = o.optString("url").ifBlank { null },
                displayName = o.optString("displayName").ifBlank { null }
                    ?: o.optString("display_name").ifBlank { null },
                sheetName = o.optString("sheetName").ifBlank { null }
                    ?: o.optString("sheet_name").ifBlank { null },
                signature = o.optString("signature").ifBlank { null },
                lastSyncAt = o.optLong("lastSyncAt", o.optLong("last_sync", 0L)),
                persistable = o.optBoolean("persistable", false),
            )
        }
    }
}
