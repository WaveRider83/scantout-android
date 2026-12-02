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
    val updatedAt: Long = 0L,
    val extra: Map<String, String> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name); put("address", address); put("phone", phone); put("attention", attention)
        put("vat", vat); put("siren", siren); put("siret", siret); put("contract", contract)
        put("modele", modele); put("sn", sn); put("wStart", wStart); put("wEnd", wEnd)
        put("updatedAt", updatedAt)
        if (extra.isNotEmpty()) put("extra", JSONObject(extra))
    }

    companion object {
        fun fromJson(o: JSONObject) = WoClient(
            name = o.optString("name"), address = o.optString("address"),
            phone = o.optString("phone"), attention = o.optString("attention"),
            vat = o.optString("vat"), siren = o.optString("siren"), siret = o.optString("siret"),
            contract = o.optString("contract"), modele = o.optString("modele"), sn = o.optString("sn"),
            wStart = o.optString("wStart"), wEnd = o.optString("wEnd"),
            updatedAt = o.optLong("updatedAt", 0L),
            extra = o.optJSONObject("extra")?.let { jo ->
                jo.keys().asSequence().associateWith { jo.optString(it, "") }
            } ?: emptyMap()
        )
    }
}

/** Résultat d'un import de textes OCR validés vers la base clients. */
data class OcrImportResult(val added: Int, val updated: Int, val skipped: Int)

object WoClients {
    private const val FILE = "wo_clients.json"
    private const val MAX_ENTRIES = 5000

    private val snToken = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]")
    private fun firstSn(text: String): String =
        snToken.findAll(text).map { it.value.trim('-', '_', '.', '/') }
            .firstOrNull { it.length in 5..20 && it.any(Char::isLetter) && it.any(Char::isDigit) } ?: ""

    /**
     * Importe des textes OCR VALIDÉS comme fiches de la base.
     * entries = (nomCapture, nomGroupe, texteValidé). Déduplication : SN identique → mise à jour
     * de la fiche existante (texte extra fusionné, autres champs conservés) ; sans SN, texte brut
     * identique déjà présent → ignoré. Le texte complet est conservé dans extra["texte_ocr"].
     */
    @Synchronized
    fun importOcrEntries(context: Context, entries: List<Triple<String, String, String>>): OcrImportResult {
        val cur = all(context).toMutableList()
        var added = 0; var updated = 0; var skipped = 0
        val now = System.currentTimeMillis()
        for ((source, group, text) in entries) {
            val t = text.trim()
            if (t.isEmpty()) { skipped++; continue }
            val sn = firstSn(t)
            val existingIdx = if (sn.isNotBlank()) cur.indexOfFirst { it.sn.equals(sn, ignoreCase = true) } else -1
            if (existingIdx >= 0) {
                val ex = cur[existingIdx]
                val extra = ex.extra.toMutableMap()
                extra["texte_ocr"] = t
                extra["source_ocr"] = source
                cur[existingIdx] = ex.copy(extra = extra, updatedAt = now)
                updated++
            } else {
                val dup = cur.indexOfFirst { it.extra["texte_ocr"] == t }
                if (dup >= 0) {
                    val ex = cur[dup]
                    val needsUpdate = ex.extra["source_ocr"] != source || (sn.isNotBlank() && ex.sn.isBlank())
                    if (needsUpdate) {
                        cur[dup] = ex.copy(
                            sn = if (ex.sn.isBlank()) sn else ex.sn,
                            extra = ex.extra.toMutableMap().apply {
                                put("texte_ocr", t); put("source_ocr", source)
                            },
                            updatedAt = now
                        )
                        updated++
                    } else {
                        skipped++
                    }
                } else {
                    cur.add(
                        WoClient(
                            name = group, sn = sn,
                            extra = mapOf("texte_ocr" to t, "source_ocr" to source),
                            updatedAt = now
                        )
                    )
                    added++
                }
            }
        }
        if (added + updated > 0) saveAll(context, cur)
        return OcrImportResult(added, updated, skipped)
    }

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

    /** Supprime la fiche exacte (même contenu). Retourne le nombre supprimé (0 ou 1). */
    @Synchronized
    fun remove(ctx: Context, target: WoClient): Int {
        val cur = all(ctx)
        val idx = cur.indexOfFirst { it == target }
        if (idx < 0) return 0
        saveAll(ctx, cur.filterIndexed { i, _ -> i != idx })
        return 1
    }

    /** Remplace une fiche précise de façon atomique (lecture+écriture sous le même verrou). */
    @Synchronized
    fun replace(ctx: Context, target: WoClient, updated: WoClient) {
        val cur = all(ctx).toMutableList()
        val idx = cur.indexOfFirst { it == target }
        val finalList = if (idx >= 0) { cur[idx] = updated.copy(updatedAt = System.currentTimeMillis()); cur }
                        else cur + updated.copy(updatedAt = System.currentTimeMillis())
        saveAll(ctx, finalList)
    }

    /** Correspondance exacte (normalisée) sur le SN — utilisée pour l'auto-remplissage du WO. */
    fun findBySn(ctx: Context, sn: String): WoClient? {
        val n = normKey(sn)
        if (n.length < 4) return null
        return all(ctx).firstOrNull { normKey(it.sn) == n }
    }

    /**
     * Détection dans un texte OCR brut : cherche (hors tout le reste) le premier SN de la base
     * présent dans le texte, tolérant espaces/ponctuation et préfixes parasites (« SN », « S/N », « (21) »…).
     * Retourne le client dont le SN normalisé est contenu dans le texte (le plus long si plusieurs).
     */
    fun findBySnInText(ctx: Context, rawText: String): WoClient? {
        val hay = normKey(rawText)
        if (hay.length < 6) return null
        var best: WoClient? = null
        var bestLen = 0
        for (c in all(ctx)) {
            val k = normKey(c.sn)
            if (k.length >= 6 && k.length > bestLen && hay.contains(k)) { best = c; bestLen = k.length }
        }
        return best
    }

    fun search(ctx: Context, query: String, limit: Int = 12): List<WoClient> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all(ctx).take(limit)
        val nq = normKey(q)
        return all(ctx).filter {
            it.name.lowercase().contains(q) || it.sn.lowercase().contains(q) ||
                it.siren.contains(q) || it.siret.contains(q) || it.phone.contains(q) ||
                normKey(it.name).contains(nq) || normKey(it.sn).contains(nq) ||
                it.extra.values.any { v -> v.lowercase().contains(q) }
        }.take(limit)
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
    }

    fun count(ctx: Context): Int = all(ctx).size
}
