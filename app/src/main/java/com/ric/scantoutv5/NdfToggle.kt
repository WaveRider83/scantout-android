package com.ric.scantoutv5

/**
 * Politique **effective** appliquée après une capture, dérivée du mode utilisateur [NdfToggle].
 */
enum class PolitiqueNdf {
    /** Ne rien faire après la capture. */
    AUCUNE,

    /** Créer une fiche pour CHAQUE capture, sans passer par le classifieur. */
    FORCEE,

    /** Classifieur seulement : créer une fiche quand le texte ressemble à un ticket (NDF 4). */
    CLASSIFIEUR,
}

/**
 * Mode du chemin NDF **post-capture**, piloté par un bouton DISTINCT sur l'écran caméra :
 * il n'est jamais un modificateur du déclencheur et n'entre jamais dans le cycle flash `%4`.
 *
 * - [OFF]  : aucune détection NDF automatique (le bouton manuel « Forcer NDF » reste disponible).
 * - [ON]   : chaque capture devient une fiche NDF proposée (l'utilisateur affirme « je scanne
 *            des tickets »), sans gate du classifieur.
 * - [AUTO] : le classifieur (seuil de [com.ric.scantoutv5.receipt.ReceiptClassifier]) décide —
 *            c'est le comportement livré par NDF 4, conservé par défaut.
 *
 * Cycle du bouton : OFF → ON → AUTO → ON (depuis AUTO, un tap ramène à ON, jamais à OFF).
 *
 * La position **persistée est toujours le choix de l'utilisateur** : une détection NDF (ou son
 * absence) ne réécrit jamais ce réglage — invariant porté par [valeurAPersister] et testé.
 */
object NdfToggle {
    const val OFF = 0
    const val ON = 1
    const val AUTO = 2

    /** Défaut = [AUTO] : identique au comportement de NDF 4, aucune régression pour l'existant. */
    const val DEFAULT = AUTO

    fun normaliser(valeur: Int): Int =
        if (valeur == OFF || valeur == ON || valeur == AUTO) valeur else DEFAULT

    /** Cycle Off → On → NDF-auto ; en état NDF-auto, un tap ramène à On. */
    fun suivant(courant: Int): Int = when (normaliser(courant)) {
        OFF -> ON
        ON -> AUTO
        else -> ON
    }

    /**
     * Appui long sur le bouton : OFF, depuis n'importe quel état.
     *
     * Nécessaire parce que le cycle littéral de la carte (ON → AUTO → ON) n'a **aucune** transition
     * vers OFF : sans cette échappatoire, OFF serait un état mort dès le premier tap.
     */
    fun appuiLong(): Int = OFF

    fun politique(mode: Int): PolitiqueNdf = when (normaliser(mode)) {
        OFF -> PolitiqueNdf.AUCUNE
        ON -> PolitiqueNdf.FORCEE
        else -> PolitiqueNdf.CLASSIFIEUR
    }

    /**
     * Valeur à persister après une capture : **le choix de l'utilisateur**, jamais l'état détecté.
     * [ticketDetecte] est volontairement ignoré : le paramètre existe pour rendre l'invariant
     * explicite et vérifiable en test.
     */
    fun valeurAPersister(choixUtilisateur: Int, ticketDetecte: Boolean): Int {
        @Suppress("UNUSED_PARAMETER")
        val ignore = ticketDetecte
        return normaliser(choixUtilisateur)
    }

    fun libelle(mode: Int): String = when (normaliser(mode)) {
        OFF -> "NDF : OFF"
        ON -> "NDF : ON (fiche pour chaque capture)"
        else -> "NDF : auto (classifieur)"
    }

    fun description(mode: Int): String = when (normaliser(mode)) {
        OFF -> "Notes de frais : OFF — aucune fiche créée après capture (tap : ON)"
        ON -> "Notes de frais : ON — chaque capture crée une fiche NDF (statut « en cours » ; tap : auto, appui long : OFF)"
        else -> "Notes de frais : auto — fiche NDF créée automatiquement si le classifieur reconnaît un ticket (tap : ON, appui long : OFF)"
    }
}
