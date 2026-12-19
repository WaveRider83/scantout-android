package com.ric.scantoutv5.wo

/**
 * Proposition de LIAISON entre une table utilisateur et une autre, à partir de leurs index réels.
 *
 * L'utilisateur ne devrait pas devoir deviner quelle table et quelle colonne vont ensemble : les
 * données le disent. Deux signaux sont combinés, dans cet ordre d'importance :
 *
 * 1. le RECOUVREMENT des valeurs — si 92 % des valeurs déjà saisies d'un champ existent dans
 *    l'index d'une autre table, cette table est la bonne, quel que soit le libellé ;
 * 2. le LIBELLÉ — « SN » d'un côté, « Serial No. » de l'autre : la même chose écrite autrement.
 *
 * Une proposition n'est jamais appliquée seule : elle est affichée avec son score et l'utilisateur
 * tranche. Fonctions pures, aucune dépendance Android, testables en JVM.
 */
object LinkSuggest {

    private val SYN: Map<String, Set<String>> = mapOf(
        "sn" to setOf("sn", "s n", "serial", "serial no", "serial number", "serie", "numero de serie", "n de serie", "num serie", "serialnumber"),
        "gtin" to setOf("gtin", "code produit", "code(s) produit", "ean", "ean13", "code barre", "codes produit gtin", "product code"),
        "modele" to setOf("modele", "model", "machine", "type machine", "designation", "appareil", "produit"),
        "ref" to setOf("reference", "reference(s)", "ref", "part number", "pn", "article"),
        "date" to setOf("date", "date fabrication", "install date", "date installation"),
        "client" to setOf("client", "nom", "nom du client", "raison sociale", "customer", "societe"),
        "ville" to setOf("ville", "commune", "city", "localite"),
        "cp" to setOf("code postal", "cp", "postal code", "zip"),
    )

    /** Normalise un libellé : minuscules, sans accent, ponctuation réduite à des espaces. */
    fun norm(s: String): String {
        val f = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return f.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    /** Familles de sens partagées par deux libellés (vide = aucun rapport connu). */
    private fun family(label: String): Set<String> {
        val n = norm(label)
        return SYN.filterValues { it.contains(n) }.keys
    }

    private fun sameLabel(a: String, b: String): Boolean {
        val (na, nb) = norm(a) to norm(b)
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        return family(a).intersect(family(b)).isNotEmpty()
    }

    /** Une valeur est comparable si elle est assez longue pour ne pas coïncider par hasard. */
    private fun usable(v: String): Boolean = v.trim().length >= 4

    private fun key(v: String): String = v.trim().uppercase()

    data class Candidate(
        val tableId: String,
        val tableLabel: String,
        val fieldId: String,
        val fieldLabel: String,
        /** Part des valeurs fournies retrouvées dans l'index de cette colonne (0..1). */
        val overlap: Double,
        /** Libellés de la même famille : « SN » ↔ « Serial No. ». */
        val byLabel: Boolean,
        /** Score combiné, le recouvrement des données primant sur le libellé. */
        val score: Double,
    ) {
        /** Phrase prête à afficher : « wo · Serial No. — 92 % des valeurs reconnues ». */
        fun reason(): String = when {
            overlap > 0 -> "${(overlap * 100).toInt()} % des valeurs reconnues"
            byLabel -> "même sens que « $fieldLabel »"
            else -> "index proche"
        }
    }

    /**
     * Classe les colonnes des AUTRES tables qui pourraient recevoir ce champ.
     *
     * @param field libellé du champ à lier
     * @param values valeurs déjà saisies pour ce champ (échantillon suffisant : 200 max)
     * @param index colonne d'index par table : (table, colonne, libellé, valeurs distinctes)
     * @param excludeTableId la table du champ lui-même, jamais candidate
     */
    fun rank(
        field: String,
        values: List<String>,
        index: List<Index>,
        excludeTableId: String?,
        limit: Int = 3,
    ): List<Candidate> {
        val ech = values.filter { usable(it) }.map { key(it) }.distinct().take(200).toSet()
        return index.asSequence()
            .filter { it.tableId != excludeTableId }
            .map { ix ->
                val refs = ix.values.map { key(it) }.filter { usable(it) }.toSet()
                val overlap = if (ech.isEmpty() || refs.isEmpty()) 0.0
                else ech.count { it in refs }.toDouble() / ech.size
                val byLabel = sameLabel(field, ix.fieldLabel)
                Candidate(
                    tableId = ix.tableId,
                    tableLabel = ix.tableLabel,
                    fieldId = ix.fieldId,
                    fieldLabel = ix.fieldLabel,
                    overlap = overlap,
                    byLabel = byLabel,
                    // Les données pèsent trois fois plus lourd qu'un libellé : un seul libellé
                    // trompeur ne doit pas suffire à faire passer une table devant une autre dont
                    // les valeurs correspondent réellement.
                    score = overlap * 3.0 + if (byLabel) 1.0 else 0.0,
                )
            }
            .filter { it.score > 0.0 }
            .sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.fieldLabel })
            .take(limit)
            .toList()
    }

    /** Colonne d'index d'une table : ce que la proposition compare. */
    data class Index(
        val tableId: String,
        val tableLabel: String,
        val fieldId: String,
        val fieldLabel: String,
        val values: List<String>,
    )
}
