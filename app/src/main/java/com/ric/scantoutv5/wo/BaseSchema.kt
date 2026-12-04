package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Types de champs du modèle de base. */
enum class FieldType(val label: String) {
    TEXT("Texte"),
    NUMBER("Nombre"),
    DATE("Date"),
    PHONE("Téléphone"),
    EMAIL("Email"),
    SIREN("SIREN"),
    SIRET("SIRET"),
    VAT("TVA"),
    COMPUTED("Calculé"),
    REFERENCE("Référence (autre table)"),
    BOOL("Oui/Non");

    companion object { fun byName(s: String) = entries.firstOrNull { it.name == s } ?: TEXT }
}

data class FieldDef(
    val id: String,
    val label: String,
    val type: FieldType = FieldType.TEXT,
    /** clé de jointure (ex. SN) — plusieurs tables peuvent partager la même clé (ex. "sn"). */
    val key: Boolean = false,
    /** Champ source (id d'un autre champ de la table) utilisé pour une recherche auto en ligne — ex. TVA via nom/SIREN. Null = désactivé. */
    val lookup: String? = null,
    /** Spec JSON d'un champ calculé (type COMPUTED). Voir ComputedFields. */
    val computed: String? = null,
    /** Table cible d'un champ REFERENCE. Stocke la valeur = id de la ligne liée. */
    val refTable: String? = null,
) {
    fun toJson() = JSONObject().put("id", id).put("label", label).put("type", type.name).put("key", key).apply { lookup?.let { put("lookup", it) }; computed?.let { put("computed", it) }; refTable?.let { put("refTable", it) } }
    companion object {
        fun fromJson(o: JSONObject) = FieldDef(o.getString("id"), o.getString("label"), FieldType.byName(o.optString("type", "TEXT")), o.optBoolean("key", false), o.optString("lookup").ifBlank { null }, o.optString("computed").ifBlank { null }, o.optString("refTable").ifBlank { null })
        fun newId() = "f_" + UUID.randomUUID().toString().take(8)
    }
}

data class TableDef(
    val id: String,
    val label: String,
    val fields: List<FieldDef> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    /** Table automatique (régénérée par l'app, ex. Captures OCR) : structure verrouillée. */
    val auto: Boolean = false,
    /** Si true : lignes modifiables (rétro-compat). */
    val manualRows: Boolean = false,
    /** Table système (« Système ») : structure modifiable, non supprimable. */
    val system: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("label", label).put("createdAt", createdAt).put("auto", auto).put("manualRows", manualRows).put("system", system)
        .put("fields", JSONArray().also { a -> fields.forEach { a.put(it.toJson()) } })
    companion object {
        fun fromJson(o: JSONObject): TableDef {
            val fs = o.optJSONArray("fields")
            val fields = if (fs == null) emptyList() else (0 until fs.length()).map { FieldDef.fromJson(fs.getJSONObject(it)) }
            return TableDef(o.getString("id"), o.getString("label"), fields, o.optLong("createdAt", 0L), o.optBoolean("auto", false), o.optBoolean("manualRows", false), o.optBoolean("system", false))
        }
        fun newId() = "t_" + UUID.randomUUID().toString().take(8)
    }
}

