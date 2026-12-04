package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Suggestion intelligente colonne → champ d'une table arbitraire + mémorisation par (table, signature). */
object ImportSmart {

    private fun norm(s: String): String {
        val f = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return f.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private val SYN: Map<String, List<String>> = mapOf(
        "name" to listOf("nom", "nom du client", "client", "raison sociale", "societe", "company", "customer", "client final", "contact"),
        "address" to listOf("adresse", "adresse complete", "adresse postale", "adresse de facturation", "adresse d intervention", "address", "rue"),
        "phone" to listOf("telephone", "tel", "mobile", "portable", "phone", "fixe", "gsm"),
        "vat" to listOf("tva", "tva intracommunautaire", "tva intra", "vat"),
        "siren" to listOf("siren", "numero siren", "n siren"),
        "siret" to listOf("siret", "numero siret", "n siret"),
        "modele" to listOf("modele", "model", "machine", "type machine", "designation", "appareil", "produit", "product"),
        "sn" to listOf("sn", "s n", "serial", "serial number", "serie", "numero de serie", "n de serie", "serial no"),
        "wStart" to listOf("warranty start", "debut de garantie", "debut garantie", "date debut garantie", "garantie depuis"),
        "wEnd" to listOf("warranty end", "fin de garantie", "fin garantie", "garantie jusqu", "garantie expiration"),
        "contract" to listOf("contrat", "type de contrat", "contract", "contract type"),
        "attention" to listOf("attention", "a l attention de", "interlocuteur", "nom du contact"),
        "cp" to listOf("code postal", "cp", "postal code", "zip"),
        "city" to listOf("ville", "commune", "city", "localite"),
    )

    private fun sniffType(samples: List<String>): FieldType? {
        val t = samples.map { it.trim() }.filter { it.isNotEmpty() }.take(20)
        if (t.isEmpty()) return null
        fun frac(p: (String) -> Boolean) = t.count(p).toDouble() / t.size
        val digits = { s: String -> s.count { it.isDigit() } }
        if (frac { digits(it) == 14 && it.all { c -> c.isDigit() } } >= 0.7) return FieldType.SIRET
        if (frac { digits(it) == 9 && it.all { c -> c.isDigit() } } >= 0.7) return FieldType.SIREN
        if (frac { Regex("""(\+33|0033|0)[1-9]([ .-]?\d{2}){4}""").matches(it) } >= 0.6) return FieldType.PHONE
        if (frac { Regex("""\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}""").matches(it) } >= 0.6) return FieldType.DATE
        if (frac { it.toDoubleOrNull() != null || it.replace(",", ".").toDoubleOrNull() != null } >= 0.8) return FieldType.NUMBER
        if (frac { it.contains("@") && it.contains(".") } >= 0.6) return FieldType.EMAIL
        return null
    }

    private fun headerScore(header: String, field: FieldDef): Int {
        val h = norm(header); if (h.isEmpty()) return 0
        val l = norm(field.label)
        var best = when {
            h == l -> 90
            h.startsWith(l) || l.startsWith(h) -> 60
            h.contains(l) || l.contains(h) -> 40
            else -> 0
        }
        for (syn in SYN[field.id].orEmpty()) {
            val s = norm(syn)
            best = maxOf(best, when {
                h == s -> 85
                h.startsWith(s) || s.startsWith(h) -> 55
                h.contains(s) || s.contains(h) -> 35
                else -> 0
            })
        }
        return best
    }

    /** Mapping proposé : colonne -> field.id. Seuil 45, sans réutiliser un champ. */
    fun suggest(table: TableDef, headers: List<String>, rows: List<List<String>>, headerRowIndex: Int): Map<Int, String> {
        data class Cand(val col: Int, val field: FieldDef, val score: Int)
        val cands = mutableListOf<Cand>()
        for (c in headers.indices) {
            val samples = rows.drop(headerRowIndex + 1).take(15).map { it.getOrElse(c) { "" }.trim() }.filter { it.isNotEmpty() }
            val sniffed = sniffType(samples)
            for (f in table.fields) {
                var s = headerScore(headers[c], f)
                if (sniffed != null && sniffed == f.type) s += 30
                else if (f.key && sniffed != null) s += 10
                if (s >= 45) cands += Cand(c, f, s)
            }
        }
        val usedCol = HashSet<Int>(); val usedField = HashSet<String>()
        val out = mutableMapOf<Int, String>()
        for (cand in cands.sortedByDescending { it.score }) {
            if (cand.col in usedCol || cand.field.id in usedField) continue
            out[cand.col] = cand.field.id
            usedCol += cand.col; usedField += cand.field.id
        }
        return out
    }
}

/** Profils de mapping mémorisés par (table, signature). */
object ImportProfiles2 {
    private const val FILE = "import_profiles_v2.json"
    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    fun load(ctx: Context, tableId: String, signature: String): Map<Int, String>? {
        val o = runCatching { JSONObject(file(ctx).readText()) }.getOrNull()?.optJSONObject("$tableId:$signature") ?: return null
        val m = o.optJSONObject("map") ?: return null
        return buildMap { for (k in m.keys()) put(k.toIntOrNull() ?: continue, m.getString(k)) }
    }

    /** Supprime les profils d'import liés à une table (appelé quand la table est supprimée). */
    fun removeForTable(ctx: Context, tableId: String) {
        val root = runCatching { JSONObject(file(ctx).readText()) }.getOrNull() ?: return
        val keys = root.keys().asSequence().filter { it.startsWith("$tableId:") }.toList()
        if (keys.isEmpty()) return
        keys.forEach { root.remove(it) }
        file(ctx).writeText(root.toString())
    }

    fun save(ctx: Context, tableId: String, signature: String, headers: List<String>, mapping: Map<Int, String>) {
        val root = runCatching { JSONObject(file(ctx).readText()) }.getOrElse { JSONObject() }
        val m = JSONObject(); mapping.forEach { (k, v) -> m.put(k.toString(), v) }
        val o = JSONObject().put("map", m)
            .put("headers", org.json.JSONArray(headers))
            .put("savedAt", System.currentTimeMillis())
        root.put("$tableId:$signature", o)
        file(ctx).writeText(root.toString())
    }
}
