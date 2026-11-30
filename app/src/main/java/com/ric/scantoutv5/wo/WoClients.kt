package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Fiche client/machine locale (une ligne = une machine). Stockage 100 % local. */
data class WoClient(
    val name: String = "",
    val address: String = "",
    val phone: String = "",
    val attention: String = "",
    val vat: String = "",
    val siren: String = "",
    val siret: String = "",
    val contract: String = "",
    val modele: String = "",
    val sn: String = "",
    val wStart: String = "",
    val wEnd: String = "",
    val updatedAt: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name); put("address", address); put("phone", phone); put("attention", attention)
        put("vat", vat); put("siren", siren); put("siret", siret); put("contract", contract)
        put("modele", modele); put("sn", sn); put("wStart", wStart); put("wEnd", wEnd)
        put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = WoClient(
            name = o.optString("name"), address = o.optString("address"),
            phone = o.optString("phone"), attention = o.optString("attention"),
            vat = o.optString("vat"), siren = o.optString("siren"), siret = o.optString("siret"),
            contract = o.optString("contract"), modele = o.optString("modele"), sn = o.optString("sn"),
            wStart = o.optString("wStart"), wEnd = o.optString("wEnd"),
            updatedAt = o.optLong("updatedAt", 0L)
        )
    }
}

object WoClients {
    private const val FILE = "wo_clients.json"
    private const val MAX_ENTRIES = 5000

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    @Synchronized
    fun all(ctx: Context): List<WoClient> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { WoClient.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveAll(ctx: Context, list: List<WoClient>) {
        val arr = JSONArray()
        list.take(MAX_ENTRIES).forEach { arr.put(it.toJson()) }
        file(ctx).writeText(arr.toString())
    }

    private fun normKey(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** Upsert : clé = SN non vide, sinon siret, sinon (nom+siren). Retourne le nombre ajoutés/mis à jour. */
    @Synchronized
    fun upsertAll(ctx: Context, rows: List<WoClient>): Int {
        val cur = all(ctx).toMutableList()
        var n = 0
        for (r in rows) {
            if (r.name.isBlank() && r.sn.isBlank()) continue
            val idx = cur.indexOfFirst { existing ->
                (r.sn.isNotBlank() && normKey(existing.sn) == normKey(r.sn)) ||
                    (r.sn.isBlank() && r.siret.isNotBlank() && normKey(existing.siret) == normKey(r.siret) && r.name.isNotBlank() && normKey(existing.name) == normKey(r.name)) ||
                    (r.sn.isBlank() && r.siren.isNotBlank() && normKey(existing.siren) == normKey(r.siren) && normKey(existing.name) == normKey(r.name) && r.name.isNotBlank())
            }
            if (idx >= 0) cur[idx] = r.copy(updatedAt = System.currentTimeMillis()) else cur.add(r.copy(updatedAt = System.currentTimeMillis()))
            n++
        }
        saveAll(ctx, cur.sortedByDescending { it.updatedAt })
        return n
    }

    @Synchronized
    fun upsertOne(ctx: Context, c: WoClient) = upsertAll(ctx, listOf(c))

    fun search(ctx: Context, query: String, limit: Int = 12): List<WoClient> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all(ctx).take(limit)
        val nq = normKey(q)
        return all(ctx).filter {
            it.name.lowercase().contains(q) || it.sn.lowercase().contains(q) ||
                it.siren.contains(q) || it.siret.contains(q) || it.phone.contains(q) ||
                normKey(it.name).contains(nq) || normKey(it.sn).contains(nq)
        }.take(limit)
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
    }

    fun count(ctx: Context): Int = all(ctx).size
}
