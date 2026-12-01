package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

const val FIELD_IGNORE = "NONE"
private const val CUSTOM_PREFIX = "custom:"

/** Champ personnalisé créé par l'utilisateur (ex. « Puissance ») — réutilisable dans l'assistant d'import et dans la fiche. */
data class CustomField(val id: String, val label: String)

object CustomFields {
    private const val FILE = "wo_custom_fields.json"
    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    @Synchronized
    fun list(ctx: Context): List<CustomField> = runCatching {
        val arr = JSONArray(file(ctx).readText())
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CustomField(o.getString("id"), o.getString("label"))
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(ctx: Context, label: String): CustomField {
        val clean = label.trim()
        require(clean.isNotEmpty())
        val all = list(ctx) + CustomField("cf_" + System.currentTimeMillis().toString(36), clean)
        val arr = JSONArray()
        all.forEach { arr.put(JSONObject().put("id", it.id).put("label", it.label)) }
        file(ctx).writeText(arr.toString())
        return all.last()
    }

    fun byId(ctx: Context, id: String): CustomField? = list(ctx).firstOrNull { it.id == id }
}

/** Clés de mapping : nom de WoField (ex. "NAME"), "NONE" (ignorer) ou "custom:<id>". */
object MappingKeys {
    fun customKey(id: String) = CUSTOM_PREFIX + id
    fun isCustom(k: String) = k.startsWith(CUSTOM_PREFIX)
    fun customId(k: String) = k.removePrefix(CUSTOM_PREFIX)

    /** Libellé lisible pour une clé de mapping (ex. pour les écrans de gestion). */
    fun labelOf(ctx: Context, key: String): String = when {
        key == FIELD_IGNORE -> "— Ignorer —"
        isCustom(key) -> CustomFields.byId(ctx, customId(key))?.label ?: "Champ supprimé"
        else -> WoField.byName(key).label
    }
}
