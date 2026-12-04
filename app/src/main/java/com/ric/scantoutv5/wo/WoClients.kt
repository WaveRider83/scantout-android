package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Fiche client = une ligne de la base **table « Clients »** (table système utilisateur,
 * entièrement modifiable). L'ancien stockage `wo_clients.json` est migré automatiquement
 * (renommé en `wo_clients.json.migrated`) au premier accès.
 *
 * Les champs reconnus : name, address, phone, attention, vat, siren, siret, contract, modele,
 * sn, wStart, wEnd (id = clé). Un champ « Texte OCR » (libellé) accueille le texte OCR validé.
 * Champs personnalisés ajoutés par l'utilisateur : conservés tels quels (non lus ici).
 */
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

/** Résultat d'un import de textes OCR validés vers la table Clients. */
data class OcrImportResult(val added: Int, val updated: Int, val skipped: Int)

object WoClients {
    private const val LEGACY_FILE = "wo_clients.json"
    private const val LEGACY_MIGRATED = "wo_clients.json.migrated"
    private const val PREFS = "wo_prefs"
    private const val PREF_DONE = "clients_migrated_v1"
    private const val PREF_TABLE = "clients_table_id"
    private const val NOTE_LABEL = "Texte OCR"

    private val FIELD_KEYS = listOf("name", "address", "phone", "attention", "vat", "siren", "siret", "contract", "modele", "sn", "wStart", "wEnd")

