package com.ric.scantoutv5

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Pont MainActivity → App : un PDF partagé vers Scantout (Outlook → Partager le rapport WO)
 * arrive ici, l'app ouvre l'écran d'import du rapport puis consomme l'URI.
 */
object ShareIntent {
    var uri by mutableStateOf<Uri?>(null)
        private set

    fun set(u: Uri?) {
        uri = u
    }

    fun consommer() {
        uri = null
    }
}
