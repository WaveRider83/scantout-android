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
    /** Provenance si la table a été importée depuis un fichier (SAF ou lien de partage). Null = table libre. */
    val source: TableSource? = null,
    /** Lecture seule : aucune saisie utilisateur (l'import/rechargement reste permis). */
    val readOnly: Boolean = false,
    /**
     * Réglages de synchro si la table est liée à un classeur (C2). Null = pas de synchro.
     * Ne recopie jamais la provenance ([source]) : le journal de synchro vit dans
     * `base_sync_<id>.json` (cf. [SyncStore]).
     */
    val sync: SyncSettings? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("label", label).put("createdAt", createdAt).put("auto", auto).put("manualRows", manualRows)
        .apply {
            // N'écrire que ce qui existe : un schéma hérité garde exactement le même JSON à l'ouverture.
            source?.let { put("source", it.toJson()) }
            if (readOnly) put("readOnly", true)
            sync?.let { put("sync", it.toJson()) }
        }
        .put("fields", JSONArray().also { a -> fields.forEach { a.put(it.toJson()) } })
    companion object {
        fun fromJson(o: JSONObject): TableDef {
            val fs = o.optJSONArray("fields")
            val fields = if (fs == null) emptyList() else (0 until fs.length()).map { FieldDef.fromJson(fs.getJSONObject(it)) }
            return TableDef(
                o.getString("id"), o.getString("label"), fields, o.optLong("createdAt", 0L),
                o.optBoolean("auto", false), o.optBoolean("manualRows", false),
                o.optJSONObject("source")?.let { TableSource.fromJson(it) },
                o.optBoolean("readOnly", false),
                o.optJSONObject("sync")?.let { SyncSettings.fromJson(it) },
            )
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
        if (!f.exists()) return seed(ctx)
        val list = runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { TableDef.fromJson(arr.getJSONObject(it)) }
        }.getOrElse { e ->
            // Ne JAMAIS réamorcer : un fichier corrompu garderait ses ids d'origine ;
            // réamorcer casserait silencieusement toutes les liaisons base:<table>:<champ>.
            android.util.Log.e("BaseSchema", "base_schema.json illisible — base laissée vide, fichier conservé", e)
            return emptyList()
        }
        return migrateLegacySystemTable(ctx, list)
    }

    /** Identifiant de la table héritée « Système » (« Scantout ») : supprimée du produit (C11), jamais recréée. */
    const val LEGACY_SYSTEM_TABLE_ID = "t_scantout"

    /**
     * C11 — la table « Système » n'est plus créée : plus aucune recréation à aucun chargement.
     * Fonction pure (testable en JVM) : retire la table héritée d'un schéma, dans l'ordre, et
     * laisse tout le reste intact. Idempotente : un schéma déjà nettoyé est rendu tel quel.
     */
    internal fun dropLegacySystemTable(tables: List<TableDef>): List<TableDef> =
        if (tables.none { it.id == LEGACY_SYSTEM_TABLE_ID }) tables
        else tables.filterNot { it.id == LEGACY_SYSTEM_TABLE_ID }

    /**
     * Migration idempotente jouée à chaque lecture du schéma : si une installation héritée porte
     * encore « Système », elle est retirée du schéma, ses données sont **archivées** dans
     * `files/_removed/` (jamais effacées sans trace) et les références qui la visaient sont
     * nettoyées. Si elle est absente, rien n'est lu ni écrit.
     */
    private fun migrateLegacySystemTable(ctx: Context, tables: List<TableDef>): List<TableDef> {
        val kept = dropLegacySystemTable(tables)
        if (kept.size == tables.size) return tables
        if (!saveAll(ctx, kept)) {
            android.util.Log.e("BaseSchema", "migration « Système » : schéma non écrit — table laissée en place")
            return tables
        }
        archiveLegacySystemData(ctx)
        val prefs = ctx.getSharedPreferences("wo_prefs", Context.MODE_PRIVATE)
        if (prefs.getString("import_default_table_id", null) == LEGACY_SYSTEM_TABLE_ID) {
            prefs.edit().remove("import_default_table_id").apply()
        }
        runCatching { ImportProfiles2.removeForTable(ctx, LEGACY_SYSTEM_TABLE_ID) }
        android.util.Log.i("BaseSchema", "migration C11 : table « Système » retirée du schéma, données archivées")
        return kept
    }

    /** Nom d'archive d'un fichier de données hérité : `base_data_t_scantout.json` → `base_data_t_scantout_<horodatage>.json`. */
    internal fun removedDataArchiveName(fileName: String, stamp: String): String {
        val bak = if (fileName.endsWith(".bak")) ".bak" else ""
        val main = fileName.removeSuffix(".bak")
        val base = main.substringBeforeLast('.')
        return base + "_" + stamp + main.removePrefix(base) + bak
    }

    /** Déplace (sans le supprimer) le fichier de données de la table héritée dans `files/_removed/`. */
    private fun archiveLegacySystemData(ctx: Context) {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        archiveLegacyData(ctx.filesDir, stamp)
    }

    /**
     * Cœur de l'archivage, sur un répertoire de fichiers (testable en JVM) : chaque fichier de
     * données de la table héritée encore présent est **renommé** dans `_removed/` avec un
     * horodatage. Aucun fichier n'est supprimé ; ré-appelé, il ne fait rien.
     */
    internal fun archiveLegacyData(filesDir: File, stamp: String) {
        val dir = File(filesDir, "_removed")
        for (name in listOf("base_data_$LEGACY_SYSTEM_TABLE_ID.json", "base_data_$LEGACY_SYSTEM_TABLE_ID.json.bak")) {
            val src = File(filesDir, name)
            if (!src.exists()) continue
            val archived = runCatching {
                if (!dir.exists() && !dir.mkdirs()) return@runCatching false
                val dst = File(dir, removedDataArchiveName(name, stamp))
                src.renameTo(dst) || run { src.copyTo(dst, overwrite = true); src.delete() }
            }.getOrElse { e ->
                android.util.Log.e("BaseSchema", "archivage de $name impossible", e)
                false
            }
            if (!archived) android.util.Log.e("BaseSchema", "archivage de $name impossible — fichier laissé en place")
        }
    }

    /** Écriture atomique (temp + rename) avec .bak de l'ancienne version. @return false si rien n'a pu être écrit. */
    internal fun atomicWrite(target: File, content: String): Boolean {
        runCatching { if (target.exists()) target.copyTo(File(target.parentFile, target.name + ".bak"), overwrite = true) }
        val tmp = File(target.parentFile, target.name + ".tmp")
        val wroteTmp = runCatching { tmp.writeText(content) }.isSuccess
        if (!wroteTmp) {
            android.util.Log.e("BaseSchema", "atomicWrite: échec écriture temporaire $target")
            return false
        }
        val renamed = runCatching { tmp.renameTo(target) }.getOrDefault(false)
        if (renamed) return true
        // renameTo peut échouer silencieusement selon le stockage : copie + suppression en secours
        val copied = runCatching { tmp.copyTo(target, overwrite = true) }
            .onFailure { android.util.Log.e("BaseSchema", "atomicWrite: échec écriture $target", it) }
            .isSuccess
        runCatching { tmp.delete() }
        return copied
    }

    /** @return false si le schéma n'a pas pu être écrit (disque plein, stockage retiré…). */
    @Synchronized
    private fun saveAll(ctx: Context, tables: List<TableDef>): Boolean {
        val arr = JSONArray(); tables.forEach { arr.put(it.toJson()) }
        return atomicWrite(file(ctx), arr.toString())
    }

    /** Premier lancement : une table « Clients » amorcée à partir des anciennes colonnes. */
    private fun seed(ctx: Context): List<TableDef> = emptyList()  // aucune table amorcée : l'utilisateur crée les siennes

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

    /**
     * Suppression d'une table + sa table de données JSON.
     * Ne sort jamais en silence : le refus (table automatique/introuvable, écriture
     * impossible) est renvoyé avec son motif pour que l'UI l'affiche.
     */
    @Synchronized
    fun deleteTable(ctx: Context, id: String): SchemaOp<Unit> {
        val cur = all(ctx)
        val t = cur.firstOrNull { it.id == id }
        TableGuards.deleteRefusal(t)?.let { return SchemaOp.Refused(it) }
        if (!saveAll(ctx, cur.filter { it.id != id })) return SchemaOp.Refused(TableGuards.WRITE_FAILED)
        File(ctx.filesDir, "base_data_$id.json").delete()
        // Le journal/empreintes/verrou de la table liée meurt avec elle (C2) : aucune trace orpheline.
        runCatching { SyncStore.delete(ctx.filesDir, id) }
            .onFailure { android.util.Log.e("BaseSchema", "base_sync_$id.json non purgé") }
        // Nettoie les références restantes : table par défaut de l'import + profils d'import de la table
        val prefs = ctx.getSharedPreferences("wo_prefs", android.content.Context.MODE_PRIVATE)
        if (prefs.getString("import_default_table_id", null) == id) prefs.edit().remove("import_default_table_id").apply()
        runCatching { ImportProfiles2.removeForTable(ctx, id) }
        return SchemaOp.Ok(Unit)
    }

    /** Ajout d'un champ. Refus motivé si la table est introuvable, le libellé vide ou l'écriture impossible. */
    @Synchronized
    fun addField(ctx: Context, tableId: String, label: String, type: FieldType, key: Boolean = false, lookup: String? = null, computed: String? = null, refTable: String? = null): SchemaOp<FieldDef> {
        val cur = all(ctx)
        TableGuards.addFieldRefusal(cur.firstOrNull { it.id == tableId }, label)?.let { return SchemaOp.Refused(it) }
        val clean = label.trim()
        val f = FieldDef(FieldDef.newId(), clean, type, key, lookup, computed, if (type == FieldType.REFERENCE) refTable else null)
        val written = saveAll(ctx, cur.map { t ->
            if (t.id != tableId) t
            else t.copy(fields = (if (f.key) t.fields.map { it.copy(key = false) } else t.fields) + f)
        })
        if (!written) return SchemaOp.Refused(TableGuards.WRITE_FAILED)
        return SchemaOp.Ok(f)
    }

    /** Mise à jour d'un champ. Refus motivé si la table ou le champ ont disparu, ou si l'écriture échoue. */
    @Synchronized
    fun updateField(ctx: Context, tableId: String, fieldId: String, label: String? = null, type: FieldType? = null, key: Boolean? = null, lookup: String? = null, setLookup: Boolean = false, refTable: String? = null, setRefTable: Boolean = false): SchemaOp<Unit> {
        val cur = all(ctx)
        val t0 = cur.firstOrNull { it.id == tableId }
        TableGuards.fieldRefusal(t0, fieldId)?.let { return SchemaOp.Refused(it) }
        val written = saveAll(ctx, cur.map { t ->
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
        if (!written) return SchemaOp.Refused(TableGuards.WRITE_FAILED)
        return SchemaOp.Ok(Unit)
    }

    /** Suppression d'un champ. Refus motivé si la table ou le champ sont introuvables, ou si l'écriture échoue. */
    @Synchronized
    fun deleteField(ctx: Context, tableId: String, fieldId: String): SchemaOp<Unit> {
        val cur = all(ctx)
        TableGuards.fieldRefusal(cur.firstOrNull { it.id == tableId }, fieldId)?.let { return SchemaOp.Refused(it) }
        val written = saveAll(ctx, cur.map { t ->
            if (t.id == tableId) t.copy(fields = t.fields.filter { it.id != fieldId }) else t
        })
        if (!written) return SchemaOp.Refused(TableGuards.WRITE_FAILED)
        // les données conservent la clé orpheline dans row.values : ignorée à la lecture
        return SchemaOp.Ok(Unit)
    }

    /** Mémorise (ou efface si null) la provenance d'une table. N'écrit rien si la valeur est identique. */
    @Synchronized
    fun setSource(ctx: Context, tableId: String, source: TableSource?) {
        val cur = all(ctx)
        val target = cur.firstOrNull { it.id == tableId } ?: return
        if (target.source == source) return
        saveAll(ctx, cur.map { if (it.id == tableId) it.copy(source = source) else it })
    }

    /** Active/désactive la lecture seule d'une table. N'écrit rien si la valeur est identique. */
    @Synchronized
    fun setReadOnly(ctx: Context, tableId: String, readOnly: Boolean) {
        val cur = all(ctx)
        val target = cur.firstOrNull { it.id == tableId } ?: return
        if (target.readOnly == readOnly) return
        saveAll(ctx, cur.map { if (it.id == tableId) it.copy(readOnly = readOnly) else it })
    }

    /** Mémorise (ou efface si null) les réglages de synchro d'une table. N'écrit rien si la valeur est identique. */
    @Synchronized
    fun setSync(ctx: Context, tableId: String, sync: SyncSettings?) {
        val cur = all(ctx)
        val target = cur.firstOrNull { it.id == tableId } ?: return
        if (target.sync == sync) return
        saveAll(ctx, cur.map { if (it.id == tableId) it.copy(sync = sync) else it })
    }
}

/** Lignes d'une table : valeurs par id de champ. */
data class BaseRow(
    val id: String,
    val values: Map<String, String>,
    val createdAt: Long,
    val updatedAt: Long,
    /** Saisie locale sur une table liée à un fichier : la prochaine synchro l'écrasera (marqueur). */
    val localEdit: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("createdAt", createdAt).put("updatedAt", updatedAt)
        .put("values", JSONObject().also { o -> values.forEach { (k, v) -> o.put(k, v) } })
        .apply { if (localEdit) put("localEdit", true) }
    companion object {
        fun fromJson(o: JSONObject): BaseRow {
            val v = o.optJSONObject("values") ?: JSONObject()
            val values = v.keys().asSequence().associateWith { v.optString(it, "") }
            return BaseRow(o.getString("id"), values, o.optLong("createdAt", 0L), o.optLong("updatedAt", 0L), o.optBoolean("localEdit", false))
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
