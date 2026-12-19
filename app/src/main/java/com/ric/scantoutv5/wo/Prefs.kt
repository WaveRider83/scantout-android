package com.ric.scantoutv5.wo

import android.content.Context
import android.content.SharedPreferences

/**
 * Les préférences de l'application, sous un nom qui ne dit rien du métier.
 *
 * Le fichier s'appelait `wo_prefs` — le nom d'un modèle de document, pas un nom de code. Il est
 * renommé, mais rien n'est perdu : au premier accès, si l'ancien fichier existe encore, toutes ses
 * valeurs sont recopiées dans le nouveau et l'ancien est laissé intact. Un retour en arrière reste
 * donc possible, et une mise à jour ne vide jamais les réglages de l'utilisateur.
 */
object Prefs {

    const val FILE = "app_prefs"
    private const val ANCIEN = "wo_prefs"
    private const val MARQUE = "migre_depuis_ancien"

    /**
     * Valeurs à reprendre de l'ancien fichier : celles qui manquent au nouveau. Une préférence
     * déjà écrite sous le nouveau nom l'emporte — on ne réécrase jamais un réglage plus récent.
     */
    fun reprendre(ancien: Map<String, *>, neuf: Map<String, *>): Map<String, Any> =
        ancien.filterKeys { it != MARQUE && it !in neuf.keys }
            .mapNotNull { (k, v) -> v?.let { k to it } }
            .toMap()

    fun get(ctx: Context): SharedPreferences {
        val neuves = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (neuves.getBoolean(MARQUE, false)) return neuves

        val anciennes = ctx.getSharedPreferences(ANCIEN, Context.MODE_PRIVATE)
        val ed = neuves.edit()
        reprendre(anciennes.all, neuves.all).forEach { (k, v) ->
            when (v) {
                is String -> ed.putString(k, v)
                is Int -> ed.putInt(k, v)
                is Long -> ed.putLong(k, v)
                is Float -> ed.putFloat(k, v)
                is Boolean -> ed.putBoolean(k, v)
                is Set<*> -> ed.putStringSet(k, v.mapNotNull { it as? String }.toSet())
            }
        }
        ed.putBoolean(MARQUE, true).apply()
        // L'ancien fichier n'est pas supprimé : il ne gêne personne et il permet de revenir.
        return neuves
    }
}
