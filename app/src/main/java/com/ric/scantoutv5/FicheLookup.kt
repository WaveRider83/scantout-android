package com.ric.scantoutv5

import com.ric.scantoutv5.wo.BaseRow

/**
 * Recherche d'un enregistrement de la base par un champ lié au modèle de fiche capture
 * (SN par défaut, Customer, GTIN, Model(MES)…). Pur et testable en JVM.
 */
object FicheLookup {

    /** Comparaison : casse, accents et espaces indifférents. */
    fun normalize(s: String): String = Texte.fold(s)

    /**
     * Première ligne dont la colonne [source] vaut [value] (comparaison normalisée).
     * Renvoie null si la valeur est vide, la colonne absente ou aucune ligne ne correspond.
     */
    fun find(rows: List<BaseRow>, source: String, value: String): BaseRow? {
        val v = normalize(value)
        if (v.isEmpty() || source.isBlank()) return null
        return rows.firstOrNull { r -> normalize(r.values[source].orEmpty()) == v }
    }
}
