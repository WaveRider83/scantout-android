package com.ric.scantoutv5.wo

/**
 * Cibles d'import autorisées : une table **système** (« Système ») ou **automatique**
 * (« Captures OCR », régénérée par l'app) n'est jamais une cible d'import.
 *
 * Isolé de Compose pour être testable en JVM : un import ne doit jamais pouvoir écrire
 * dans la table système, et une préférence `import_default_table_id` pointant sur une
 * table système ou disparue doit être traitée comme absente (l'utilisateur choisit).
 */
object ImportTargets {

    /** Vrai si la table peut recevoir des lignes importées. */
    fun isTarget(t: TableDef): Boolean = !t.system && !t.auto

    /** Tables libres d'un schéma, dans l'ordre du schéma (seules cibles d'import proposées). */
    fun of(tables: List<TableDef>): List<TableDef> = tables.filter { isTarget(it) }

    /**
     * Table cible désignée par l'identifiant mémorisé, ou null si elle est absente,
     * système, automatique — auquel cas aucun défaut n'est appliqué : l'utilisateur choisit.
     */
    fun resolve(tables: List<TableDef>, savedId: String?): TableDef? =
        savedId?.let { id -> of(tables).firstOrNull { it.id == id } }

    /** Identifiant de la cible mémorisée, ou null s'il ne désigne pas une table libre existante. */
    fun resolveId(tables: List<TableDef>, savedId: String?): String? = resolve(tables, savedId)?.id

    /** Explication affichée quand aucune table cible n'est sélectionnée. */
    const val NO_TARGET_HINT =
        "Aucune table cible choisie : les tables système et automatiques ne reçoivent jamais d'import. " +
            "Choisis une table libre, ou crées-en une (＋ Table)."
}
