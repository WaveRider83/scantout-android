package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONObject

/**
 * Variables prédéfinies calculées : champs de base dont la valeur est dérivée
 * d'autres données (jamais stockée, toujours recalculée).
 * Registre extensible — ajouter un `kind` ici + son libellé.
 *
 * Spec JSON portée par FieldDef.computed :
 *   {"kind":"address_full","addr":"<idAdresse>","cp":"<idCp>","ville":"<idVille>"}
 *   {"kind":"formula","pattern":"{<idAdresse>}, {<idCp>} {<idVille>}"}
 *
 * Formules : {champ} = même ligne · {ref.champ} = champ d'une ligne liée via le champ Référence « ref » ·
 *            {systeme.champ} = ligne par défaut de la table héritée « Système » — supprimée du produit
 *            (C11) : la syntaxe reste reconnue, mais la valeur vaut vide et aucune exception n'est levée.
 *
 * La TVA en ligne reste un mécanisme à part (FieldType.VAT + lookup + resolveVatLookups) :
 * elle écrit dans la base (mémorisée) car elle dépend du réseau.
 */
object ComputedFields {
    const val ADDRESS_FULL = "address_full"
    const val FORMULA = "formula"

    private val REF_ANY = Regex("""\{([A-Za-z0-9_]+)(?:\.([A-Za-z0-9_]+))?\}""")
    private val DOUBLE_COMMA = Regex(""",\s*,""")
    private val TRAILING_COMMA = Regex(""",\s*$""")
    private val LEADING_COMMA = Regex("""^\s*,""")
    private val MULTI_SPACE = Regex("""[ \t]{2,}""")

    /** kind -> libellé affiché dans le sélecteur de type. */
    val KIND_LABELS: Map<String, String> = mapOf(
        ADDRESS_FULL to "Adresse complète (adresse + CP + ville)",
        FORMULA to "Formule libre ({champ}, {ref.champ})",
    )

    /** Libellé d'un champ calculé (pour l'UI). */
    fun describe(specJson: String?): String {
        val spec = specJson?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return "Calculé"
        val kind = spec.optString("kind")
        return KIND_LABELS[kind] ?: "Calculé ($kind)"
    }

    fun specAddressFull(addrId: String, cpId: String, villeId: String): String =
        JSONObject().put("kind", ADDRESS_FULL).put("addr", addrId).put("cp", cpId).put("ville", villeId).toString()

    fun specFormula(pattern: String): String =
        JSONObject().put("kind", FORMULA).put("pattern", pattern).toString()

    /** Références brutes d'une formule, ex. ["adr", "systeme.tva", "client.adresse"]. */
    fun formulaRefs(pattern: String): List<String> =
        REF_ANY.findAll(pattern).map { m -> m.groupValues[1] + (m.groupValues[2].takeIf { it.isNotBlank() }?.let { ".$it" } ?: "") }.toList()

    /** Erreurs de référence d'une formule (vide = OK). */
    fun formulaIssues(ctx: Context, table: TableDef, pattern: String): List<String> =
        formulaIssues(table, pattern) { BaseSchema.table(ctx, it) }

    /**
     * Variante pure (testable en JVM) : [tableById] résout une table du schéma par son id
     * (null = table absente). Une formule `{systeme.champ}` sur un schéma sans table système
     * est signalée clairement (valeur vide), jamais une exception.
     */
    internal fun formulaIssues(table: TableDef, pattern: String, tableById: (String) -> TableDef?): List<String> {
        if (pattern.isBlank()) return listOf("Formule vide")
        val issues = mutableListOf<String>()
        REF_ANY.findAll(pattern).forEach { m ->
            val head = m.groupValues[1]
            val second = m.groupValues[2].takeIf { it.isNotBlank() }
            if (second == null) {
                if (table.fields.none { it.id == head }) issues += "Champ inconnu : {$head}"
                return@forEach
            }
            if (head == "systeme") {
                val sys = tableById(BaseSchema.LEGACY_SYSTEM_TABLE_ID)
                if (sys == null) issues += "« {systeme.$second} » : la table Système n'existe plus — la valeur restera vide"
                else if (sys.fields.none { it.id == second }) issues += "« systeme.$second » : champ inexistant dans Système"
                return@forEach
            }
            val ref = table.fields.firstOrNull { it.id == head }
            when {
                ref == null -> issues += "Champ inconnu : {$head.$second}"
                ref.type != FieldType.REFERENCE -> issues += "« $head » n'est pas un champ Référence"
                else -> {
                    val tgt = ref.refTable?.let { tableById(it) }
                    if (tgt == null) issues += "Table cible de « $head » introuvable"
                    else if (tgt.fields.none { it.id == second }) issues += "« $head.$second » : champ inexistant dans « ${tgt.label} »"
                }
            }
        }
        return issues.distinct()
    }

    /** Nettoie le résultat d'une formule : « Rue X, , Paris » -> « Rue X, Paris ». */
    internal fun tidyFormulaResult(raw: String): String {
        var s = raw
        var prev: String
        do {
            prev = s
            s = DOUBLE_COMMA.replace(s, ",")
            s = TRAILING_COMMA.replace(s, "")
            s = LEADING_COMMA.replace(s, "")
        } while (s != prev)
        s = MULTI_SPACE.replace(s, " ")
        return s.trim().trim(',', ';', '-', '–', ' ')
    }

