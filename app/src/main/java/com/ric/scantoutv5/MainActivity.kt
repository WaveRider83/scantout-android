package com.ric.scantoutv5

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                java.io.File(filesDir, "last-crash.txt").writeText(
                    android.util.Log.getStackTraceString(e)
                )
            }
            previous?.uncaughtException(thread, e)
        }
        super.onCreate(savedInstanceState)
        // Une préférence qui désigne une table supprimée ferait ressurgir un passé effacé
        // (« Importer » vers une table morte, table Clients fantôme…). On la retire au démarrage.
        com.ric.scantoutv5.wo.PrefsPurge.run(this)
        // Colonnes de la table des machines resolues une fois, avant tout ecran.
        runCatching { com.ric.scantoutv5.wo.FichesMachines.cols(this) }
        enableEdgeToEdge()
        setContent { App() }
        recevoirPartage(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recevoirPartage(intent)
    }

    /** PDF partagé vers Scantout (Outlook → Partager le rapport WO) : ouvre l'import WO. */
    private fun recevoirPartage(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val type = intent.type.orEmpty().lowercase()
        if (!type.contains("pdf") && !type.startsWith("application/octet-stream")) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri != null) ShareIntent.set(uri)
    }
}
