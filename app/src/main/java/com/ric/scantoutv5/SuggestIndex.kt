package com.ric.scantoutv5

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Index de suggestions persistant (tokens issus des groupes et de l'OCR des captures).
 * Maintenu au fil de l'eau : chaque écriture de groupe/capture met à jour sa propre
 * entrée ; l'index sert ensuite aux suggestions de nommage (partage, renommage).
 */
object SuggestIndex {
    private const val FILE = "suggest_index.json"
    private const val VERSION = 2 // 2026-12-09 : rebuild complet (132 pages validées absentes de l'index)
    private val snToken = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]")

    private fun file(context: Context) = File(context.filesDir, FILE)

    private fun load(context: Context): Triple<MutableMap<String, List<String>>, MutableMap<String, List<String>>, Boolean> {
        val f = file(context)
        if (!f.exists()) return Triple(mutableMapOf(), mutableMapOf(), false)
        return runCatching {
            val obj = JSONObject(f.readText())
            fun readMap(key: String): MutableMap<String, List<String>> {
                val out = mutableMapOf<String, List<String>>()
                val o = obj.optJSONObject(key) ?: return out
                val keys = o.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = o.optJSONArray(k) ?: continue
                    out[k] = List(arr.length()) { arr.getString(it) }
                }
                return out
            }
            Triple(readMap("groups"), readMap("captures"), obj.optInt("version") == VERSION)
        }.getOrDefault(Triple(mutableMapOf(), mutableMapOf(), false))
    }

    private fun persist(context: Context, groups: Map<String, List<String>>, captures: Map<String, List<String>>) {
        val g = JSONObject(); groups.forEach { (k, v) -> g.put(k, org.json.JSONArray(v)) }
        val c = JSONObject(); captures.forEach { (k, v) -> c.put(k, org.json.JSONArray(v)) }
        val obj = JSONObject().put("version", VERSION).put("groups", g).put("captures", c)
        runCatching { file(context).writeText(obj.toString()) }
    }

    // ---------- tokens ----------

    private fun groupTokens(g: CaptureGroup): List<String> {
        val out = mutableListOf<String>()
        out += g.name.trim()
        g.notes.lines().map { it.trim() }.filter { it.isNotBlank() }.forEach { out += it.take(60) }
        (g.name + "\n" + g.notes).let { text ->
            snToken.findAll(text)
                .map { it.value.trim().trim('-', '_', '.', '/') }
                .filter { t -> t.length in 5..20 && t.any(Char::isLetter) && t.any(Char::isDigit) }
                .forEach { out += it }
        }
        return out.distinctBy { it.uppercase() }
    }

    private fun captureTokens(text: String): List<String> =
        snToken.findAll(text)
            .map { it.value.trim().trim('-', '_', '.', '/') }
            .filter { it.length in 5..20 && it.any(Char::isLetter) && it.any(Char::isDigit) }
            .distinctBy { it.uppercase() }
            .toList()

    // ---------- mises à jour (au fil de l'eau) ----------

    fun setGroup(context: Context, g: CaptureGroup) {
        val (groups, captures, _) = load(context)
        val tokens = groupTokens(g)
        if (tokens.isEmpty()) groups.remove("g:${g.id}") else groups["g:${g.id}"] = tokens
        persist(context, groups, captures)
    }

    fun removeGroup(context: Context, id: String) {
        val (groups, captures, _) = load(context)
        groups.remove("g:$id")
        persist(context, groups, captures)
    }

    fun setCaptureText(context: Context, fileName: String, text: String?) {
        val (groups, captures, _) = load(context)
        val tokens = text?.let { captureTokens(it) } ?: emptyList()
        if (tokens.isEmpty()) captures.remove("c:$fileName") else captures["c:$fileName"] = tokens
        persist(context, groups, captures)
    }

    fun renameCapture(context: Context, oldName: String, newName: String) {
        val (groups, captures, _) = load(context)
        captures.remove("c:$oldName")?.let { captures["c:$newName"] = it }
        persist(context, groups, captures)
    }

    fun removeCapture(context: Context, fileName: String) {
        val (groups, captures, _) = load(context)
        captures.remove("c:$fileName")
        persist(context, groups, captures)
    }

    /** Reconstruction complète depuis les stores existants (premier lancement / auto-réparation). */
    fun rebuildAll(context: Context) {
        val groups = mutableMapOf<String, List<String>>()
        GroupsStore.list(context).forEach { g ->
            val t = groupTokens(g)
            if (t.isNotEmpty()) groups["g:${g.id}"] = t
        }
        val captures = mutableMapOf<String, List<String>>()
        OcrSelectionStore.allTexts(context).forEach { (name, text) ->
            val t = captureTokens(text)
            if (t.isNotEmpty()) captures["c:$name"] = t
        }
        persist(context, groups, captures)
    }

    // ---------- lecture ----------

    /** Suggestions classées par fréquence d'apparition (noms de groupes cités d'abord). */
    fun suggest(context: Context, limit: Int = Int.MAX_VALUE): List<String> {
        var (groups, captures, valid) = load(context)
        if (!valid) {
            rebuildAll(context)
            val r = load(context); groups = r.first; captures = r.second
        }
        val freq = LinkedHashMap<String, Int>()
        // les noms de groupes complets pèsent plus que les jetons OCR
        groups.values.forEach { tokens -> tokens.forEach { freq[it] = (freq[it] ?: 0) + 3 } }
        captures.values.forEach { tokens -> tokens.forEach { freq[it] = (freq[it] ?: 0) + 1 } }
        return freq.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.length })
            .map { it.key }
            .distinctBy { it.uppercase() }
            .take(limit)
    }
}