/** Registre des tables (« modèle de base ») : créé/modifié par l'utilisateur, alimenté par les imports. */
object BaseSchema {
    private const val FILE = "base_schema.json"
    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    @Synchronized
    fun all(ctx: Context): List<TableDef> {
        val f = file(ctx)
        if (!f.exists()) {
            val seeded = seed(ctx)
            return ensureScantout(ctx, seeded)
        }
        val list = runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { TableDef.fromJson(arr.getJSONObject(it)) }
        }.getOrElse { e ->
            // Ne JAMAIS réamorcer : un fichier corrompu garderait ses ids d'origine ;
            // réamorcer casserait silencieusement toutes les liaisons base:<table>:<champ>.
            android.util.Log.e("BaseSchema", "base_schema.json illisible — base laissée vide, fichier conservé", e)
            return emptyList()
        }
        return ensureScantout(ctx, list)
    }

    const val SCINTOUT_ID = "t_scantout"

    /** Table système « Système » : TVA + identité société/technicien. Structure modifiable, non supprimable, multi-lignes. La 1re ligne sert de ligne par défaut. */
    private fun scantoutFields(): List<FieldDef> = listOf(
        FieldDef("tva", "TVA intracom", FieldType.VAT),
        FieldDef("technicien", "Technicien", FieldType.TEXT),
        FieldDef("matricule", "Matricule", FieldType.TEXT),
        FieldDef("telephone", "Téléphone", FieldType.PHONE),
        FieldDef("email", "Email", FieldType.EMAIL),
    )

    private fun ensureScantout(ctx: Context, list: List<TableDef>): List<TableDef> {
        val existing = list.firstOrNull { it.id == SCINTOUT_ID }
        if (existing != null) {
            var changed = existing
            if (!existing.system || existing.auto || !existing.manualRows) changed = changed.copy(system = true, auto = false, manualRows = true)
            if (changed.label == "Scantout") changed = changed.copy(label = "Système")
            val fOld = changed.fields.firstOrNull { it.id == "tva" }
            if (fOld != null && fOld.label == "TVA") {
                changed = changed.copy(fields = changed.fields.map { if (it.id == "tva") it.copy(label = "TVA intracom") else it })
            }
            if (changed.fields.any { it.id == "signature" }) {
                changed = changed.copy(fields = changed.fields.filterNot { it.id == "signature" })
            }
            if (changed !== existing) {
                val upgraded = list.map { if (it.id == SCINTOUT_ID) changed else it }
                saveAll(ctx, upgraded)
                return upgraded
            }
            return list
        }
        val t = TableDef(SCINTOUT_ID, "Système", scantoutFields(), 0L, auto = false, manualRows = true, system = true)
        val merged = list + t
        saveAll(ctx, merged)
        if (BaseTable.all(ctx, SCINTOUT_ID).isEmpty()) {
            BaseTable.saveAll(ctx, SCINTOUT_ID,
                listOf(BaseRow(BaseRow.newId(), emptyMap(), System.currentTimeMillis(), System.currentTimeMillis())))
        }
        return merged
    }

    /** Écriture atomique (temp + rename) avec .bak de l'ancienne version. */
    private fun atomicWrite(target: File, content: String) {
        runCatching { if (target.exists()) target.copyTo(File(target.parentFile, target.name + ".bak"), overwrite = true) }
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content)
        val renamed = runCatching { tmp.renameTo(target) }.getOrDefault(false)
        if (!renamed) {
            // renameTo peut échouer silencieusement selon le stockage : copie + suppression en secours
            runCatching { tmp.copyTo(target, overwrite = true) }.onFailure { android.util.Log.e("BaseSchema", "atomicWrite: échec écriture $target", it) }
            runCatching { tmp.delete() }
        }
    }

    @Synchronized
    private fun saveAll(ctx: Context, tables: List<TableDef>) {
        val arr = JSONArray(); tables.forEach { arr.put(it.toJson()) }
        atomicWrite(file(ctx), arr.toString())
    }

    /** Premier lancement : une table « Clients » amorcée à partir des anciennes colonnes. */
    /** Re-crée la table « Clients » (champs standard) si absente. Utilisé par la migration WoClients. */
    @Synchronized
    fun ensureClients(ctx: Context): TableDef {
        all(ctx).firstOrNull { it.label.equals("Clients", true) }?.let { return it }
        val fields = listOf(
            FieldDef("name", "Nom du client", FieldType.TEXT),
            FieldDef("address", "Adresse", FieldType.TEXT),
            FieldDef("phone", "Téléphone", FieldType.PHONE),
            FieldDef("attention", "À l'attention de", FieldType.TEXT),
            FieldDef("vat", "TVA", FieldType.VAT),
            FieldDef("siren", "SIREN", FieldType.SIREN),
            FieldDef("siret", "SIRET", FieldType.SIRET),
            FieldDef("contract", "Type de contrat", FieldType.TEXT),
            FieldDef("modele", "Modèle / machine", FieldType.TEXT),
            FieldDef("sn", "SN / série", FieldType.TEXT, key = true),
            FieldDef("wStart", "Warranty start", FieldType.DATE),
            FieldDef("wEnd", "Warranty end", FieldType.DATE),
        )
        val t = TableDef(TableDef.newId(), "Clients", fields)
        saveAll(ctx, all(ctx) + t)
        return t
    }

    private fun seed(ctx: Context): List<TableDef> {
        val fields = listOf(
            FieldDef("name", "Nom du client", FieldType.TEXT),
            FieldDef("address", "Adresse", FieldType.TEXT),
            FieldDef("phone", "Téléphone", FieldType.PHONE),
            FieldDef("attention", "À l'attention de", FieldType.TEXT),
            FieldDef("vat", "TVA", FieldType.VAT),
            FieldDef("siren", "SIREN", FieldType.SIREN),
            FieldDef("siret", "SIRET", FieldType.SIRET),
            FieldDef("contract", "Type de contrat", FieldType.TEXT),
            FieldDef("modele", "Modèle / machine", FieldType.TEXT),
            FieldDef("sn", "SN / série", FieldType.TEXT, key = true),
            FieldDef("wStart", "Warranty start", FieldType.DATE),
            FieldDef("wEnd", "Warranty end", FieldType.DATE),
        )
        val t = TableDef(TableDef.newId(), "Clients", fields)
        saveAll(ctx, listOf(t))
        return listOf(t)
    }

    const val OCR_CAPTURES_ID = "t_ocr_captures"

    /** Table auto « Captures OCR » : une ligne par capture (groupes + hors groupe). */
    @Synchronized
    fun ocrCapturesTable(ctx: Context): TableDef {
        table(ctx, OCR_CAPTURES_ID)?.let { return it }
        val fields = listOf(
            FieldDef("fichier", "Fichier", FieldType.TEXT, key = true),
            FieldDef("groupe", "Groupe", FieldType.TEXT),
            FieldDef("sousgroupe", "Sous-groupe", FieldType.TEXT),
            FieldDef("date", "Date", FieldType.TEXT),
            FieldDef("ocr", "Texte OCR", FieldType.TEXT),
        )
        val t = TableDef(OCR_CAPTURES_ID, "Captures OCR", fields, 0L, auto = true)
        saveAll(ctx, all(ctx) + t)
        return t
    }

    fun table(ctx: Context, id: String): TableDef? = all(ctx).firstOrNull { it.id == id }

    fun addTable(ctx: Context, label: String): TableDef {
        val t = TableDef(TableDef.newId(), label.trim().ifBlank { "Nouvelle table" })
        saveAll(ctx, all(ctx) + t)
        return t
    }

    fun renameTable(ctx: Context, id: String, label: String) {
        if (label.isBlank()) return
        saveAll(ctx, all(ctx).map { if (it.id == id) it.copy(label = label.trim()) else it })
    }

    /** Suppression d'une table + sa table de données JSON (supprimée par l'appelant si souhaité). */
    fun deleteTable(ctx: Context, id: String) {
        val t = all(ctx).firstOrNull { it.id == id } ?: return
        if (t.system) return
        saveAll(ctx, all(ctx).filter { it.id != id })
        File(ctx.filesDir, "base_data_$id.json").delete()
        // Nettoie les références restantes : table par défaut de l'import + profils d'import de la table
        val prefs = ctx.getSharedPreferences("wo_prefs", android.content.Context.MODE_PRIVATE)
        if (prefs.getString("import_default_table_id", null) == id) prefs.edit().remove("import_default_table_id").apply()
        runCatching { ImportProfiles2.removeForTable(ctx, id) }
    }

    fun addField(ctx: Context, tableId: String, label: String, type: FieldType, key: Boolean = false, lookup: String? = null, computed: String? = null, refTable: String? = null): FieldDef? {
        val clean = label.trim(); if (clean.isEmpty()) return null
        val f = FieldDef(FieldDef.newId(), clean, type, key, lookup, computed, if (type == FieldType.REFERENCE) refTable else null)
        saveAll(ctx, all(ctx).map { t ->
            if (t.id != tableId) t
            else t.copy(fields = (if (f.key) t.fields.map { it.copy(key = false) } else t.fields) + f)
        })
        return f
    }

    fun updateField(ctx: Context, tableId: String, fieldId: String, label: String? = null, type: FieldType? = null, key: Boolean? = null, lookup: String? = null, setLookup: Boolean = false, refTable: String? = null, setRefTable: Boolean = false) {
        saveAll(ctx, all(ctx).map { t ->
            if (t.id != tableId) return@map t
            val target = t.fields.find { it.id == fieldId } ?: return@map t
            val makeKey = key == true && !target.key
            t.copy(fields = t.fields.map { f ->
                when {
                    f.id == fieldId -> f.copy(
                        label = label?.trim()?.ifBlank { f.label } ?: f.label,
                        type = type ?: f.type,
                        key = key ?: f.key,
                        lookup = if (setLookup) lookup else f.lookup,
                        computed = if ((type ?: f.type) == FieldType.COMPUTED) f.computed else null,
                        refTable = if ((type ?: f.type) == FieldType.REFERENCE) (if (setRefTable) refTable else f.refTable) else null
                    )
                    makeKey -> f.copy(key = false)   // une seule clé par table
                    else -> f
                }
            })
        })
    }

    fun deleteField(ctx: Context, tableId: String, fieldId: String) {
        saveAll(ctx, all(ctx).map { t ->
            if (t.id == tableId) t.copy(fields = t.fields.filter { it.id != fieldId }) else t
        })
        // les données conservent la clé orpheline dans row.values : ignorée à la lecture
    }
}

