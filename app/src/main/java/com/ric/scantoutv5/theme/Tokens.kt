package com.ric.scantoutv5.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Design tokens Scantout — palette sémantique du thème sombre (direction « HUD ardoise »).
 *
 * Les valeurs sont strictement identiques aux littéraux historiques des écrans : le passage
 * aux tokens ne change aucun rendu. Un seul accent primaire par écran ; le danger est réservé
 * au destructif.
 */
object Couleur {
    /** Action primaire, focus, badge NDF — #00E5FF (NeonPalette.Cyan). */
    val primary = Color(0xFF00E5FF)

    /** Notes, doutes, état « en cours » — jamais pour une action. */
    val accent = Color(0xFFFFB300)

    /** SN trouvé en base, validation. */
    val success = Color(0xFF00E676)

    /** SN introuvable, TVA à revoir. */
    val warning = Color(0xFFFFA726)

    /** Destructif uniquement. */
    val danger = Color(0xFFFF5252)

    /** Ambre des repères HUD caméra (cadre, réticule, recherche) — #FFC400. */
    val hudAmber = Color(0xFFFFC400)

    val background = Color(0xFF05070F)
    val surface = Color(0xFF0B1020)
    val surfaceHigh = Color(0xFF131A30)
    val texte = Color(0xFFE6F7FF)
    val texteSecondaire = Color(0xFFB8C9D9)
}

/**
 * Rayons de coin. Les 4 rayons canoniques de la direction artistique sont [Small] (8 dp),
 * [Medium] (12 dp), [Large] (16 dp) et [Pill] (999 dp). Les autres constantes conservent
 * les valeurs historiques des écrans pour un rendu strictement identique.
 */
object Rayons {
    val Small = RoundedCornerShape(8.dp)
    val Medium = RoundedCornerShape(12.dp)
    val Large = RoundedCornerShape(16.dp)
    val Pill = RoundedCornerShape(999.dp)

    val Micro = RoundedCornerShape(6.dp)
    val Chip = RoundedCornerShape(9.dp)
    val Card = RoundedCornerShape(10.dp)
    val Bubble = RoundedCornerShape(14.dp)
    val XL = RoundedCornerShape(18.dp)
    val XXL = RoundedCornerShape(20.dp)
    val Circle = RoundedCornerShape(50)
}

/**
 * Typographie — 4 niveaux documentés (les styles Material existants restent inchangés pour
 * ne pas modifier le rendu) :
 *  - Titre d'écran : headlineSmall (22 sp / 600), 1 par écran ;
 *  - Titre de section : titleMedium (16 sp / 600) ;
 *  - Corps : bodyMedium (14 sp / 400) ;
 *  - Méta : labelSmall (11 sp / 500, letterSpacing 0.4, MAJUSQUES).
 * Roboto par défaut ; FontFamily.Monospace réservé aux références WO / SN.
 */
object Typographie
