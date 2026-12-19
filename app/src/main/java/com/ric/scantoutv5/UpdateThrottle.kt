package com.ric.scantoutv5

/**
 * Cadence de la vérification de mise à jour.
 *
 * La vérification partait à chaque lancement : ouvrir l'app dix fois dans l'heure faisait dix
 * appels à l'API GitHub, sans rien apporter puisque les releases ne changent pas à cette
 * fréquence. Une fenêtre de 24 h suffit et évite de faire passer l'app pour un marteleur.
 *
 * Pur et testable : la décision ne dépend que de deux horodatages.
 */
object UpdateThrottle {

    const val WINDOW_MS: Long = 24L * 60L * 60L * 1000L

    /**
     * Faut-il interroger GitHub maintenant ?
     *
     * Vrai au premier lancement (aucun relevé), après la fenêtre, et quand l'horloge a reculé
     * (mise à l'heure, changement de fuseau) — sinon une date future gèlerait la vérification
     * pour toujours.
     */
    fun shouldCheck(now: Long, lastCheckAt: Long, windowMs: Long = WINDOW_MS): Boolean {
        if (windowMs <= 0L) return true
        if (lastCheckAt <= 0L) return true
        if (now < lastCheckAt) return true
        return now - lastCheckAt >= windowMs
    }
}
