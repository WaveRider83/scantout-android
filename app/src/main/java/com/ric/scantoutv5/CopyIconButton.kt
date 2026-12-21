package com.ric.scantoutv5

import android.content.ClipData
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Bouton copier discret pour trailingIcon de champ texte : icône fine, copie la valeur dans le
 * presse-papier. [label] personnalise la description d'accessibilité (« Copier Date »…) ;
 * [buttonSize] / [iconSize] permettent une variante compacte (champs denses, fiche NDF).
 */
@Composable
fun CopyIconButton(
    modifier: Modifier = Modifier,
    text: String,
    label: String = "Copier",
    buttonSize: androidx.compose.ui.unit.Dp = 48.dp,
    iconSize: androidx.compose.ui.unit.Dp = 16.dp,
) {
    val context = LocalContext.current
    IconButton(onClick = {
        if (text.isNotEmpty()) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("texte", text))
            AppToast.post("Copié")
        }
    }, modifier = modifier.size(buttonSize)) {
        Icon(
            Icons.Outlined.ContentCopy,
            contentDescription = label,
            modifier = Modifier.size(iconSize),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        )
    }
}
