package com.ric.scantoutv5.wo

import org.json.JSONObject

/**
 * Variables prédéfinies calculées : champs de base dont la valeur est dérivée
 * des autres champs de la même ligne (jamais stockée, toujours recalculée).
 * Registre extensible — ajouter un `kind` ici + son libellé, rien d'autre à toucher.
 *
 * Spec JSON portée par FieldDef.computed, ex. :
 *   {"kind":"address_full","addr":"<idChampAdresse>","cp":"<idChampCP>","ville":"<idChampVille>"}
 *
 * La TVA en ligne reste un mécanisme à part (FieldType.VAT + lookup + resolveVatLookups) :
 * elle écrit dans la base (mémorisée) car elle dépend du réseau.
 */
object ComputedFields {
    const val ADDRESS_FULL = "address_full"

    /** kind -> libellé affiché dans le sélecteur de type. */
    val KIND_LABELS: Map<String, String> = mapOf(
        ADDRESS_FULL to "Adresse complète (adresse + CP + ville)",
    )

    /** Libellé d'un champ calculé (pour l'UI). */
    fun describe(specJson: String?): String {
        val spec = specJson?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return "Calculé"
        val kind = spec.optString("kind")
        return KIND_LABELS[kind] ?: "Calculé ($kind)"
    }

    fun specAddressFull(addrId: String, cpId: String, villeId: String): String =
        JSONObject().put("kind", ADDRESS_FULL).put("addr", addrId).put("cp", cpId).put("ville", villeId).toString()

    /** Valeur calculée d'un champ COMPUTED à partir des valeurs brutes de la ligne. */
    fun compute(field: FieldDef, values: Map<String, String>): String {
        val spec = field.computed?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return ""
        return when (spec.optString("kind")) {
            ADDRESS_FULL -> {
                val a = values[spec.optString("addr")].orEmpty().trim()
                val cp = values[spec.optString("cp")].orEmpty().trim()
                val ville = values[spec.optString("ville")].orEmpty().trim()
                val line2 = listOf(cp, ville).filter { it.isNotBlank() }.joinToString(" ")
                listOf(a, line2).filter { it.isNotBlank() }.joinToString(", ")
            }
            else -> ""
        }
    }

    /** Valeurs de la ligne augmentées des champs calculés (pour affichage, modèles, baseVals). */
    fun effectiveValues(table: TableDef, values: Map<String, String>): Map<String, String> {
        val computed = table.fields.filter { it.type == FieldType.COMPUTED }
        if (computed.isEmpty()) return values
        val out = LinkedHashMap(values)
        for (f in computed) compute(f, values).takeIf { it.isNotBlank() }?.let { out[f.id] = it }
        return out
    }
}
