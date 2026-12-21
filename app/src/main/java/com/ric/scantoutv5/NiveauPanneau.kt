package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Couleur

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Height
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs

/**
 * Les deux mesures du niveau, en colonne sur le bord gauche.
 *
 * Elles étaient au centre, sur le trait d'horizon : au milieu de ce qu'on cherche à cadrer, donc
 * dans la vue. Ici elles se rangent sur le côté, nues — pas de fond, pas de cadre, pas de jauge :
 * une icône qui dit le sens, un chiffre, une ombre portée pour rester lisibles sur ciel clair.
 *
 * @param angleDeg angle de l'horizon à corriger, NaN quand l'appareil est posé (mode bulle)
 * @param ecartDeg inclinaison hors du plan horizontal, NaN hors du mode bulle
 * @param verticalDeg angle de l'écran avec la verticale, toujours affiché
 * @param droit vrai quand l'horizon est dans sa zone d'accroche
 */
@Composable
fun NiveauPanneau(
    angleDeg: Float,
    ecartDeg: Float,
    verticalDeg: Float,
    droit: Boolean,
    modifier: Modifier = Modifier,
) {
    if (angleDeg.isNaN() && ecartDeg.isNaN() && verticalDeg.isNaN()) return
    Column(
        modifier = modifier.padding(start = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        if (!angleDeg.isNaN()) {
            // La flèche donne le sens dans lequel tourner l'appareil pour remettre l'horizon droit.
            BulleNiveau(
                icone = if (angleDeg < 0f) Icons.AutoMirrored.Outlined.RotateRight else Icons.AutoMirrored.Outlined.RotateLeft,
                texte = "%.1f°".format(Locale.FRANCE, abs(angleDeg)),
                actif = droit,
            )
        }
        if (!ecartDeg.isNaN()) {
            BulleNiveau(
                icone = Icons.Outlined.Height,
                texte = "%.1f°".format(Locale.FRANCE, ecartDeg),
                actif = ecartDeg < 2.0f, // même seuil d'accroche que FLAT_LOCK_DEG (privé du fichier écran)
            )
        }
        if (!verticalDeg.isNaN()) {
            BulleNiveau(
                icone = Icons.Outlined.Height,
                texte = "%.0f°".format(Locale.FRANCE, verticalDeg),
                actif = false,
            )
        }
    }
}

/** Mesure nue : pas de fond, pas de cadre. L'ombre porte la lisibilité. */
@Composable
private fun BulleNiveau(
    icone: androidx.compose.ui.graphics.vector.ImageVector,
    texte: String,
    actif: Boolean,
) {
    val teinte = if (actif) Couleur.success else Color(0xF2ECEFF8)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            icone,
            contentDescription = null,
            tint = teinte,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = texte,
            color = teinte,
            style = MaterialTheme.typography.labelMedium.copy(
                shadow = Shadow(Color(0xCC000000), Offset(0f, 1f), 4f),
            ),
            fontWeight = FontWeight.Medium,
        )
    }
}
