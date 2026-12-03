package com.ric.scantoutv5

import android.content.ClipData
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Bouton copier discret pour trailingIcon de champ texte : icône fine, copie la valeur dans le presse-papier. */
@Composable
fun CopyIconButton(text: String) {
    val context = LocalContext.current
    IconButton(onClick = {
        if (text.isNotEmpty()) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("texte", text))
            Toast.makeText(context, "Copié", Toast.LENGTH_SHORT).show()
        }
    }, modifier = Modifier.size(36.dp)) {
        Icon(
            Icons.Default.ContentCopy,
            contentDescription = "Copier",
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        )
    }
}