/** Lignes d'une table : valeurs par id de champ. */
data class BaseRow(val id: String, val values: Map<String, String>, val createdAt: Long, val updatedAt: Long) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("createdAt", createdAt).put("updatedAt", updatedAt)
        .put("values", JSONObject().also { o -> values.forEach { (k, v) -> o.put(k, v) } })
    companion object {
        fun fromJson(o: JSONObject): BaseRow {
            val v = o.optJSONObject("values") ?: JSONObject()
            val values = v.keys().asSequence().associateWith { v.optString(it, "") }
            return BaseRow(o.getString("id"), values, o.optLong("createdAt", 0L), o.optLong("updatedAt", 0L))
        }
        fun newId() = "r_" + UUID.randomUUID().toString().take(10)
    }
}

/** Lecture/écriture des données d'une table (un fichier JSON par table). */
object BaseTable {
    private fun file(ctx: Context, tableId: String) = File(ctx.filesDir, "base_data_$tableId.json")

    @Synchronized
    fun all(ctx: Context, tableId: String): List<BaseRow> = runCatching {
        val arr = JSONArray(file(ctx, tableId).readText())
        (0 until arr.length()).map { BaseRow.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun saveAll(ctx: Context, tableId: String, rows: List<BaseRow>) {
        val arr = JSONArray(); rows.forEach { arr.put(it.toJson()) }
        val target = file(ctx, tableId)
        runCatching { if (target.exists()) target.copyTo(File(target.parentFile, target.name + ".bak"), overwrite = true) }
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(target)
    }

    /** Insertion/maj par clé (champ key de la table). Retourne (ajoutées, màj). */
    @Synchronized
    fun upsertByKey(ctx: Context, table: TableDef, rows: List<Map<String, String>>): Pair<Int, Int> {
        val keyField = table.fields.firstOrNull { it.key }
        val cur = all(ctx, table.id).toMutableList()
        var added = 0; var updated = 0
        val now = System.currentTimeMillis()
        for (values in rows) {
            val cleaned = values.filterValues { it.isNotBlank() }
            if (cleaned.isEmpty()) continue
            val keyVal = keyField?.let { cleaned[it.id] }?.trim().orEmpty()
            val idx = if (keyField != null && keyVal.isNotBlank())
                cur.indexOfFirst { it.values[keyField.id].orEmpty().equals(keyVal, ignoreCase = true) } else -1
            if (idx >= 0) {
                cur[idx] = cur[idx].copy(values = cur[idx].values + cleaned, updatedAt = now); updated++
            } else {
                cur.add(BaseRow(BaseRow.newId(), cleaned, now, now)); added++
            }
        }
        saveAll(ctx, table.id, cur)
        return added to updated
    }

    fun delete(ctx: Context, tableId: String, rowId: String) =
        saveAll(ctx, tableId, all(ctx, tableId).filter { it.id != rowId })
}
