package com.ric.scantoutv5.wo

import android.content.Context

/**
 * Purge des préférences qui désignent une table disparue.
 *
 * Une préférence comme `clients_table_id` ou `import_default_table_id` survit à la suppression de
 * sa table : l'app se souvient alors d'une table qui n'existe plus, et ressuscite un passé que
 * l'utilisateur a effacé. [BaseSchema.deleteTable] nettoie ce qu'il connaît ; ce module ratisse le
 * reste au démarrage, quel que soit le nom de la clé.
 *
 * Seuls les identifiants de table (`t_` + 8 hexadécimaux) sont examinés : une préférence qui porte
 * un nom, un identifiant de modèle (`tpl_…`) ou un UUID de profil n'est jamais touchée.
 */
object PrefsPurge {

    val TABLE_ID = Regex("""^t_[0-9a-f]{8}$""")

    /** Clés dont la valeur est un identifiant de table absent du schéma. Fonction pure, testable. */
    fun staleKeys(values: Map<String, String?>, liveTables: Set<String>): List<String> =
        values.entries
            .filter { (_, v) -> v != null && TABLE_ID.matches(v) && v !in liveTables }
            .map { it.key }

    /** Applique la purge. Ne lève jamais : une préférence illisible ne doit pas bloquer l'app. */
    fun run(ctx: Context) {
        runCatching {
            val prefs = Prefs.get(ctx)
            val live = BaseSchema.all(ctx).map { it.id }.toSet()
            val values = prefs.all.mapValues { it.value as? String }
            val mortes = staleKeys(values, live)
            if (mortes.isNotEmpty()) {
                val e = prefs.edit()
                mortes.forEach { e.remove(it) }
                e.apply()
                android.util.Log.i("PrefsPurge", "préférences de tables disparues retirées : $mortes")
            }
        }
    }
}
