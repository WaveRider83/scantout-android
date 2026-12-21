package com.ric.scantoutv5

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Dépôt des rapports d'intervention WOFR (PDF reçus par mail : Outlook → Partager, ou sélection
 * multiple dans le sélecteur).
 *
 * Chaque PDF est analysé localement ([PdfOcr] + [WoReport]) : n° de WO + date d'intervention sont
 * enregistrés dans [WoStore] (PDF copié dans `filesDir/wo/`). La fiche NDF fait ensuite la liaison
 * seule par la date ; les fiches existantes sans référence sont mises à jour à l'import
 * ([WoStore.lierFiches]).
 */
@Composable
fun WoImportScreen(initialUri: Uri? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    ForegroundPriority("wo")
    BackHandler { onClose() }
    var rapports by remember { mutableStateOf<List<WoRapport>>(emptyList()) }
    var analyse by remember { mutableStateOf(false) }
    var progression by remember { mutableStateOf("") }
    var erreurs by remember { mutableStateOf<List<String>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var aSupprimer by remember { mutableStateOf<WoRapport?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun importer(uris: List<Uri>) {
        if (uris.isEmpty()) return
        analyse = true
        message = null
        erreurs = emptyList()
        val motif = Settings.woRefPatternEffectif(context)
        val echecs = ArrayList<String>()
        var ajoutes = 0
        for ((i, u) in uris.withIndex()) {
            progression = "${i + 1}/${uris.size} · analyse…"
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val nom = nomAffiche(context, u) ?: "PDF"
                    val texte = PdfOcr.texte(context, u, nom)
                    val ext = texte?.let { WoReport.extraire(it, nom, motif) }
                    val wo = ext?.wo
                    if (wo == null) {
                        echecs.add("$nom : n° WO introuvable")
                        null
                    } else {
                        val dir = WoStore.dossier(context)
                        val nomPdf = "${wo}_${ext.date ?: "sans-date"}.pdf"
                        val ins = context.contentResolver.openInputStream(u) ?: error("flux illisible")
                        ins.use { input ->
                            File(dir, nomPdf).outputStream().use { output -> input.copyTo(output) }
                        }
                        WoStore.ajouter(
                            context,
                            WoRapport(wo = wo, date = ext.date?.toString(), pdf = nomPdf, rapport = ext.rapport),
                        )
                    }
                }.getOrNull()
            }
            if (res != null) ajoutes++
        }
        val (liees, aChoisir) = withContext(Dispatchers.IO) {
            val l = runCatching { WoStore.lierFiches(context) }.getOrDefault(0)
            val k = compterAClotter(context)
            l to k
        }
        rapports = withContext(Dispatchers.IO) { WoStore.load(context) }
        erreurs = echecs
        message = messageRecap(ajoutes, liees, aChoisir)
        progression = ""
        analyse = false
    }

    suspend fun relire() {
        analyse = true
        message = null
        erreurs = emptyList()
        val motif = Settings.woRefPatternEffectif(context)
        val pdfs = withContext(Dispatchers.IO) {
            WoStore.dossier(context).listFiles()
                ?.filter { it.isFile && it.name.endsWith(".pdf", ignoreCase = true) }
                ?.sortedBy { it.name }
                .orEmpty()
        }
        val actuels = withContext(Dispatchers.IO) { WoStore.load(context).toMutableList() }
        val echecs = ArrayList<String>()
        var relus = 0
        for ((i, f) in pdfs.withIndex()) {
            progression = "${i + 1}/${pdfs.size} · relecture…"
            val ext = withContext(Dispatchers.IO) {
                runCatching {
                    val texte = PdfOcr.texte(context, Uri.fromFile(f), f.name)
                    texte?.let { WoReport.extraire(it, f.name, motif) }
                }.getOrNull()
            }
            val wo = ext?.wo
            if (wo == null) {
                echecs.add("${f.name} : n° WO introuvable avec le motif actuel")
                continue
            }
            actuels.removeAll { it.pdf == f.name || it.wo.equals(wo, ignoreCase = true) }
            actuels.add(WoRapport(wo = wo, date = ext.date?.toString(), pdf = f.name, rapport = ext.rapport))
            relus++
        }
        val (liees, aChoisir) = withContext(Dispatchers.IO) {
            runCatching { WoStore.remplacer(context, actuels) }
            val l = runCatching { WoStore.lierFiches(context) }.getOrDefault(0)
            l to compterAClotter(context)
        }
        rapports = withContext(Dispatchers.IO) { WoStore.load(context) }
        erreurs = echecs
        message = messageRecap(relus, liees, aChoisir, verbe = "relu(s)")
        progression = ""
        analyse = false
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { importer(uris) }
    }
    LaunchedEffect(initialUri) {
        if (initialUri != null) importer(listOf(initialUri))
    }
    LaunchedEffect(Unit) {
        rapports = withContext(Dispatchers.IO) { WoStore.load(context) }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "Rapports d'intervention WO",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Dépose les PDF WOFR : la note de frais fait la liaison seule par la date.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { picker.launch(arrayOf("application/pdf")) },
                    enabled = !analyse,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (analyse) "Analyse en cours…" else "Ajouter des PDF") }
                OutlinedButton(
                    onClick = { scope.launch { relire() } },
                    enabled = !analyse,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Relire les PDF avec le motif") }
                Text(
                    "Motif courant : ${Settings.woRefPatternEffectif(context)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (analyse) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(progression, style = MaterialTheme.typography.labelMedium)
                    }
                }
                message?.let { m ->
                    Text(m, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                }
                erreurs.forEach { e ->
                    Text(e, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (rapports.isEmpty()) {
                    if (!analyse) {
                        Text(
                            "Aucun rapport déposé.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Text("Rapports déposés", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    rapports.forEach { r ->
                        key(r.wo) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.wo, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        listOfNotNull(r.date, r.rapport?.let { "rapport $it" })
                                            .joinToString(" · ").ifBlank { "date inconnue" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { aSupprimer = r }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Supprimer ${r.wo}")
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    aSupprimer?.let { r ->
        AlertDialog(
            onDismissRequest = { aSupprimer = null },
            title = { Text("Supprimer le rapport ?") },
            text = { Text("${r.wo} et son PDF seront retirés de l'app. Les fiches NDF déjà liées gardent leur référence.") },
            confirmButton = {
                TextButton(onClick = {
                    aSupprimer = null
                    scope.launch {
                        rapports = withContext(Dispatchers.IO) { WoStore.supprimer(context, r.wo) }
                    }
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { aSupprimer = null }) { Text("Annuler") } },
        )
    }
}

private fun messageRecap(n: Int, liees: Int, aChoisir: Int, verbe: String = "ajouté(s)"): String = buildString {
    append("$n rapport(s) $verbe · $liees fiche(s) NDF liée(s)")
    if (aChoisir > 0) append(" · $aChoisir fiche(s) avec plusieurs WO ce jour-là à choisir")
}

/** Fiches sans réf. dont la date a au moins deux rapports WO (à choisir dans la fiche NDF). */
private fun compterAClotter(context: Context): Int {
    val fiches = TicketsStore.load(context)
    val rapports = WoStore.load(context)
    return WoStore.fichesAClotter(fiches, rapports) { nom, f -> f.date ?: NdfAuto.datePhoto(context, nom) }
}

private fun nomAffiche(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')
