package com.ric.scantoutv5

import android.content.Context
import android.content.Intent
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
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Index des rapports d'intervention WOFR.
 *
 * Deux voies d'entrée, un même index ([WoStore]) :
 *  - **Dossier local choisi par Ric** (« Choisir un dossier… » → SAF `OpenDocumentTree`, droit de
 *    lecture persisté) puis « Scanner le dossier » : parcours récursif des `*.pdf`, lecture
 *    locale ([PdfOcr] + [WoReport]) et enregistrement de l'index seul. **Aucune copie du PDF
 *    dans l'app** : le fichier reste dans son dossier source ; taille + mtime permettent de
 *    sauter les fichiers inchangés au scan suivant ;
 *  - **Sélecteur de fichiers** (historique, non régression) : PDF copiés dans `filesDir/wo/`.
 *
 * La fiche NDF fait la liaison par date ([WoStore.lierFiches]) ; le groupe se rattache à son
 * rapport par le SN ([WoStore.rapportDuGroupe]) au moment du partage / de la fiche groupe.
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
    var dossier by remember { mutableStateOf(Settings.woFolderUri(context)) }
    var dossierNom by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun formesSn(): Set<String> =
        withContext(Dispatchers.IO) { runCatching { SnDetect.index(context).shapes }.getOrDefault(emptySet()) }

    // ---- Économie d'énergie : aucun OCR lourd hors du premier plan ------------------------
    // Le scan d'un dossier enchaîne les rendus de PDF (PdfRenderer, jusqu'à 3 pages) et un OCR
    // ML Kit par page : plusieurs minutes de CPU. Écran éteint / app en arrière-plan, la coroutine
    // n'était pas arrêtée et le téléphone chauffait en poche. La boucle attend ici le retour au
    // premier plan (RESUMED) avant chaque PDF ; quitter l'écran annule le scope comme avant.
    val cycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    suspend fun attendrePremierPlan() {
        if (cycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        val avant = progression
        progression = "en pause — app au second plan : reprise au retour"
        while (!cycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) delay(250)
        progression = avant
    }

    // ---- Import historique par sélecteur de fichiers (copie dans filesDir/wo) ------------
    suspend fun importer(uris: List<Uri>) {
        if (uris.isEmpty()) return
        analyse = true
        message = null
        erreurs = emptyList()
        val motif = Settings.woRefPatternEffectif(context)
        val formes = formesSn()
        val echecs = ArrayList<String>()
        var ajoutes = 0
        for ((i, u) in uris.withIndex()) {
            attendrePremierPlan()
            progression = "${i + 1}/${uris.size} · analyse…"
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val nom = nomAffiche(context, u) ?: "PDF"
                    val texte = PdfOcr.texte(context, u, nom)
                    val ext = texte?.let { WoReport.extraire(it, nom, motif, formes) }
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
                            WoRapport(
                                wo = wo,
                                date = ext.date?.toString(),
                                pdf = nomPdf,
                                rapport = ext.rapport,
                                sn = ext.sn,
                                taille = File(dir, nomPdf).length(),
                                mtime = File(dir, nomPdf).lastModified(),
                            ),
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

    // ---- Scan du dossier local choisi (aucune copie dans l'app) --------------------------
    suspend fun scanner(force: Boolean = false) {
        val uriStr = dossier
        if (uriStr.isNullOrBlank()) {
            message = "Choisis d'abord un dossier local."
            return
        }
        val treeUri = runCatching { Uri.parse(uriStr) }.getOrNull()
        if (treeUri == null) {
            message = "Dossier source illisible — choisis-le à nouveau."
            return
        }
        analyse = true
        message = null
        erreurs = emptyList()
        val motif = Settings.woRefPatternEffectif(context)
        val formes = formesSn()
        val pdfs = withContext(Dispatchers.IO) {
            runCatching { WoStore.listerPdfs(context, treeUri) }.getOrDefault(emptyList())
        }
        val actuels = withContext(Dispatchers.IO) {
            WoStore.load(context).associateBy { it.wo.uppercase() }.toMutableMap()
        }
        // Index d'une version d'extraction antérieure (SN désormais lu sans accents, valeur hors
        // ligne du libellé) : tous les PDF sont relus, sinon les fiches restent avec sn=null.
        val aRelire = withContext(Dispatchers.IO) { WoStore.versionIndex(context) < WoStore.VERSION }
        if (pdfs.isEmpty()) {
            rapports = withContext(Dispatchers.IO) { WoStore.load(context) }
            message = if (aDroitLecture(context, uriStr)) "Aucun PDF dans ce dossier." else "Accès au dossier perdu — choisis-le à nouveau."
            progression = ""
            analyse = false
            return
        }
        val echecs = ArrayList<String>()
        var ajoutes = 0
        var inchanges = 0
        for ((i, p) in pdfs.withIndex()) {
            attendrePremierPlan()
            val nom = p.doc.name ?: "rapport.pdf"
            progression = "${i + 1}/${pdfs.size} · $nom"
            val deja = actuels.values.firstOrNull { it.depuisDossier && it.pdf == p.relPath }
            if (!force && !aRelire && deja != null && deja.taille == p.size && deja.mtime == p.mtime) {
                inchanges++
                continue
            }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val texte = PdfOcr.texte(context, p.doc.uri, nom)
                    val ext = texte?.let { WoReport.extraire(it, nom, motif, formes) }
                    val wo = ext?.wo
                    if (wo == null) {
                        echecs.add("${p.relPath} : n° WO introuvable")
                        null
                    } else {
                        actuels.values.removeAll { it.wo.equals(wo, ignoreCase = true) || (it.depuisDossier && it.pdf == p.relPath) }
                        val r = WoRapport(
                            wo = wo.uppercase(),
                            date = ext.date?.toString(),
                            pdf = p.relPath,
                            rapport = ext.rapport,
                            sn = ext.sn,
                            src = WoStore.SRC_DOSSIER,
                            taille = p.size,
                            mtime = p.mtime,
                        )
                        actuels[r.wo] = r
                        r
                    }
                }.getOrNull()
            }
            if (res != null) ajoutes++
        }
        val (liees, aChoisir) = withContext(Dispatchers.IO) {
            runCatching { WoStore.remplacer(context, actuels.values.toList()) }
            val l = runCatching { WoStore.lierFiches(context) }.getOrDefault(0)
            l to compterAClotter(context)
        }
        rapports = withContext(Dispatchers.IO) { WoStore.load(context) }
        erreurs = echecs
        message = buildString {
            append("${ajoutes} rapport(s) ajouté(s)")
            if (inchanges > 0) append(" · $inchanges inchangé(s)")
            append(" · $liees fiche(s) NDF liée(s)")
            if (aChoisir > 0) append(" · $aChoisir fiche(s) avec plusieurs WO ce jour-là à choisir")
        }
        progression = ""
        analyse = false
    }

    // ---- Relecture avec le motif courant (copies app + dossier source) -------------------
    suspend fun relire() {
        analyse = true
        message = null
        erreurs = emptyList()
        val motif = Settings.woRefPatternEffectif(context)
        val formes = formesSn()
        val actuels = withContext(Dispatchers.IO) {
            WoStore.load(context).associateBy { it.wo.uppercase() }.toMutableMap()
        }
        val echecs = ArrayList<String>()
        var relus = 0

        val pdfsApp = withContext(Dispatchers.IO) {
            WoStore.dossier(context).listFiles()
                ?.filter { it.isFile && it.name.endsWith(".pdf", ignoreCase = true) }
                ?.sortedBy { it.name }
                .orEmpty()
        }
        for ((i, f) in pdfsApp.withIndex()) {
            attendrePremierPlan()
            progression = "${i + 1}/${pdfsApp.size} · relecture…"
            val ext = withContext(Dispatchers.IO) {
                runCatching {
                    val texte = PdfOcr.texte(context, Uri.fromFile(f), f.name)
                    texte?.let { WoReport.extraire(it, f.name, motif, formes) }
                }.getOrNull()
            }
            val wo = ext?.wo
            if (wo == null) {
                echecs.add("${f.name} : n° WO introuvable avec le motif actuel")
                continue
            }
            actuels.values.removeAll { it.wo.equals(wo, ignoreCase = true) || (!it.depuisDossier && it.pdf == f.name) }
            val r = WoRapport(
                wo = wo.uppercase(),
                date = ext.date?.toString(),
                pdf = f.name,
                rapport = ext.rapport,
                sn = ext.sn,
                taille = f.length(),
                mtime = f.lastModified(),
            )
            actuels[r.wo] = r
            relus++
        }

        val uriStr = dossier
        if (!uriStr.isNullOrBlank()) {
            val treeUri = runCatching { Uri.parse(uriStr) }.getOrNull()
            val pdfs = if (treeUri == null) emptyList() else withContext(Dispatchers.IO) {
                runCatching { WoStore.listerPdfs(context, treeUri) }.getOrDefault(emptyList())
            }
            for ((i, p) in pdfs.withIndex()) {
                attendrePremierPlan()
                val nom = p.doc.name ?: "rapport.pdf"
                progression = "${i + 1}/${pdfs.size} · relecture dossier…"
                val ext = withContext(Dispatchers.IO) {
                    runCatching {
                        val texte = PdfOcr.texte(context, p.doc.uri, nom)
                        texte?.let { WoReport.extraire(it, nom, motif, formes) }
                    }.getOrNull()
                }
                val wo = ext?.wo
                if (wo == null) {
                    echecs.add("${p.relPath} : n° WO introuvable avec le motif actuel")
                    continue
                }
                actuels.values.removeAll { it.wo.equals(wo, ignoreCase = true) || (it.depuisDossier && it.pdf == p.relPath) }
                val r = WoRapport(
                    wo = wo.uppercase(),
                    date = ext.date?.toString(),
                    pdf = p.relPath,
                    rapport = ext.rapport,
                    sn = ext.sn,
                    src = WoStore.SRC_DOSSIER,
                    taille = p.size,
                    mtime = p.mtime,
                )
                actuels[r.wo] = r
                relus++
            }
        }

        val (liees, aChoisir) = withContext(Dispatchers.IO) {
            runCatching { WoStore.remplacer(context, actuels.values.toList()) }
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
    val pickerDossier = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { picked ->
        if (picked == null) {
            message = "Aucun dossier choisi"
        } else {
            val pris = runCatching {
                context.contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.isSuccess
            Settings.setWoFolderUri(context, picked.toString())
            dossier = picked.toString()
            message = if (pris && aDroitLecture(context, picked.toString())) "Dossier source choisi"
            else "Dossier choisi, mais le droit de lecture n'a pas été conservé — à revalider au scan."
        }
    }
    LaunchedEffect(dossier) {
        dossierNom = dossier?.let { uri ->
            withContext(Dispatchers.IO) {
                runCatching { DocumentFile.fromTreeUri(context, Uri.parse(uri))?.name }.getOrNull()
            }
        }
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
                        "Scanne ton dossier local : la note de frais fait la liaison par la date, le groupe par le SN.",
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
                OutlinedButton(
                    onClick = { pickerDossier.launch(null) },
                    enabled = !analyse,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Choisir un dossier…") }
                Text(
                    dossierNom?.let { "Dossier source : $it" }
                        ?: (if (dossier != null) "Dossier source : sélectionné" else "Aucun dossier source choisi."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { scope.launch { scanner(force = false) } },
                    enabled = !analyse && dossier != null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (analyse) "Analyse en cours…" else "Scanner le dossier") }
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("application/pdf")) },
                    enabled = !analyse,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Ajouter des PDF") }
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
                Text(
                    "Les PDF scannés restent dans leur dossier source : l'app n'en garde que l'index.",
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
                            "Aucun rapport indexé.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Text("Rapports indexés", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    rapports.forEach { r ->
                        key(r.wo) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.wo, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        listOfNotNull(
                                            r.date,
                                            r.rapport?.let { "rapport $it" },
                                            r.sn?.let { "SN $it" },
                                        ).joinToString(" · ").ifBlank { "date inconnue" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (r.depuisDossier && !r.pdf.isNullOrBlank()) {
                                        Text(
                                            r.pdf!!,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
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
            title = { Text("Retirer le rapport de l'index ?") },
            text = {
                Text(
                    "${r.wo} sera retiré de l'index de l'app. Le PDF n'est pas supprimé" +
                        (if (r.depuisDossier) " de ton dossier source." else " de l'app.") +
                        " Les fiches NDF déjà liées gardent leur référence."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    aSupprimer = null
                    scope.launch {
                        rapports = withContext(Dispatchers.IO) { WoStore.supprimer(context, r.wo) }
                    }
                }) { Text("Retirer") }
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

/** Le droit de lecture persistant sur ce dossier SAF est-il réellement détenu ? */
private fun aDroitLecture(context: Context, uri: String?): Boolean {
    if (uri.isNullOrBlank()) return false
    return runCatching {
        context.contentResolver.persistedUriPermissions.any { it.uri.toString() == uri && it.isReadPermission }
    }.getOrDefault(false)
}
