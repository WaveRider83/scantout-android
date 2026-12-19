package com.ric.scantoutv5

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
    }
}