    private fun systemeDefaultRow(ctx: Context): Pair<TableDef, BaseRow>? {
        val t = BaseSchema.table(ctx, BaseSchema.LEGACY_SYSTEM_TABLE_ID) ?: return null
        val row = BaseTable.all(ctx, t.id).firstOrNull() ?: return null
        return t to row
    }

    /**
     * Applique une formule à des références déjà résolues : [resolve] reçoit chaque clé
     * (« champ », « ref.champ », « systeme.champ ») et rend sa valeur. Une clé non résolue
     * (table héritée absente, ligne supprimée…) rend "" : le champ calculé reste vide, sans
     * exception. Pure, testable en JVM.
     */
    internal fun applyFormula(pattern: String, resolve: (String) -> String): String {
        if (pattern.isBlank()) return ""
        val replaced = REF_ANY.replace(pattern) { m ->
            val key = m.groupValues[1] + (m.groupValues[2].takeIf { it.isNotBlank() }?.let { ".$it" } ?: "")
            resolve(key).trim()
        }
        return tidyFormulaResult(replaced)
    }

    /** Libellé d'affichage d'une ligne référencée (clé, sinon premier champ renseigné). */
    fun refDisplay(ctx: Context, field: FieldDef, rowId: String, depth: Int = 0): String {
        if (rowId.isBlank()) return ""
        val target = field.refTable?.let { BaseSchema.table(ctx, it) } ?: return rowId
        val row = BaseTable.all(ctx, target.id).firstOrNull { it.id == rowId } ?: return "(supprimé)"
        val eff = effectiveValues(target, row.values, ctx, depth + 1)
        val keyField = target.fields.firstOrNull { it.key } ?: target.fields.firstOrNull()
        val label = keyField?.let { eff[it.id] }?.takeIf { it.isNotBlank() }
            ?: target.fields.firstNotNullOfOrNull { eff[it.id]?.takeIf { v -> v.isNotBlank() } }
        return label ?: row.id.take(6)
    }

    private fun resolveRef(rawKey: String, values: Map<String, String>, ctx: Context?, table: TableDef?, depth: Int): String {
        // rawKey = "champ" ou "systeme.champ" ou "ref.champ"
        val dot = rawKey.indexOf('.')
        if (dot < 0) {
            if (ctx != null && table != null) {
                val f = table.fields.firstOrNull { it.id == rawKey }
                if (f?.type == FieldType.REFERENCE) return refDisplay(ctx, f, values[rawKey].orEmpty(), depth)
            }
            return values[rawKey].orEmpty()
        }
        val head = rawKey.substring(0, dot)
        val second = rawKey.substring(dot + 1)
        if (ctx == null || table == null || depth >= 3) return ""
        val target: TableDef
        val rowId: String?
        if (head == "systeme") {
            val pair = systemeDefaultRow(ctx) ?: return ""
            target = pair.first; rowId = pair.second.id
        } else {
            val refField = table.fields.firstOrNull { it.id == head && it.type == FieldType.REFERENCE } ?: return ""
            target = refField.refTable?.let { BaseSchema.table(ctx, it) } ?: return ""
            rowId = values[refField.id]
        }
        if (rowId.isNullOrBlank()) return ""
        val row = BaseTable.all(ctx, target.id).firstOrNull { it.id == rowId } ?: return ""
        return effectiveValues(target, row.values, ctx, depth + 1)[second].orEmpty()
    }

    /** Valeur calculée d'un champ COMPUTED. values = valeurs brutes de la ligne. */
    fun compute(field: FieldDef, values: Map<String, String>, ctx: Context? = null, table: TableDef? = null, depth: Int = 0): String {
        val spec = field.computed?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return ""
        return when (spec.optString("kind")) {
            ADDRESS_FULL -> {
                val a = values[spec.optString("addr")].orEmpty().trim()
                val cp = values[spec.optString("cp")].orEmpty().trim()
                val ville = values[spec.optString("ville")].orEmpty().trim()
                val line2 = listOf(cp, ville).filter { it.isNotBlank() }.joinToString(" ")
                listOf(a, line2).filter { it.isNotBlank() }.joinToString(", ")
            }
            FORMULA -> applyFormula(spec.optString("pattern")) { key -> resolveRef(key, values, ctx, table, depth) }
            else -> ""
        }
    }

    /**
     * Valeurs de la ligne pour affichage / modèles / baseVals.
     * - Les champs Référence sont rendus lisibles (libellé de la ligne liée).
     * - Les champs calculés sont recalculés (profondeur max 3, anti-boucles).
     */
    fun effectiveValues(table: TableDef, values: Map<String, String>, ctx: Context? = null, depth: Int = 0): Map<String, String> {
        val out = LinkedHashMap(values)
        if (ctx != null) {
            for (f in table.fields.filter { it.type == FieldType.REFERENCE }) {
                val id = values[f.id]?.takeIf { it.isNotBlank() } ?: continue
                out[f.id] = refDisplay(ctx, f, id, depth)
            }
        }
        if (depth >= 3) return out
        for (f in table.fields.filter { it.type == FieldType.COMPUTED }) {
            compute(f, values, ctx, table, depth).takeIf { it.isNotBlank() }?.let { out[f.id] = it }
        }
        return out
    }
}
