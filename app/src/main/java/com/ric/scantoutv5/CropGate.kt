package com.ric.scantoutv5

/**
 * Décide du mode d'ouverture du détail d'une capture.
 *
 * Le recadrage manuel demandait quatre gestes : capture, historique, ouverture, puis « Rogner »
 * et « Valider ». Or le cadre est déjà calculé et déjà pré-rempli (recadrage mémorisé, sinon les
 * quatre coins relevés à la prise quand le cadre n'était pas fiable) : appuyer sur « Rogner »
 * n'apporte rien à voir, il ne fait qu'autoriser l'édition. On ouvre donc directement en
 * recadrage dans ce cas précis, et seulement dans celui-là.
 *
 * Ne s'ouvre jamais en recadrage quand :
 *  - le recadrage automatique est désactivé dans les options — c'est le réglage qui dit « je ne
 *    veux pas de cadrage calculé », le contourner à l'ouverture le contredirait ;
 *  - aucun cadre n'a été relevé (rien à proposer, l'écran resterait bloqué en édition) ;
 *  - un recadrage manuel existe déjà (il fait foi : le rouvrir en édition inviterait à le
 *    modifier à chaque consultation).
 *
 * Aucune donnée n'est écrite tant que l'utilisateur n'a pas validé : la photo reste entière et
 * `#crop` n'est posé que par le ✓. Le bouton « Rogner » reste disponible dans tous les cas.
 */
object CropGate {

    /** `true` = le détail s'ouvre directement en mode recadrage, cadre pré-rempli. */
    fun ouvreEnRecadrage(
        recadrageAutoActif: Boolean,
        quadRawReleve: Boolean,
        recadrageManuel: Boolean,
    ): Boolean = recadrageAutoActif && quadRawReleve && !recadrageManuel
}
