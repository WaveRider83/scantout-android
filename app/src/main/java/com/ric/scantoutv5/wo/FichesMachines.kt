package com.ric.scantoutv5.wo

import com.ric.scantoutv5.Texte

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Fiche client = une ligne de la base **table « Clients »** (table système utilisateur,
 * entièrement modifiable). L'ancien stockage `clients_legacy.json` est migré automatiquement
 * (renommé en `clients_legacy.json.migrated`) au premier accès.
 *
 * Les champs reconnus : name, address, phone, attention, vat, siren, siret, contract, modele,
 * sn, wStart, wEnd (id = clé). Un champ « Texte OCR » (libellé) accueille le texte OCR validé.
 * Champs personnalisés ajoutés par l'utilisateur : conservés tels quels (non lus ici).
 */
data class FicheMachine(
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
        fun fromJson(o: JSONObject) = FicheMachine(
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

object FichesMachines {
    private const val LEGACY_FILE = "clients_legacy.json"
    private const val LEGACY_MIGRATED = "clients_legacy.json.migrated"
    private const val PREFS = Prefs.FILE
    private const val PREF_DONE = "clients_migrated_v1"
    private const val PREF_TABLE = "clients_table_id"
    private const val NOTE_LABEL = "Texte OCR"

    private val FIELD_KEYS = listOf("name", "address", "phone", "attention", "vat", "siren", "siret", "contract", "modele", "sn", "wStart", "wEnd")

    private fun normKey(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
    private fun firstSn(text: String) =
        Regex("""[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]""").findAll(text).map { it.value.trim('-', '_', '.', '/') }
            .firstOrNull { it.length in 5..20 && it.any(Char::isLetter) && it.any(Char::isDigit) } ?: ""

    private fun prefs(ctx: Context) = Prefs.get(ctx)

    // ---- Mapping table « wo » (table personnalisée principale) ----
    // ---- Colonnes de la table des machines ---------------------------------------------------
    // Aucun identifiant de champ n'est écrit ici : une base recréée en change, et ils donnent à qui
    // lit le code la structure privée de l'utilisateur. Chaque colonne est donc retrouvée par son
    // INTITULÉ sur la table réellement présente. Les noms CH_* qui suivent sont des RÔLES.
    enum class Col { SN, NAME, HOSPITAL, PHONE, EMAIL, VAT, SIREN, SIRET, CONTRACT, MODELE, GTIN,
                     WSTART, WEND, ATTENTION, ADDRLINE, STREET, CP, CITY, POSTNO, DISTRICT }

    /** Intitulés reconnus pour chaque rôle, du plus précis au plus vague. */
    private val MOTS: List<Pair<Col, List<String>>> = listOf(
        Col.SN to listOf("serial no", "serial number", "numero de serie", "n de serie"),
        Col.HOSPITAL to listOf("hospital", "hopital", "etablissement"),
        Col.NAME to listOf("customer", "client", "nom du client", "name", "nom"),
        Col.PHONE to listOf("telephone", "phone", "tel"),
        Col.EMAIL to listOf("courriel", "email", "mail"),
        Col.VAT to listOf("vat", "tva"),
        Col.SIRET to listOf("siret"),
        Col.SIREN to listOf("siren"),
        Col.CONTRACT to listOf("contrat", "contract"),
        Col.GTIN to listOf("gtin", "code produit", "codes produit", "code s produit", "ean", "code barre", "product code"),
        Col.MODELE to listOf("modele", "model", "product", "produit"),
        Col.WSTART to listOf("wty start", "warranty start", "debut garantie", "garantie debut"),
        Col.WEND to listOf("wty end", "warranty end", "fin garantie", "garantie fin"),
        Col.ATTENTION to listOf("attention", "contact"),
        Col.ADDRLINE to listOf("adresse", "address"),
        Col.STREET to listOf("street", "rue"),
        Col.CP to listOf("code postal", "postal code", "cp"),
        Col.POSTNO to listOf("post no", "boite postale", "bp"),
        Col.DISTRICT to listOf("district", "quartier"),
        Col.CITY to listOf("city", "ville", "commune"),
    )

    /** Colonnes retenues : un identifiant par rôle, absent si aucun intitulé ne correspond. */
    data class Cols(val ids: Map<Col, String>) {
        operator fun get(c: Col): String = ids[c].orEmpty()
        fun has(c: Col): Boolean = ids[c] != null
    }

    @Volatile private var lie: Cols = Cols(emptyMap())
    @Volatile private var tableMemo: String? = null

    val CH_SN: String get() = lie[Col.SN]
    val CH_NAME: String get() = lie[Col.NAME]
    val CH_HOSPITAL: String get() = lie[Col.HOSPITAL]
    val CH_PHONE: String get() = lie[Col.PHONE]
    val CH_EMAIL: String get() = lie[Col.EMAIL]
    val CH_VAT: String get() = lie[Col.VAT]
    val CH_SIREN: String get() = lie[Col.SIREN]
    val CH_SIRET: String get() = lie[Col.SIRET]
    val CH_CONTRACT: String get() = lie[Col.CONTRACT]
    val CH_MODELE: String get() = lie[Col.MODELE]
    val CH_WSTART: String get() = lie[Col.WSTART]
    val CH_WEND: String get() = lie[Col.WEND]
    val CH_ATTENTION: String get() = lie[Col.ATTENTION]
    val CH_ADDRLINE: String get() = lie[Col.ADDRLINE]
    val CH_STREET: String get() = lie[Col.STREET]
    val CH_CP: String get() = lie[Col.CP]
    val CH_CITY: String get() = lie[Col.CITY]
    val CH_POSTNO: String get() = lie[Col.POSTNO]
    val CH_DISTRICT: String get() = lie[Col.DISTRICT]

    /** Résout les colonnes d'une table donnée (pur : aucune lecture, aucun effet). */
    fun colsFor(t: TableDef): Cols {
        val pris = HashSet<String>()
        val out = LinkedHashMap<Col, String>()
        for ((col, mots) in MOTS) {
            val f = t.fields.firstOrNull { f -> f.id !in pris && mots.any { m -> normLabel(f.label).contains(m) } }
            if (f != null) { out[col] = f.id; pris += f.id }
        }
        return Cols(out)
    }

    private fun normLabel(s: String): String =
        Texte.fold(s).replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Résout et mémorise les colonnes de la table des machines. */
    @Synchronized
    fun cols(ctx: Context): Cols {
        // Chemin chaud : la table deja connue, dont on ne relit que la STRUCTURE (pas les lignes).
        tableMemo?.let { id -> BaseSchema.table(ctx, id)?.let { t ->
            val sig = signature(t)
            cacheCols?.let { (s, c) -> if (s == sig) { lie = c; return c } }
        } }
        val t = table(ctx) ?: return Cols(emptyMap()).also { lie = it }
        val c = colsFor(t)
        cacheCols = signature(t) to c
        lie = c
        return c
    }

    private fun signature(t: TableDef) = t.id + ":" + t.fields.joinToString(",") { it.id + it.label }

    @Volatile private var cacheCols: Pair<String, Cols>? = null

    private fun isMachineTable(t: TableDef): Boolean =
        t.fields.any { it.key && it.id == CH_SN }

    /** Table à utiliser : la table « wo » si présente, sinon la table Clients historique. */
    private fun table(ctx: Context): TableDef? {
        val tables = BaseSchema.all(ctx)
        val t = DataRoles.machineTable(tables) { id -> BaseTable.all(ctx, id).map { it.values } }
            ?.let { h -> tables.firstOrNull { it.id == h.tableId } }
            ?: clientsTable(ctx)
        tableMemo = t?.id
        return t
    }

    private fun isWo(t: TableDef) = t.id == tableMemo

    /** wo → vue générique Clients (lecture). */
    private fun toCard(v: Map<String, String>): Map<String, String> {
        fun g(id: String) = v[id].orEmpty()
        val composed = listOf(g(CH_STREET), listOf(g(CH_CP), g(CH_CITY)).filter { it.isNotBlank() }.joinToString(" "))
            .filter { it.isNotBlank() }.joinToString(", ")
        return mapOf(
            "name" to g(CH_NAME), "sn" to g(CH_SN), "phone" to g(CH_PHONE),
            "vat" to g(CH_VAT), "contract" to g(CH_CONTRACT), "modele" to g(CH_MODELE),
            "wStart" to g(CH_WSTART), "wEnd" to g(CH_WEND), "attention" to g(CH_ATTENTION),
            "siren" to g(CH_SIREN), "siret" to g(CH_SIRET),
            "address" to g(CH_ADDRLINE).ifBlank { composed },
        )
    }

    /** Vue générique Clients → wo (écriture). */
    private fun toRow(v: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun put(id: String, key: String) { v[key]?.takeIf { it.isNotBlank() }?.let { out[id] = it } }
        put(CH_NAME, "name"); put(CH_SN, "sn"); put(CH_PHONE, "phone"); put(CH_VAT, "vat")
        put(CH_CONTRACT, "contract"); put(CH_MODELE, "modele"); put(CH_WSTART, "wStart"); put(CH_WEND, "wEnd")
        put(CH_ATTENTION, "attention"); put(CH_SIREN, "siren"); put(CH_SIRET, "siret"); put(CH_ADDRLINE, "address")
        return out
    }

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
        else BaseSchema.addField(ctx, table.id, NOTE_LABEL, FieldType.TEXT).valueOrNull?.let { BaseSchema.table(ctx, table.id) } ?: table

    /** Lit l'ancien fichier, qu'il soit encore actif ou déjà renommé en .migrated. */
    private fun readLegacy(ctx: Context): Pair<List<FicheMachine>, Boolean> {
        fun read(f: File): List<FicheMachine> = runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { FicheMachine.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        val active = File(ctx.filesDir, LEGACY_FILE)
        if (active.exists()) return read(active) to false
        val migrated = File(ctx.filesDir, LEGACY_MIGRATED)
        if (migrated.exists()) return read(migrated) to true
        return emptyList<FicheMachine>() to false
    }

    private fun clientToValues(c: FicheMachine, wo: Boolean): LinkedHashMap<String, String> {
        if (wo) return LinkedHashMap(toRow(mapOf(
            "name" to c.name, "address" to c.address, "phone" to c.phone, "attention" to c.attention,
            "vat" to c.vat, "siren" to c.siren, "siret" to c.siret, "contract" to c.contract,
            "modele" to c.modele, "sn" to c.sn, "wStart" to c.wStart, "wEnd" to c.wEnd,
        )))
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

    private fun noteText(c: FicheMachine): String {
        val t = c.extra["texte_ocr"].orEmpty().trim()
        if (t.isEmpty()) return ""
        val src = c.extra["source_ocr"].orEmpty().trim()
        return if (src.isNotBlank()) "$t\n[source : $src]" else t
    }

    private fun rowToClient(ctx: Context, table: TableDef, row: BaseRow): FicheMachine {
        if (isWo(table)) {
            val g = toCard(row.values)
            return FicheMachine(
                name = g["name"].orEmpty(), address = g["address"].orEmpty(), phone = g["phone"].orEmpty(),
                attention = g["attention"].orEmpty(), vat = g["vat"].orEmpty(), siren = g["siren"].orEmpty(),
                siret = g["siret"].orEmpty(), contract = g["contract"].orEmpty(), modele = g["modele"].orEmpty(),
                sn = g["sn"].orEmpty(), wStart = g["wStart"].orEmpty(), wEnd = g["wEnd"].orEmpty(),
                updatedAt = row.updatedAt,
            )
        }
        val v = row.values
        val note = noteField(table)?.let { v[it.id] }?.takeIf { it.isNotBlank() }
        return FicheMachine(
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

    /** Migration unique clients_legacy.json → table Clients de la base. Idempotente. */
    @Synchronized
    fun migrateIfNeeded(ctx: Context) {
        if (BaseSchema.all(ctx).any { isMachineTable(it) }) return // table wo présente : pas de migration Clients
        val (legacy, fromMigrated) = readLegacy(ctx)
        if (prefs(ctx).getBoolean(PREF_DONE, false)) return // déjà migré — ne plus jamais re-fusionner
        var table = table(ctx) ?: return
        val now = System.currentTimeMillis()
        if (legacy.isNotEmpty()) {
            if (legacy.any { noteText(it).isNotBlank() }) table = ensureNoteField(ctx, table)
            val noteId = noteField(table)?.id
            val rows = BaseTable.all(ctx, table.id)
            val out = rows.toMutableList()
            for (c in legacy) {
                val values = clientToValues(c, isWo(table))
                val note = noteText(c)
                if (note.isNotBlank() && noteId != null) values[noteId] = note
                if (values.isEmpty()) continue
                val snN = normKey(c.sn); val siretN = normKey(c.siret); val sirenN = normKey(c.siren); val nameN = normKey(c.name)
                val existingIdx = out.indexOfFirst { r -> matchRow(if (isWo(table)) toCard(r.values) else r.values, snN, siretN, sirenN, nameN) }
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
    fun all(ctx: Context): List<FicheMachine> {
        migrateIfNeeded(ctx)
        var table = table(ctx)
            ?: return readLegacy(ctx).first.sortedByDescending { it.updatedAt } // table absente : on sert l'ancien fichier plutôt que rien
        return BaseTable.all(ctx, table.id).map { rowToClient(ctx, table, it) }.sortedByDescending { it.updatedAt }
    }

    @Synchronized
    fun findBySnInText(ctx: Context, rawText: String): FicheMachine? {
        val hay = normKey(rawText)
        if (hay.length < 6) return null
        var best: FicheMachine? = null
        var bestLen = 0
        for (c in all(ctx)) {
            val k = normKey(c.sn)
            if (k.length >= 6 && k.length > bestLen && hay.contains(k)) { best = c; bestLen = k.length }
        }
        return best
    }

    /**
     * Existe-t-il une table de machines dans la base ? Sans elle, un numéro ne peut être ni
     * confirmé ni infirmé : l'app doit dire « aucune table de machines », jamais « SN inconnu » —
     * ce dernier laisse croire que le numéro lu est faux alors qu'il est simplement hors d'un
     * périmètre qui n'a pas été désigné.
     */
    @Synchronized
    fun hasMachineTable(ctx: Context): Boolean = table(ctx) != null

    @Synchronized
    fun findBySn(ctx: Context, sn: String): FicheMachine? {
        val n = normKey(sn)
        if (n.length < 4) return null
        return all(ctx).firstOrNull { normKey(it.sn) == n }
    }

    /**
     * Machines dont le SN correspond à l'une des [values] : MÊME règle que [findBySn], mais une
     * seule lecture de la table pour N candidats (suggestions du champ lié).
     */
    @Synchronized
    fun bySns(ctx: Context, values: List<String>): Map<String, FicheMachine> {
        if (values.isEmpty()) return emptyMap()
        val all = all(ctx)
        val out = HashMap<String, FicheMachine>()
        for (v in values) {
            val n = normKey(v)
            if (n.length < 4) continue
            all.firstOrNull { normKey(it.sn) == n }?.let { out[v] = it }
        }
        return out
    }

    /**
     * Machines dont le champ lié [source] vaut l'une des [values] : MÊME résolution de colonne
     * et même comparaison que [findByField], sur une seule lecture de la table.
     */
    @Synchronized
    fun byField(ctx: Context, source: String, values: List<String>): Map<String, FicheMachine> {
        val t = table(ctx) ?: return emptyMap()
        val col = columnFor(source, t, colsFor(t)) ?: return emptyMap()
        val rows = BaseTable.all(ctx, t.id)
        val out = HashMap<String, FicheMachine>()
        for (v in values) {
            val row = com.ric.scantoutv5.FicheLookup.find(rows, col, v) ?: continue
            out[v] = rowToClient(ctx, t, row)
        }
        return out
    }

    /**
     * Retrouve une machine par un champ lié du modèle de fiche (source du champ : alias de rôle
     * ou id de colonne de la table principale). Comparaison insensible casse/accents/espaces.
     */
    @Synchronized
    fun findByField(ctx: Context, source: String, value: String): FicheMachine? {
        migrateIfNeeded(ctx)
        val t = table(ctx) ?: return null
        val c = colsFor(t)
        val col = columnFor(source, t, c) ?: return null
        val row = com.ric.scantoutv5.FicheLookup.find(BaseTable.all(ctx, t.id), col, value) ?: return null
        return rowToClient(ctx, t, row)
    }

    internal fun columnFor(source: String, t: TableDef, c: Cols): String? {
        t.fields.firstOrNull { it.id == source }?.let { return it.id }
        val role = when (source) {
            "sn" -> Col.SN
            "client_nom", "client", "customer", "name" -> Col.NAME
            "modele", "model", "model_mes", "modelmes" -> Col.MODELE
            "gtin", "code_produit", "code_produits", "ean" -> Col.GTIN
            "tva" -> Col.VAT
            "telephone" -> Col.PHONE
            "adresse" -> Col.ADDRLINE
            "attention" -> Col.ATTENTION
            "siren" -> Col.SIREN
            "siret" -> Col.SIRET
            "contrat" -> Col.CONTRACT
            "wty_start", "wstart" -> Col.WSTART
            "wty_end", "wend" -> Col.WEND
            else -> null
        }
        return role?.let { if (c.has(it)) c[it] else null }
    }

    /** Upsert : clé = SN non vide, sinon siret+nom, sinon siren+nom. */
    @Synchronized
    fun upsertAll(ctx: Context, rows: List<FicheMachine>): Int {
        migrateIfNeeded(ctx)
        var table = table(ctx) ?: return 0
        var t = table
        val woMode = isWo(t)
        if (!woMode && rows.any { it.extra["texte_ocr"]?.isNotBlank() == true }) t = ensureNoteField(ctx, t)
        val noteId = if (woMode) CH_ATTENTION else noteField(t)?.id
        val cur = BaseTable.all(ctx, t.id).toMutableList()
        var n = 0
        val now = System.currentTimeMillis()
        for (r in rows) {
            if (r.name.isBlank() && r.sn.isBlank() && r.siret.isBlank() && r.siren.isBlank()) continue
            val snN = normKey(r.sn); val siretN = normKey(r.siret); val sirenN = normKey(r.siren); val nameN = normKey(r.name)
            val idx = cur.indexOfFirst { matchRow(if (isWo(t)) toCard(it.values) else it.values, snN, siretN, sirenN, nameN) }
            val values = clientToValues(r, isWo(t)).toMutableMap()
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

    fun upsertOne(ctx: Context, c: FicheMachine) = upsertAll(ctx, listOf(c))

    /** Importe des textes OCR validés : dédup par SN (ou texte identique), texte conservé dans « Texte OCR ». */
    @Synchronized
    fun importOcrEntries(ctx: Context, entries: List<Triple<String, String, String>>): OcrImportResult {
        migrateIfNeeded(ctx)
        val t0 = table(ctx) ?: return OcrImportResult(0, 0, entries.size)
        val woMode = isWo(t0)
        val t = if (woMode) t0 else ensureNoteField(ctx, t0)
        val noteId = if (woMode) CH_ATTENTION else (noteField(t)?.id ?: return OcrImportResult(0, 0, entries.size))
        val cur = BaseTable.all(ctx, t.id).toMutableList()
        val now = System.currentTimeMillis()
        var added = 0; var updated = 0; var skipped = 0
        for ((source, group, text) in entries) {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) { skipped++; continue }
            val noteVal = if (source.isNotBlank()) "$trimmed\n[source : $source]" else trimmed
            val sn = firstSn(trimmed)
            val snN = normKey(sn)
            val snOf: (Map<String,String>) -> String = { v -> if (woMode) v[CH_SN].orEmpty() else v["sn"].orEmpty() }
            val nameOf: (Map<String,String>) -> String = { v -> if (woMode) v[CH_NAME].orEmpty() else v["name"].orEmpty() }
            val idx = if (snN.length >= 6) cur.indexOfFirst { normKey(snOf(it.values)) == snN }
                      else cur.indexOfFirst { it.values[noteId] == noteVal || it.values[noteId]?.contains(trimmed) == true }
            if (idx >= 0) {
                val row = cur[idx]
                val v = LinkedHashMap(row.values)
                val old = v[noteId].orEmpty()
                if (!old.contains(trimmed)) v[noteId] = if (old.isBlank()) noteVal else old + "\n" + noteVal
                if (snN.isNotBlank() && snOf(v).isBlank()) v[if (woMode) CH_SN else "sn"] = sn
                if (group.isNotBlank() && nameOf(v).isBlank()) v[if (woMode) CH_NAME else "name"] = group
                cur[idx] = row.copy(values = v, updatedAt = now)
                updated++
            } else {
                val v = LinkedHashMap<String, String>()
                if (group.isNotBlank()) v[if (woMode) CH_NAME else "name"] = group
                if (sn.isNotBlank()) v[if (woMode) CH_SN else "sn"] = sn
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
    fun remove(ctx: Context, target: FicheMachine): Int {
        migrateIfNeeded(ctx)
        var table = table(ctx) ?: return 0
        val rows = BaseTable.all(ctx, table.id)
        val idx = rows.indexOfFirst { rowToClient(ctx, table, it) == target }
        if (idx < 0) return 0
        BaseTable.saveAll(ctx, table.id, rows.filterIndexed { i, _ -> i != idx })
        return 1
    }
}
