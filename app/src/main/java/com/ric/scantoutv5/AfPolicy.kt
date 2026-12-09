package com.ric.scantoutv5

/**
 * Mode AF *réellement demandé à la caméra* — ce n'est PAS « résultat du dernier trigger AF ».
 *
 * Constat (bug « bouton AF vert mais AF auto inactif », S25 @ 98c4de9) : le bouton affichait vert
 * dès que `afState == 2` (dernier focus réussi), alors que CameraX gardait un trigger
 * `startFocusAndMetering(...).disableAutoCancel()` actif : la distance de focus restait FIGÉE,
 * l'AF ne ré-accommodait plus au changement de scène, et l'état affiché mentait sur le mode réel.
 */
enum class AfMode {
    /** AF continu (défaut CameraX) : la caméra ré-accommode seule au changement de scène. */
    AUTO,

    /** Verrou manuel (tap-focus) : distance figée, seul un cancelFocusAndMetering() en sort. */
    LOCKED_MANUAL,

    /** Trigger AF en cours d'exécution (recherche). */
    SEARCHING,

    /** Dernier trigger AF réussi : confirmation brève, ce n'est PAS un mode durable. */
    JUST_OK,

    /** Dernier trigger AF en échec (contraste insuffisant, sujet trop proche…). */
    FAILED,
}

object AfPolicy {
    /**
     * Durée d'auto-annulation d'un trigger AF **non manuel**. Après expiration, CameraX revient au
     * mode AF par défaut (continu pour la caméra arrière) : indispensable, sinon le focus reste
     * verrouillé sur la dernière cible pour toute la session.
     */
    const val AUTO_TRIGGER_CANCEL_MS = 3000L

    /** Durée d'affichage de la confirmation « net » avant retour à l'état neutre (AF continu). */
    const val JUST_OK_HOLD_MS = 1200L

    /**
     * Durée d'auto-annulation à appliquer au FocusMeteringAction.
     * @return null ⇒ pas d'auto-annulation : verrou manuel volontaire (tap-focus), il reste posé.
     */
    fun autoCancelMs(manual: Boolean): Long? = if (manual) null else AUTO_TRIGGER_CANCEL_MS

    /** Mode à afficher, à partir du verrou manuel et de l'état du dernier trigger. */
    fun mode(manualLock: Boolean, afState: Int): AfMode = when {
        manualLock -> AfMode.LOCKED_MANUAL // le verrou manuel prime sur tout résultat de trigger
        afState == 1 -> AfMode.SEARCHING
        afState == 3 -> AfMode.FAILED
        afState == 2 -> AfMode.JUST_OK
        else -> AfMode.AUTO
    }
}