    private fun normKey(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
    private fun firstSn(text: String) =
        Regex("""[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]""").findAll(text).map { it.value.trim('-', '_', '.', '/') }
            .firstOrNull { it.length in 5..20 && it.any(Char::isLetter) && it.any(Char::isDigit) } ?: ""

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Table Clients : préférence mémorisée → libellé « Clients » → toute table avec clé « sn ». */
    private fun clientsTable(ctx: Context): TableDef? {
        prefs(ctx).getString(PREF_TABLE, null)?.let { id -> BaseSchema.table(ctx, id)?.let { return it } }
        val all = BaseSchema.all(ctx)
        val t = all.firstOrNull { it.label.equals("Clients", true) }
            ?: all.firstOrNull { tbl -> tbl.fields.any { it.id == "sn" && it.key } }
        t?.let { prefs(ctx).edit().putString(PREF_TABLE, it.id).apply() }
        return t
    }

    private fun noteField(table: TableDef) = table.fields.firstOrNull { it.label.equals(NOTE_LABEL, true) }

    private fun ensureNoteField(ctx: Context, table: TableDef): TableDef =
        if (noteField(table) != null) table
        else BaseSchema.addField(ctx, table.id, NOTE_LABEL, FieldType.TEXT)?.let { BaseSchema.table(ctx, table.id) } ?: table

    /** Lit l'ancien fichier, qu'il soit encore actif ou déjà renommé en .migrated. */
    private fun readLegacy(ctx: Context): Pair<List<WoClient>, Boolean> {
        fun read(f: File): List<WoClient> = runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { WoClient.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        val active = File(ctx.filesDir, LEGACY_FILE)
        if (active.exists()) return read(active) to false
        val migrated = File(ctx.filesDir, LEGACY_MIGRATED)
        if (migrated.exists()) return read(migrated) to true
        return emptyList<WoClient>() to false
    }

    private fun clientToValues(c: WoClient): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (c.name.isNotBlank()) out["name"] = c.name
        if (c.address.isNotBlank()) out["address"] = c.address
        if (c.phone.isNotBlank()) out["phone"] = c.phone
        if (c.attention.isNotBlank()) out["attention"] = c.attention
        if (c.vat.isNotBlank()) out["vat"] = c.vat
        if (c.siren.isNotBlank()) out["siren"] = c.siren
        if (c.siret.isNotBlank()) out["siret"] = c.siret
        if (c.contract.isNotBlank()) out["contract"] = c.contract
        if (c.modele.isNotBlank()) out["modele"] = c.modele
        if (c.sn.isNotBlank()) out["sn"] = c.sn
        if (c.wStart.isNotBlank()) out["wStart"] = c.wStart
        if (c.wEnd.isNotBlank()) out["wEnd"] = c.wEnd
        return out
    }

    private fun noteText(c: WoClient): String {
        val t = c.extra["texte_ocr"].orEmpty().trim()
        if (t.isEmpty()) return ""
        val src = c.extra["source_ocr"].orEmpty().trim()
        return if (src.isNotBlank()) "$t\n[source : $src]" else t
    }

    private fun rowToClient(ctx: Context, table: TableDef, row: BaseRow): WoClient {
        val v = row.values
        val note = noteField(table)?.let { v[it.id] }?.takeIf { it.isNotBlank() }
        return WoClient(
            name = v["name"].orEmpty(), address = v["address"].orEmpty(), phone = v["phone"].orEmpty(),
            attention = v["attention"].orEmpty(), vat = v["vat"].orEmpty(), siren = v["siren"].orEmpty(),
            siret = v["siret"].orEmpty(), contract = v["contract"].orEmpty(), modele = v["modele"].orEmpty(),
            sn = v["sn"].orEmpty(), wStart = v["wStart"].orEmpty(), wEnd = v["wEnd"].orEmpty(),
            updatedAt = row.updatedAt,
            extra = if (note != null) mapOf("texte_ocr" to note) else emptyMap(),
        )
    }

    private fun matchRow(v: Map<String, String>, sn: String, siret: String, siren: String, name: String): Boolean {
        if (sn.isNotBlank() && normKey(v["sn"].orEmpty()) == sn) return true
        if (sn.isBlank() && siret.isNotBlank() && normKey(v["siret"].orEmpty()) == siret && name.isNotBlank() && normKey(v["name"].orEmpty()) == name) return true
        if (sn.isBlank() && siren.isNotBlank() && normKey(v["siren"].orEmpty()) == siren && name.isNotBlank() && normKey(v["name"].orEmpty()) == name) return true
        return false
    }

    /** Migration unique wo_clients.json → table Clients de la base. Idempotente. */
    @Synchronized
    fun migrateIfNeeded(ctx: Context) {
        val (legacy, fromMigrated) = readLegacy(ctx)
        var table = clientsTable(ctx)
        if (table == null) {
            if (legacy.isEmpty() || (fromMigrated && prefs(ctx).getBoolean(PREF_DONE, false))) {
                // rien à récupérer, ou l'utilisateur a supprimé la table après migration -> on respecte son choix
                return
            }
            table = BaseSchema.ensureClients(ctx)
            prefs(ctx).edit().putString(PREF_TABLE, table.id).apply()
        } else if (prefs(ctx).getBoolean(PREF_DONE, false) && legacy.isEmpty()) {
            return
        }
        val now = System.currentTimeMillis()
        if (legacy.isNotEmpty()) {
            if (legacy.any { noteText(it).isNotBlank() }) table = ensureNoteField(ctx, table)
            val noteId = noteField(table)?.id
            val rows = BaseTable.all(ctx, table.id)
            val out = rows.toMutableList()
            for (c in legacy) {
                val values = clientToValues(c)
                val note = noteText(c)
                if (note.isNotBlank() && noteId != null) values[noteId] = note
                if (values.isEmpty()) continue
                val snN = normKey(c.sn); val siretN = normKey(c.siret); val sirenN = normKey(c.siren); val nameN = normKey(c.name)
                val existingIdx = out.indexOfFirst { r -> matchRow(r.values, snN, siretN, sirenN, nameN) }
                if (existingIdx >= 0) {
                    val cur = out[existingIdx]
                    val merged = LinkedHashMap(cur.values)
                    for ((k, v) in values) if (v.isNotBlank()) merged[k] = v
                    // fusion des notes : on concatène sans écraser
                    if (note.isNotBlank() && noteId != null) {
                        val old = merged[noteId].orEmpty()
                        merged[noteId] = if (old.isBlank()) note else if (old.contains(note)) old else old + "\n" + note
                    }
                    out[existingIdx] = cur.copy(values = merged, updatedAt = now)
                } else {
                    out.add(BaseRow(BaseRow.newId(), values, now, now))
                }
            }
            if (out.size != rows.size || legacy.isNotEmpty()) BaseTable.saveAll(ctx, table.id, out)
            runCatching {
                val src = File(ctx.filesDir, LEGACY_FILE)
                if (src.exists() && !fromMigrated) src.renameTo(File(ctx.filesDir, LEGACY_MIGRATED))
            }
        }
        prefs(ctx).edit().putBoolean(PREF_DONE, true).apply()
    }

    @Synchronized
    fun all(ctx: Context): List<WoClient> {
        migrateIfNeeded(ctx)
        val table = clientsTable(ctx)
            ?: return readLegacy(ctx).first.sortedByDescending { it.updatedAt } // table absente : on sert l'ancien fichier plutôt que rien
        return BaseTable.all(ctx, table.id).map { rowToClient(ctx, table, it) }.sortedByDescending { it.updatedAt }
    }

    @Synchronized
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

    @Synchronized
    fun findBySn(ctx: Context, sn: String): WoClient? {
        val n = normKey(sn)
        if (n.length < 4) return null
        return all(ctx).firstOrNull { normKey(it.sn) == n }
    }

    /** Upsert : clé = SN non vide, sinon siret+nom, sinon siren+nom. */
    @Synchronized
    fun upsertAll(ctx: Context, rows: List<WoClient>): Int {
        migrateIfNeeded(ctx)
        val table = clientsTable(ctx) ?: return 0
        var t = table
        if (rows.any { it.extra["texte_ocr"]?.isNotBlank() == true }) t = ensureNoteField(ctx, t)
        val noteId = noteField(t)?.id
        val cur = BaseTable.all(ctx, t.id).toMutableList()
        var n = 0
        val now = System.currentTimeMillis()
        for (r in rows) {
            if (r.name.isBlank() && r.sn.isBlank() && r.siret.isBlank() && r.siren.isBlank()) continue
            val snN = normKey(r.sn); val siretN = normKey(r.siret); val sirenN = normKey(r.siren); val nameN = normKey(r.name)
            val idx = cur.indexOfFirst { matchRow(it.values, snN, siretN, sirenN, nameN) }
            val values = clientToValues(r).toMutableMap()
            val note = noteText(r)
            if (note.isNotBlank() && noteId != null) values[noteId] = note
            if (idx >= 0) {
                val merged = LinkedHashMap(cur[idx].values)
                for ((k, v) in values) if (v.isNotBlank()) merged[k] = v
                if (note.isNotBlank() && noteId != null) {
                    val old = merged[noteId].orEmpty()
                    if (old.isNotBlank() && !old.contains(note)) merged[noteId] = old + "\n" + note
                }
                cur[idx] = cur[idx].copy(values = merged, updatedAt = now)
            } else {
                cur.add(BaseRow(BaseRow.newId(), values, now, now))
            }
            n++
        }
        if (n > 0) BaseTable.saveAll(ctx, t.id, cur.sortedByDescending { it.updatedAt })
        return n
    }

    fun upsertOne(ctx: Context, c: WoClient) = upsertAll(ctx, listOf(c))

    /** Importe des textes OCR validés : dédup par SN (ou texte identique), texte conservé dans « Texte OCR ». */
    @Synchronized
    fun importOcrEntries(ctx: Context, entries: List<Triple<String, String, String>>): OcrImportResult {
        migrateIfNeeded(ctx)
        val t0 = clientsTable(ctx) ?: return OcrImportResult(0, 0, entries.size)
        var t = ensureNoteField(ctx, t0)
        val noteId = noteField(t)?.id ?: return OcrImportResult(0, 0, entries.size)
        val cur = BaseTable.all(ctx, t.id).toMutableList()
        val now = System.currentTimeMillis()
        var added = 0; var updated = 0; var skipped = 0
        for ((source, group, text) in entries) {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) { skipped++; continue }
            val noteVal = if (source.isNotBlank()) "$trimmed\n[source : $source]" else trimmed
            val sn = firstSn(trimmed)
            val snN = normKey(sn)
            val idx = if (snN.length >= 6) cur.indexOfFirst { normKey(it.values["sn"].orEmpty()) == snN }
                      else cur.indexOfFirst { it.values[noteId] == noteVal || it.values[noteId]?.contains(trimmed) == true }
            if (idx >= 0) {
                val row = cur[idx]
                val v = LinkedHashMap(row.values)
                val old = v[noteId].orEmpty()
                if (!old.contains(trimmed)) v[noteId] = if (old.isBlank()) noteVal else old + "\n" + noteVal
                if (snN.isNotBlank() && v["sn"].isNullOrBlank()) v["sn"] = sn
                if (group.isNotBlank() && v["name"].isNullOrBlank()) v["name"] = group
                cur[idx] = row.copy(values = v, updatedAt = now)
                updated++
            } else {
                val v = LinkedHashMap<String, String>()
                if (group.isNotBlank()) v["name"] = group
                if (sn.isNotBlank()) v["sn"] = sn
                v[noteId] = noteVal
                cur.add(BaseRow(BaseRow.newId(), v, now, now))
                added++
            }
        }
        if (added + updated > 0) BaseTable.saveAll(ctx, t.id, cur)
        return OcrImportResult(added, updated, skipped)
    }

    /** Supprime la fiche exacte. */
    @Synchronized
    fun remove(ctx: Context, target: WoClient): Int {
        migrateIfNeeded(ctx)
        val table = clientsTable(ctx) ?: return 0
        val rows = BaseTable.all(ctx, table.id)
        val idx = rows.indexOfFirst { rowToClient(ctx, table, it) == target }
        if (idx < 0) return 0
        BaseTable.saveAll(ctx, table.id, rows.filterIndexed { i, _ -> i != idx })
        return 1
    }
}
