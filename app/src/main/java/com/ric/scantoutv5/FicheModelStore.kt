package com.ric.scantoutv5

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Modèles de fiche : la liste des champs affichés sur la fiche d'un GROUPE et sur celle d'une
 * CAPTURE.
 *
 * Principes :
 *  - un modèle est réutilisable par plusieurs machines (il n'appartient pas à un groupe) ;
 *  - deux modèles sont fournis de base et ne peuvent pas être supprimés : « Fiche groupe » et
 *    « Fiche capture ». Ils sont éditables comme n'importe quel modèle ;
 *  - on ajoute un champ à tout moment au modèle actif, en le choisissant parmi les champs
 *    existants (sources de la base ou champs personnalisés) — jamais en tapant un nom libre, qui
 *    ne serait relié à rien ;
 *  - un champ est soit une NOTE saisie à la main, soit une valeur ALLÉE CHERCHER dans la base.
 *
 * Objet pur côté logique (fichier JSON), testable en JVM.
 */
object FicheModelStore {

    const val FILE_NAME = "fiche_models.json"

    /** Nature d'un champ : note libre, valeur lue dans la base via [source], ou champ libre saisi. */
    const val KIND_NOTE = "note"
    const val KIND_BASE = "base"

    /**
     * Champ LIBRE : l'utilisateur invente l'intitulé, et la valeur se tape sur la fiche du groupe.
     * La valeur n'appartient pas au modèle (elle change d'une machine à l'autre) : elle est
     * stockée par groupe dans [FicheFreeValues].
     */
    const val KIND_FREE = "libre"

    /**
     * [table] vide = champ de la table par défaut (celle des machines). Renseigné, le champ vient
     * d'une AUTRE table de la base : on le retrouve par le SN de la fiche.
     */
    data class Field(
        val source: String,
        val label: String,
        val kind: String,
        val table: String? = null,
    )

    data class Model(
        val id: String,
        val name: String,
        val kind: String,           // KIND_GROUP / KIND_CAPTURE
        val fields: List<Field>,
        val builtin: Boolean = false,
        /**
         * Champ principal (index) du modèle : celui qui identifie la machine. Il est mis en
         * évidence sur la fiche, et signalé trouvé ou non dans la base. « sn » par défaut.
         */
        val primary: String = "sn",
        /**
         * Format de sortie du modèle : fiche libre de l'app, document Word, ou classeur Excel.
         * Un même modèle de champs sert aux trois ; seul le rendu diffère.
         */
        val format: String = FORMAT_LIBRE,
        /**
         * Où enregistrer un numéro lu dans le groupe qui n'est PAS celui de la machine (une
         * sonde, un accessoire…). Rien n'est supposé du nom des tables : c'est ici, et nulle part
         * dans le code, que l'utilisateur désigne la table d'accueil et le champ qui portera le
         * numéro. Absent = l'app ne propose aucun enregistrement et n'écrit rien.
         */
        val sub: SubRule? = null,
    )

    /**
     * Règle d'accueil d'un sous-numéro (sonde, accessoire…), entièrement pilotée par les données :
     * `fill` associe un CHAMP de la table à ce qui l'alimente. Aucun libellé de champ n'est écrit
     * dans le code ; une entrée absente veut dire « laisser vide ».
     *
     * Sources possibles ([SOURCES]) : le GTIN de l'étiquette, son numéro de série, la référence,
     * la date, la machine du groupe, le modèle lu sur une capture voisine, le nom du technicien.
     */
    data class SubRule(
        val tableId: String,
        val fill: Map<String, String> = emptyMap(),
    ) {
        /** Champ qui identifie le sous-élément : GTIN de l'étiquette, à défaut son propre numéro. */
        val idField: String
            get() = fieldOf(SRC_GTIN) ?: fieldOf(SRC_SN) ?: ""

        /** Champ qui reçoit le SN de la machine du groupe (le lien vers `wo`/`ib`). */
        val machineField: String
            get() = fill.entries.firstOrNull { it.value == SRC_MACHINE }?.key ?: ""

        /** Champ d'une source donnée, ou null si elle n'est pas branchée. */
        fun fieldOf(source: String): String? =
            fill.entries.firstOrNull { it.value == source }?.key
    }

    const val FORMAT_LIBRE = "libre"
    const val FORMAT_DOCX = "docx"
    const val FORMAT_XLSX = "xlsx"

    // ---- Ce qui peut alimenter un champ de la table d'accueil -------------------------------
    // Ces clés sont STABLES : elles sont écrites dans fiche_models.json. Les libellés ne servent
    // qu'à l'affichage, dans l'ordre où ils sont proposés.
    const val SRC_GTIN = "gtin"          // 01 + 14 chiffres du QR, clé de contrôle vérifiée
    const val SRC_SN = "sn"              // 21 + numéro : le numéro de série de la sonde elle-même
    const val SRC_MACHINE = "machine"    // SN de la machine du groupe (lien vers wo/ib)
    const val SRC_REF = "ref"            // référence gravée : XXXX-0000000/YY
    const val SRC_DATE = "date"          // date de fabrication de l'étiquette, en jj/mm/aaaa
    const val SRC_MODEL = "model"        // modèle lu sur une capture voisine, jamais deviné
    const val SRC_TECH = "tech"          // nom du technicien, pris dans le profil de l'app

    /** Les sources proposées à l'utilisateur, dans l'ordre : clé → libellé. */
    val SOURCES: List<Pair<String, String>> = listOf(
        SRC_GTIN to "GTIN de l'étiquette",
        SRC_SN to "N° de série de l'étiquette",
        SRC_MACHINE to "SN de la machine du groupe",
        SRC_REF to "Référence de l'étiquette",
        SRC_DATE to "Date de l'étiquette",
        SRC_MODEL to "Modèle (capture voisine)",
        SRC_TECH to "Nom du technicien (profil)",
    )

    fun sourceLabel(key: String): String = SOURCES.firstOrNull { it.first == key }?.second ?: key

    /** Ancienne forme (`{id, machine, ref, date, model}`) : relue comme un `fill`. */
    private fun legacyFill(s: JSONObject): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        fun take(jsonKey: String, source: String) {
            val v = s.optString(jsonKey)
            if (v.isNotBlank()) m[v] = source
        }
        take("id", SRC_GTIN); take("machine", SRC_MACHINE); take("ref", SRC_REF)
        take("date", SRC_DATE); take("model", SRC_MODEL)
        return m
    }

    /** Page HTML autonome : les champs du modèle, remplis depuis la base. */
    const val FORMAT_HTML = "html"

    /** Texte brut « CHAMP : valeur », destiné à être relu par un OCR / collé tel quel. */
    const val FORMAT_OCR = "ocr"

    val FORMATS = listOf(FORMAT_LIBRE, FORMAT_DOCX, FORMAT_XLSX, FORMAT_HTML, FORMAT_OCR)

    const val KIND_GROUP = "groupe"
    const val KIND_CAPTURE = "capture"

    const val DEFAULT_GROUP_ID = "default-groupe"
    const val DEFAULT_CAPTURE_ID = "default-capture"

    /** Modèles fournis d'origine : présents tant qu'on ne les a pas supprimés (impossible). */
    fun defaults(): List<Model> = listOf(
        Model(
            DEFAULT_GROUP_ID, "Fiche groupe", KIND_GROUP,
            listOf(
                Field("sn", "SN / N° de série", KIND_BASE),
                Field("modele", "Modèle", KIND_BASE),
                Field("client_nom", "Client", KIND_BASE),
            ),
            builtin = true,
        ),
        Model(
            DEFAULT_CAPTURE_ID, "Fiche capture", KIND_CAPTURE,
            listOf(
                Field("sn", "SN / N° de série", KIND_BASE),
                Field("note", "Note", KIND_NOTE),
            ),
            builtin = true,
        ),
    )

    fun load(f: File): MutableMap<String, Model> {
        val stored = LinkedHashMap<String, Model>()
        if (f.exists()) {
            try {
                val o = JSONObject(f.readText())
                o.keys().forEach { id ->
                    val m = o.getJSONObject(id)
                    val arr = m.optJSONArray("fields") ?: JSONArray()
                    val fields = (0 until arr.length()).map { i ->
                        val fo = arr.getJSONObject(i)
                        Field(
                            fo.optString("source"),
                            fo.optString("label"),
                            fo.optString("kind", KIND_BASE),
                            fo.optString("table").ifBlank { null },
                        )
                    }
                    stored[id] = Model(
                        id,
                        m.optString("name", id),
                        m.optString("kind", KIND_GROUP),
                        fields,
                        primary = m.optString("primary", "sn"),
                        format = m.optString("format", FORMAT_LIBRE),
                        sub = m.optJSONObject("sub")?.let { s ->
                            val fill = s.optJSONObject("fill")?.let { o ->
                                o.keys().asSequence().associateWith { k -> o.optString(k) }
                                    .filterValues { v -> SOURCES.any { it.first == v } }
                            } ?: legacyFill(s)
                            SubRule(s.optString("table"), fill)
                        }?.takeIf { it.tableId.isNotBlank() && it.idField.isNotBlank() && it.machineField.isNotBlank() },
                    )
                }
            } catch (_: Exception) {
            }
        }
        // Les deux modèles de base existent toujours, même si le fichier est absent ou corrompu.
        defaults().forEach { d -> if (d.id !in stored) stored[d.id] = d }
        stored.values.forEach { if (it.id in setOf(DEFAULT_GROUP_ID, DEFAULT_CAPTURE_ID)) {
            val d = defaults().first { x -> x.id == it.id }
            stored[it.id] = it.copy(builtin = true, kind = d.kind)
        } }
        return stored
    }

    fun save(f: File, models: Collection<Model>) {
        val o = JSONObject()
        models.forEach { m ->
            val arr = JSONArray()
            m.fields.forEach { fl ->
                arr.put(
                    JSONObject().put("source", fl.source).put("label", fl.label)
                        .put("kind", fl.kind).put("table", fl.table ?: ""),
                )
            }
            o.put(
                m.id,
                JSONObject().put("name", m.name).put("kind", m.kind)
                    .put("fields", arr).put("primary", m.primary)
                    .put("format", m.format).apply {
                        // Règle d'accueil des sous-numéros : écrite seulement si elle existe.
                        m.sub?.let { s ->
                            put("sub", JSONObject().put("table", s.tableId).put("fill", JSONObject().apply {
                                s.fill.forEach { (champ, source) -> put(champ, source) }
                            }))
                        }
                    },
            )
        }
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(f)) { f.writeText(o.toString()); tmp.delete() }
    }

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun list(context: Context, kind: String? = null): List<Model> =
        load(file(context)).values
            .filter { kind == null || it.kind == kind }
            .sortedWith(compareBy({ !it.builtin }, { it.name.lowercase() }))

    fun byId(context: Context, id: String): Model? = load(file(context))[id]

    /** Crée un modèle réutilisable, vide au départ. */
    fun create(context: Context, name: String, kind: String): Model {
        val m = load(file(context))
        val id = "m" + System.currentTimeMillis().toString(36)
        val model = Model(id, name.ifBlank { "Modèle" }, kind, emptyList())
        m[id] = model
        save(file(context), m.values)
        return model
    }

    /**
     * Ajoute un champ au modèle ACTIF. Le champ doit désigner une source existante (clé de la
     * base, champ personnalisé) ou être une note : on n'ajoute pas un champ qui ne serait relié à
     * rien. Renvoie false si le champ est déjà présent ou si la source est inconnue.
     */
    fun addField(
        context: Context,
        modelId: String,
        field: Field,
        knownSources: Set<String>,
    ): Boolean {
        val m = load(file(context))
        val model = m[modelId] ?: return false
        if (field.kind == KIND_BASE && field.source !in knownSources) return false
        if (field.kind == KIND_NOTE && field.source.isBlank()) return false
        if (field.kind == KIND_FREE && field.label.isBlank()) return false
        if (model.fields.any { it.source == field.source && it.kind == field.kind && it.table == field.table }) return false
        m[modelId] = model.copy(fields = model.fields + field)
        save(file(context), m.values)
        return true
    }

    /** Règle d'accueil des sous-numéros : `null` pour n'en proposer aucune. */
    fun setSubRule(context: Context, modelId: String, rule: SubRule?): Boolean {
        val m = load(file(context))
        val model = m[modelId] ?: return false
        m[modelId] = model.copy(sub = rule?.takeIf { it.tableId.isNotBlank() })
        save(file(context), m.values)
        return true
    }

    fun removeField(context: Context, modelId: String, source: String, kind: String): Boolean {
        val m = load(file(context))
        val model = m[modelId] ?: return false
        val next = model.fields.filterNot { it.source == source && it.kind == kind }
        if (next.size == model.fields.size) return false
        m[modelId] = model.copy(fields = next)
        save(file(context), m.values)
        return true
    }

    fun setFieldLabel(context: Context, modelId: String, source: String, kind: String, label: String): Boolean {
        val m = load(file(context))
        val model = m[modelId] ?: return false
        var hit = false
        val next = model.fields.map {
            if (it.source == source && it.kind == kind) { hit = true; it.copy(label = label) } else it
        }
        if (!hit) return false
        m[modelId] = model.copy(fields = next)
        save(file(context), m.values)
        return true
    }

    /** Désigne le champ principal (index) du modèle : c'est lui qui identifie la machine. */
    fun setPrimary(context: Context, modelId: String, source: String): Boolean {
        val m = load(file(context))
        val model = m[modelId] ?: return false
        if (model.fields.none { it.source == source }) return false
        m[modelId] = model.copy(primary = source)
        save(file(context), m.values)
        return true
    }

    /**
     * Déplace un champ dans l'ordre du modèle — c'est ce que fait le glisser-déposer. L'ordre est
     * mémorisé : il fixe l'ordre d'affichage de la fiche ET l'ordre des colonnes en sortie
     * Word/Excel.
     */
    fun moveField(context: Context, modelId: String, from: Int, to: Int): Boolean {
        val m = load(file(context))
        val model = m[modelId] ?: return false
        if (from !in model.fields.indices || to !in model.fields.indices || from == to) return false
        val list = model.fields.toMutableList()
        val item = list.removeAt(from)
        list.add(to, item)
        m[modelId] = model.copy(fields = list)
        save(file(context), m.values)
        return true
    }

    fun setFormat(context: Context, modelId: String, format: String): Boolean {
        if (format !in FORMATS) return false
        val m = load(file(context))
        val model = m[modelId] ?: return false
        m[modelId] = model.copy(format = format)
        save(file(context), m.values)
        return true
    }

    fun rename(context: Context, modelId: String, name: String): Boolean {
        val m = load(file(context))
        val model = m[modelId] ?: return false
        m[modelId] = model.copy(name = name.ifBlank { model.name })
        save(file(context), m.values)
        return true
    }

    /** Supprime un modèle. Les deux modèles de base ne sont jamais supprimables. */
    fun delete(context: Context, modelId: String): Boolean {
        if (modelId == DEFAULT_GROUP_ID || modelId == DEFAULT_CAPTURE_ID) return false
        val m = load(file(context))
        if (m.remove(modelId) == null) return false
        save(file(context), m.values)
        return true
    }
}
