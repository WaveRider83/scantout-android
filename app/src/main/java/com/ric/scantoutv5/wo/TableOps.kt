package com.ric.scantoutv5.wo

/**
 * Résultat d'une opération de schéma. Aucune opération ne se contente plus de « ne rien faire
 * en silence » : un refus porte toujours un motif que l'UI affiche.
 */
sealed class SchemaOp<out T> {
    data class Ok<T>(val value: T) : SchemaOp<T>()
    data class Refused(val reason: String) : SchemaOp<Nothing>()

    val succeeded: Boolean get() = this is Ok
    /** Motif du refus, null si l'opération a réussi. */
    val refusal: String? get() = (this as? Refused)?.reason
    /** Valeur produite, null en cas de refus. */
    val valueOrNull: T? get() = (this as? Ok)?.value
}

/**
 * Garde-fous des opérations de schéma, sous forme de fonctions pures (testables en JVM).
 * Chaque fonction renvoie le motif d'un refus, ou null si l'opération est permise.
 */
object TableGuards {

    /** Table système (« Système ») : structure modifiable mais non supprimable. */
    fun deleteRefusal(t: TableDef?): String? = when {
        t == null -> "Table introuvable — rien n'a été supprimé."
        t.system -> "Table système « ${t.label} » — non supprimable : elle porte l'identité société/technicien des modèles."
        t.auto -> "Table automatique « ${t.label} » — gérée par l'app, non supprimable."
        else -> null
    }

    /** Champ visé par une suppression/édition : il doit exister dans la table. */
    fun fieldRefusal(t: TableDef?, fieldId: String): String? = when {
        t == null -> "Table introuvable — rien n'a été modifié."
        t.fields.none { it.id == fieldId } -> "Champ introuvable dans « ${t.label} » — rien n'a été modifié."
        else -> null
    }

    /** Création de champ : table existante et libellé non vide. */
    fun addFieldRefusal(t: TableDef?, label: String): String? = when {
        t == null -> "Table introuvable — le champ n'a pas été créé."
        label.isBlank() -> "Libellé vide — le champ n'a pas été créé."
        else -> null
    }

    /** Échec d'écriture du schéma (renommé en place impossible). */
    const val WRITE_FAILED = "Écriture impossible : base_schema.json n'a pas été modifié."
}
