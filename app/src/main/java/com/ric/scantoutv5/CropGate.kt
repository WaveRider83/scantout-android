package com.ric.scantoutv5

/**
 * Décide du mode d'ouverture du détail d'une capture.
 *
 * Le recadrage manuel demandait quatre gestes : capture, historique, ouverture, puis « Rogner »
 * et « Valider ». Or le cadre est déjà calculé et déjà pré-rempli quand il est fiable : appuyer
 * sur « Rogner » n'apporte rien à voir, il ne fait qu'autoriser l'édition. On ouvre donc
 * directement en recadrage dans ce cas précis, et seulement dans celui-là.
 *
 * Le cadre « fiable » est celui que la prise a retenu : verrouillé sur un contour accroché
 * ([QuadMapping.fiable] : `LOCKED` et non approximé), celui qui s'affiche en vert dans le viseur
 * et qui est mémorisé sous `#quad`. Un cadre seulement relevé (`#quadraw`, verrou non pris ou
 * approximé) ne suffit pas : il n'a jamais été appliqué au rendu, l'ouvrir en édition
 * proposerait de valider un cadrage que la détection elle-même n'a pas cru bon de retenir.
 * Il reste accessible par le bouton « Rogner », comme n'importe quelle photo.
 *
 * Ne s'ouvre jamais en recadrage quand :
 *  - le recadrage automatique est désactivé dans les options — c'est le réglage qui dit « je ne
 *    veux pas de cadrage calculé », le contourner à l'ouverture le contredirait ;
 *  - aucun cadre fiable n'a été retenu (rien à proposer, l'écran resterait bloqué en édition) ;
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
        cadreFiable: Boolean,
        recadrageManuel: Boolean,
    ): Boolean = recadrageAutoActif && cadreFiable && !recadrageManuel
}
