package com.ric.scantoutv5

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ric.scantoutv5.receipt.GroupeDate
import com.ric.scantoutv5.receipt.NdfSuggest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Import d'un rapport d'intervention WO (PDF reçu par mail) :
 * PDF partagé depuis Outlook (ACTION_SEND) ou choisi dans le sélecteur de fichiers → OCR local
 * ([PdfOcr]) → n° de WO + date → groupe proposé (captures du même jour, modifiable) → le groupe
 * porte la référence (`refWo`) et le PDF ; les fiches NDF de ce groupe/date la reprennent.
 */
@Composable
fun WoImportScreen(initialUri: Uri? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    ForegroundPriority("wo")
    BackHandler { onClose() }
    var uri by remember { mutableStateOf(initialUri) }
    var nomFichier by remember { mutableStateOf<String?>(null) }
    var analyse by remember { mutableStateOf(false) }
    var occupe by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var wo by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var groupes by remember { mutableStateOf<List<CaptureGroup>>(emptyList()) }
    var candidats by remember { mutableStateOf<List<String>>(emptyList()) }
    var groupeId by remember { mutableStateOf<String?>(null) }
    var choixGroupe by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            uri = u
            erreur = null
        }
    }

    LaunchedEffect(uri) {
        val u = uri ?: return@LaunchedEffect
        analyse = true
        erreur = null
        val disp = nomAffiche(context, u)
        nomFichier = disp
        val res = withContext(Dispatchers.IO) {
            val texte = PdfOcr.texte(context, u, disp)
            val ext = texte?.let { WoReport.extraire(it, disp) }
            val gs = GroupsStore.load(context)
            val d = ext?.date
            val cands = if (d != null) {
                val fiches = TicketsStore.load(context)
                val dir = CapturesStore.scansDir(context)
                NdfSuggest.groupesDuJour(
                    d,
                    gs.map { GroupeDate(it.id, it.name, it.refWo, it.pages) },
                    dateDeCapture = { n ->
                        fiches[n]?.date ?: runCatching {
                            val f = File(dir, n)
                            if (f.isFile) Instant.ofEpochMilli(CapturesStore.photoTime(f))
                                .atZone(ZoneId.systemDefault()).toLocalDate() else null
                        }.getOrNull()
                    },
                ).map { it.id }
            } else emptyList()
            Triple(ext, gs, cands)
        }
        val (ext, gs, cands) = res
        groupes = gs
        candidats = cands
        wo = ext?.wo.orEmpty()
        date = ext?.date?.toString().orEmpty()
        // Groupe proposé : celui des captures du même jour (modifiable), sinon le groupe actif.
        groupeId = cands.firstOrNull()
            ?: GroupsStore.activeGroupId(context)?.takeIf { id -> gs.any { it.id == id } }
            ?: gs.firstOrNull()?.id
        analyse = false
        if (ext == null) {
            erreur = "PDF illisible ou sans texte reconnaissable."
        } else if (ext.wo == null) {
            erreur = "N° WO introuvable dans le rapport — saisis-le à la main."
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                }
                Column(Modifier.weight(1f)) {
                    Text("Rapport WO", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "PDF d'intervention → n° de WO sur le groupe du jour",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (uri == null) {
                    Text(
                        "Partage un PDF depuis Outlook vers Scantout, ou choisis un PDF du téléphone " +
                            "(OneDrive, Fichiers…). Le PDF reste sur l'appareil : lecture locale, hors ligne.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = { picker.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Choisir un PDF") }
                    erreur?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    return@Column
                }
                Text(
                    nomFichier ?: "PDF sélectionné",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (analyse) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Text("Analyse du PDF…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                erreur?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(
                    value = wo,
                    onValueChange = { wo = it.uppercase() },
                    label = { Text("N° WO") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !analyse && !occupe,
                )
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date d'intervention (AAAA-MM-JJ)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !analyse && !occupe,
                )
                val g = groupes.firstOrNull { it.id == groupeId }
                val propose = groupeId != null && groupeId in candidats
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (propose) "Groupe (proposé : captures du ${date.ifBlank { "?" }})" else "Groupe",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                g?.name ?: "aucun groupe",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { choixGroupe = true }, enabled = groupes.isNotEmpty() && !occupe) {
                            Text("Changer")
                        }
                    }
                }
                Button(
                    onClick = {
                        val gid = groupeId
                        val u = uri
                        if (gid != null && u != null) {
                            val woVal = WoReport.normaliserWo(wo.trim())
                            val dateVal = date.trim().takeIf { it.isNotEmpty() }
                            if (!WoReport.estWoValide(woVal)) {
                                erreur = "N° WO invalide (format attendu : WOFR-00012345)."
                            } else if (dateVal != null && runCatching { LocalDate.parse(dateVal) }.isFailure) {
                                erreur = "Date invalide (AAAA-MM-JJ)."
                            } else {
                                erreur = null
                                occupe = true
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val dir = File(context.filesDir, "wo").apply { mkdirs() }
                                            val nomPdf = "${woVal}_${dateVal ?: "sans-date"}_" +
                                                (nomFichier ?: "rapport.pdf").replace(Regex("[/\\\\]"), "_")
                                            val ins = context.contentResolver.openInputStream(u) ?: error("flux illisible")
                                            ins.use { input ->
                                                File(dir, nomPdf).outputStream().use { output -> input.copyTo(output) }
                                            }
                                            GroupsStore.setRefWo(context, gid, woVal, dateVal, nomPdf)
                                        }.isSuccess
                                    }
                                    occupe = false
                                    if (ok) {
                                        AppToast.post("WO $woVal rattaché au groupe")
                                        onClose()
                                    } else {
                                        erreur = "Échec de l'enregistrement du rapport."
                                    }
                                }
                            }
                        }
                    },
                    enabled = !analyse && !occupe && wo.isNotBlank() && groupeId != null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (occupe) "Enregistrement…" else "Ajouter au groupe") }
                TextButton(
                    onClick = { picker.launch(arrayOf("application/pdf")) },
                    enabled = !occupe,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Choisir un autre PDF") }
            }
        }
    }

    if (choixGroupe) {
        AlertDialog(
            onDismissRequest = { choixGroupe = false },
            title = { Text("Groupe du rapport WO") },
            text = {
                if (groupes.isEmpty()) {
                    Text("Aucun groupe. Crée d'abord un groupe dans l'écran Groupes.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(groupes, key = { it.id }) { g ->
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    groupeId = g.id
                                    choixGroupe = false
                                }.padding(vertical = 8.dp)
                            ) {
                                Text(g.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    listOfNotNull("${g.pages.size} page(s)", g.refWo).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choixGroupe = false }) { Text("Fermer") } },
        )
    }
}

private fun nomAffiche(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')
