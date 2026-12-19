package com.ric.scantoutv5.wo

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ric.scantoutv5.CopyIconButton
import com.ric.scantoutv5.AppToast

private const val IGNORE = "__ignore__"
private const val KIND_LOCAL = "local"
private const val KIND_SAF = TableSource.TYPE_SAF
private const val KIND_LINK = TableSource.TYPE_LINK

/** Fichier en cours d'import + sa provenance (pour l'écrire dans la table à la validation). */
private data class ImportItem(
    val uri: Uri,
    val kind: String,
    val persistable: Boolean = false,
    val displayName: String? = null,
    val sourceUrl: String? = null,
)

private data class ParsedSheet(
    val sheetName: String,
    val rows: List<List<String>>,
    val headers: List<String>,
    val tableWidth: Int,
    val headerRowIndex: Int,
    val signature: String,
    val fileName: String,
)

private fun colLetter(index: Int): String {
    var n = index; var s = ""
    while (true) { s = ('A' + (n % 26)) + s; n = n / 26 - 1; if (n < 0) break }
    return s
}

/** Un .xlsm est un .xlsx avec macros : même zip OOXML, lisible tel quel. Le .xls (binaire
 *  d'avant 2007) et le .ods ne le sont pas — ils sont refusés avec leur nom, jamais en silence. */

private fun supportedName(name: String): Boolean {
    val n = name.lowercase()
    return n.endsWith(".xlsx") || n.endsWith(".xlsm") || n.endsWith(".csv") || n.endsWith(".tsv")
}

/** Import vers le modèle de base (tables libres). Assisté : choix de la table,
 *  mapping colonne → champ avec suggestion, création de champs à la volée,
 *  option d'importer aussi les colonnes non assignées.
 *
 *  Trois entrées : fichier local (contrat historique `GET_CONTENT`, inchangé),
 *  OneDrive/SharePoint (`ACTION_OPEN_DOCUMENT` + permission persistante), lien de partage.
 *  [reloadTableId] rejoue l'import depuis la provenance mémorisée d'une table, sans picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportFlow(
    onClose: (importedCount: Int) -> Unit,
    initialUris: List<Uri>? = null,
    reloadTableId: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var queue by remember { mutableStateOf<List<ImportItem>>(emptyList()) }
    var current by remember { mutableStateOf<ImportItem?>(null) }
    var currentIndex by remember { mutableStateOf(0) }
    var currentName by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(reloadTableId != null) }
    var totalImported by remember { mutableStateOf(0) }

    // feuilles détectées dans le classeur courant
    var sheets by remember { mutableStateOf<List<Pair<String, List<List<String>>>>?>(null) }
    var rows by remember { mutableStateOf<List<List<String>>?>(null) }
    var sheetName by remember { mutableStateOf("") }

    var tableNonce by remember { mutableStateOf(0) }
    val allTables = remember(tableNonce) { BaseSchema.all(context) }
    // Cibles d'import = tables LIBRES uniquement : une table système (« Système ») ou automatique
    // (« Captures OCR ») n'est jamais une cible. Un import ne peut donc plus polluer le schéma système.
    val tables = remember(tableNonce) { ImportTargets.of(allTables) }
    // Préférence mémorisée ignorée si elle désigne une table système, automatique ou supprimée :
    // elle vaut alors « absente » et l'utilisateur doit choisir une table libre.
    var tableId by remember {
        mutableStateOf(
            ImportTargets.resolveId(
                allTables,
                Prefs.get(context)
                    .getString("import_default_table_id", null)
            )
        )
    }
    val currentTable = ImportTargets.resolve(allTables, tableId)

    var mapping by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var tableWidth by remember { mutableStateOf(0) }
    var headerLabels by remember { mutableStateOf<List<String>>(emptyList()) }
    var headerRowIndex by remember { mutableStateOf(0) }
    var signature by remember { mutableStateOf("") }
    var importUnmapped by remember { mutableStateOf(true) }
    var showDupGuard by remember { mutableStateOf(false) }
    var dupAck by remember { mutableStateOf(false) }

    // Lecture seule : cochée par défaut pour une source saf/link, décochée pour un fichier local ;
    // sur une table déjà liée, la politique en vigueur est conservée (cf. ImportPolicy).
    var readOnlyChoice by remember { mutableStateOf(false) }
    // Confirmation exigée quand l'import détache une table liée ou lève sa lecture seule.
    var showImportWarn by remember { mutableStateOf(false) }
    var importWarnAck by remember { mutableStateOf(false) }

    // Rechargement : nombre de lignes locales qui seront remplacées.
    var reloadLocalRows by remember { mutableStateOf(0) }
    var reloadHeadersChanged by remember { mutableStateOf(false) }
    var unreadableSource by remember { mutableStateOf<TableSource?>(null) }
    var reloadFailure by remember { mutableStateOf<LinkFailure?>(null) }

    // Lien de partage
    var showLinkDialog by remember { mutableStateOf(false) }
    var linkUrl by remember { mutableStateOf("") }
    var linkBusy by remember { mutableStateOf(false) }
    var linkError by remember { mutableStateOf<String?>(null) }

    var newFieldForCol by remember { mutableStateOf<Int?>(null) }
    var newFieldName by remember { mutableStateOf("") }
    var newFieldType by remember { mutableStateOf(FieldType.TEXT) }
    var typeOpen by remember { mutableStateOf(false) }
    var showNewTable by remember { mutableStateOf(false) }
    var newTableName by remember { mutableStateOf("") }

    BackHandler { onClose(totalImported) }

    fun displayName(uri: Uri): String {
        val fromProvider = try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) { null }
        return (fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "fichier")
    }

    fun resetMappingFor(table: TableDef?, allSheets: List<Pair<String, List<List<String>>>>, sheet: String) {
        val data = allSheets.first { it.first == sheet }.second
        val headerIdx = ImportTable.detectHeaderRow(data)
        val headers = data.getOrElse(headerIdx) { emptyList() }.map { it.trim() }
        val sig = ImportTable.signature(headers)
        val w = data.maxOfOrNull { it.size } ?: 0
        val full = (0 until w).map { headers.getOrElse(it) { "" } }
        val saved = table?.let { t -> ImportProfiles2.load(context, t.id, sig)?.filterValues { fid -> t.fields.any { it.id == fid } }?.takeIf { it.isNotEmpty() } }
        val suggested = table?.let { ImportSmart.suggest(it, full, data, headerIdx) } ?: emptyMap()
        sheetName = sheet
        rows = data
        headerLabels = full
        headerRowIndex = headerIdx
        tableWidth = w
        signature = sig
        mapping = saved ?: suggested
    }

    fun loadUri(item: ImportItem, position: Int, preferredSheet: String? = null) {
        loading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val name = item.displayName ?: displayName(item.uri)
                    val isCsv = name.endsWith(".csv", true) || name.endsWith(".tsv", true)
                    val list: List<Pair<String, List<List<String>>>> = if (isCsv) {
                        val text = context.contentResolver.openInputStream(item.uri)?.bufferedReader()?.readText() ?: ""
                        listOf("Feuille 1" to ImportTable.readCsv(text.removePrefix("\uFEFF")))
                    } else {
                        context.contentResolver.openInputStream(item.uri)?.use { ImportTable.readXlsxSheets(it) } ?: emptyList()
                    }.filter { it.second.isNotEmpty() }
                    (item.displayName ?: name) to list
                } catch (e: Exception) {
                    // Ne jamais journaliser l'URI (elle peut porter un jeton de partage).
                    android.util.Log.e("WoImport", "import échoué (${item.kind})", e); null
                }
            }
            loading = false
            if (result == null || result.second.isEmpty()) {
                if (reloadTableId != null) {
                    // Rechargement : ne pas fermer, proposer de re-choisir le fichier au bon endroit.
                    reloadFailure = null
                    unreadableSource = BaseSchema.table(context, reloadTableId)?.source
                        ?: TableSource(item.kind, uri = item.uri.toString(), displayName = item.displayName)
                    return@launch
                }
                AppToast.post("Fichier illisible ou format non supporté")
                val next = position + 1
                if (next < queue.size) { currentIndex = next; loadUri(queue[next], next) } else onClose(totalImported)
                return@launch
            }
            current = item
            currentName = result.first
            sheets = result.second
            val t = ImportTargets.resolve(allTables, tableId)
            if (t != null) tableId = t.id
            readOnlyChoice = if (reloadTableId != null) (t?.readOnly ?: true) else ImportPolicy.defaultReadOnly(item.kind, t)
            importWarnAck = false
            val chosen = preferredSheet?.let { s -> result.second.firstOrNull { it.first == s }?.first }
            if (chosen != null) {
                resetMappingFor(t, result.second, chosen)
                reloadHeadersChanged = reloadTableId != null && t?.source?.signature?.let { it != signature } == true
            } else if (result.second.size == 1) {
                resetMappingFor(t, result.second, result.second.first().first)
                reloadHeadersChanged = reloadTableId != null && t?.source?.signature?.let { it != signature } == true
                if (preferredSheet != null) AppToast.post("Feuille « $preferredSheet » absente : première feuille chargée")
            } else {
                // plusieurs feuilles : l'utilisateur choisit laquelle importer
                rows = null
            }
        }
    }

    fun queueFiles(items: List<ImportItem>) {
        if (items.isEmpty()) { onClose(totalImported); return }
        queue = items; currentIndex = 0; totalImported = 0
        sheets = null; rows = null
        loadUri(items[0], 0)
    }

    // ---- Entrée 1 : fichier local, contrat historique inchangé ----
    val localPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val items = uris.map { ImportItem(it, KIND_LOCAL) }
        val ok = items.filter { ImportNames.supported(displayName(it.uri)) }
        if (ok.isEmpty()) {
            AppToast.post(ImportNames.refusal(items.map { it.displayName ?: displayName(it.uri) }))
            onClose(0)
            return@rememberLauncherForActivityResult
        }
        if (ok.size != uris.size) AppToast.post("Certains fichiers ignorés (format non supporté)")
        queueFiles(ok)
    }

    // ---- Entrée 2 : OneDrive / SharePoint, contrat OPEN_DOCUMENT + permission persistante ----
    val cloudPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode != Activity.RESULT_OK) { onClose(totalImported); return@rememberLauncherForActivityResult }
        val data = res.data ?: run { onClose(totalImported); return@rememberLauncherForActivityResult }
        val uris = buildList {
            val clip = data.clipData
            if (clip != null) for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let { add(it) }
            if (isEmpty()) data.data?.let { add(it) }
        }
        if (uris.isEmpty()) { onClose(totalImported); return@rememberLauncherForActivityResult }
        val items = uris.map { uri ->
            // Échec de persistance ≠ échec d'import : on garde la lecture pour cette session,
            // « Recharger » sera désactivé après redémarrage (cf. état affiché dans Base locale).
            val granted = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.isSuccess
            ImportItem(uri, KIND_SAF, granted)
        }
        val ok = items.filter { ImportNames.supported(it.displayName ?: displayName(it.uri)) }
        if (ok.isEmpty()) {
            AppToast.post(ImportNames.refusal(items.map { it.displayName ?: displayName(it.uri) }))
            onClose(0)
            return@rememberLauncherForActivityResult
        }
        if (ok.any { !it.persistable }) {
            AppToast.post("Permission non conservée pour ce fichier : « Recharger » demandera de le resélectionner après redémarrage")
        }
        queueFiles(ok)
    }

    fun launchCloudPicker(initial: Uri?) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            // DocumentsUI ouvre le dossier contenant l'URI fournie (dossier d'origine au re-pick).
            initial?.let { runCatching { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) } }
        }
        cloudPicker.launch(intent)
    }

    fun startLinkLoad() {
        val raw = linkUrl.trim()
        if (raw.isEmpty()) { linkError = "Colle un lien de partage."; return }
        linkError = null
        linkBusy = true
        scope.launch {
            val res = withContext(Dispatchers.IO) { LinkFetcher.fetch(context, raw) }
            linkBusy = false
            when (res) {
                is LinkFetcher.Result.Ok -> {
                    showLinkDialog = false
                    queueFiles(listOf(ImportItem(Uri.fromFile(res.file), KIND_LINK, false, res.displayName, ImportSource.normalizeShareUrl(raw) ?: raw)))
                }
                is LinkFetcher.Result.Fail -> linkError = res.failure.message
            }
        }
    }

    LaunchedEffect(Unit) {
        // 1) Rechargement depuis la provenance mémorisée (aucun picker).
        val rt = reloadTableId?.let { BaseSchema.table(context, it) }
        if (rt != null) {
            val src = rt.source
            if (src == null) {
                AppToast.post("Cette table n'a pas de source à recharger")
                onClose(0)
                return@LaunchedEffect
            }
            tableId = rt.id
            reloadLocalRows = BaseTable.all(context, rt.id).size
            reloadHeadersChanged = false
            when {
                src.type == KIND_LINK -> {
                    val url = src.url
                    if (url.isNullOrBlank()) {
                        unreadableSource = src
                        return@LaunchedEffect
                    }
                    loading = true
                    val res = withContext(Dispatchers.IO) { LinkFetcher.fetch(context, url) }
                    loading = false
                    when (res) {
                        is LinkFetcher.Result.Ok -> {
                            reloadFailure = null
                            val item = ImportItem(Uri.fromFile(res.file), KIND_LINK, false, res.displayName ?: src.displayName, url)
                            queue = listOf(item); currentIndex = 0
                            loadUri(item, 0, preferredSheet = src.sheetName)
                        }
                        is LinkFetcher.Result.Fail -> {
                            reloadFailure = res.failure
                            unreadableSource = src
                        }
                    }
                }
                !src.uri.isNullOrBlank() -> {
                    val item = ImportItem(Uri.parse(src.uri), KIND_SAF, src.persistable, src.displayName)
                    queue = listOf(item); currentIndex = 0
                    loadUri(item, 0, preferredSheet = src.sheetName)
                }
                else -> unreadableSource = src
            }
            return@LaunchedEffect
        }
        // 2) Import par URI fournie par l'appelant (flux WO) : comportement local inchangé.
        initialUris?.takeIf { it.isNotEmpty() }?.let { ok ->
            queue = ok.map { ImportItem(it, KIND_LOCAL) }; currentIndex = 0; totalImported = 0
            loadUri(queue[0], 0)
        }
    }

    fun goNext() {
        val next = currentIndex + 1
        sheets = null; rows = null
        dupAck = false; showDupGuard = false
        if (next < queue.size) { currentIndex = next; loadUri(queue[next], next) } else onClose(totalImported)
    }

    // ---------- Écran : sélection de fichier ----------
    if (sheets == null && rows == null) {
        unreadableSource?.let { src ->
            AlertDialog(
                onDismissRequest = { unreadableSource = null; onClose(totalImported) },
                title = { Text("Fichier inaccessible") },
                text = {
                    Text(
                        (reloadFailure?.message
                            ?: "Le fichier n'est plus accessible : le compte OneDrive a été mis à jour ou la permission a expiré.")
                            + (src.displayName?.let { "\n\nFichier : $it" } ?: "")
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val initial = src.uri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                        unreadableSource = null
                        launchCloudPicker(initial)
                    }) { Text("Choisir le fichier…") }
                },
                dismissButton = { TextButton(onClick = { unreadableSource = null; onClose(totalImported) }) { Text("Fermer") } },
            )
        }
        if (showLinkDialog) {
            AlertDialog(
                onDismissRequest = { if (!linkBusy) { showLinkDialog = false; linkError = null } },
                title = { Text("Lien de partage") },
                text = {
                    Column {
                        Text("Colle un lien SharePoint/OneDrive ou Google Sheets partagé en lecture à « toute personne disposant du lien ». L'app télécharge une copie pour l'importer ; elle n'écrit jamais dans le classeur.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = linkUrl, onValueChange = { linkUrl = it; linkError = null },
                            singleLine = true, label = { Text("URL du classeur") },
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), linkUrl) })
                        linkError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
                        if (linkBusy) Text("Téléchargement…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                },
                confirmButton = { TextButton(onClick = { startLinkLoad() }, enabled = !linkBusy && linkUrl.isNotBlank()) { Text("Charger") } },
                dismissButton = { TextButton(onClick = { showLinkDialog = false; linkError = null }, enabled = !linkBusy) { Text("Annuler") } },
            )
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(modifier = Modifier.size(48.dp).align(Alignment.Start), onClick = { onClose(totalImported) }) {
                    Icon(Icons.Default.Close, contentDescription = "Fermer")
                }
                Spacer(Modifier.weight(1f))
                Text(if (loading) "Lecture du fichier…" else "Importer un tableur dans la base",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Choisis la provenance du fichier .xlsx / .csv. L'import cible la table de ton choix : tu peux mapper, créer des champs, ou importer toutes les colonnes.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { localPicker.launch("*/*") }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    Text("Fichier local…")
                }
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = { launchCloudPicker(null) }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    Text("OneDrive / SharePoint…")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { linkError = null; showLinkDialog = true }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    Text("Lien de partage…")
                }
                Spacer(Modifier.height(8.dp))
                Text("Le fichier local ne conserve pas de permission : à resélectionner à chaque import. OneDrive / SharePoint conserve un accès pour « Recharger ».",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
            }
        }
        return
    }

    // ---------- Écran : choix de la feuille ----------
    if (rows == null) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(modifier = Modifier.size(48.dp), onClick = { onClose(totalImported) }) { Icon(Icons.Default.Close, contentDescription = "Fermer") }
                    Text("$currentName — ${sheets?.size ?: 0} feuilles", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                Text("Quelle feuille importer ?", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn {
                    items(sheets ?: emptyList()) { (name, data) ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                            val t = currentTable
                            if (t != null) tableId = t.id
                            resetMappingFor(t, sheets!!, name)
                        }) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, fontWeight = FontWeight.SemiBold)
                                    Text("${data.size} lignes · ${data.maxOfOrNull { it.size } ?: 0} colonnes",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ChevronRight, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val currentRows = rows!!
    val table = currentTable
    val fields = table?.fields ?: emptyList()
    val mappedCount = mapping.values.count { it != IGNORE }
    val unmappedCols = (0 until tableWidth).filter { (mapping[it] ?: IGNORE) == IGNORE && currentRows.drop(headerRowIndex + 1).any { r -> r.getOrElse(it) { "" }.isNotBlank() } }

            fun doImport(t: TableDef) {
                val finalMapping = mapping.toMutableMap()
                if (importUnmapped) {
                    unmappedCols.forEach { col ->
                        val label = headerLabels.getOrElse(col) { "" }.ifBlank { "Colonne ${colLetter(col)}" }
                        val existing = BaseSchema.all(context).find { it.id == t.id }?.fields
                            ?.firstOrNull { normHeaderEq(it.label, label) }
                        val created = if (existing != null) null else BaseSchema.addField(context, t.id, label, FieldType.TEXT)
                        created?.refusal?.let { AppToast.post("Colonne « $label » : $it") }
                        val field = existing ?: created?.valueOrNull
                        if (field != null) finalMapping[col] = field.id
                    }
                }
                val clean = finalMapping.filterValues { it != IGNORE }
                // construire les lignes (id champ -> valeur)
                val outRows = currentRows.drop(headerRowIndex + 1)
                    .filter { r -> r.any { it.isNotBlank() } }
                    .map { r ->
                        buildMap {
                            for ((col, fieldId) in clean) {
                                val v = r.getOrElse(col) { "" }.trim()
                                if (v.isNotEmpty()) put(fieldId, v)
                            }
                        }
                    }
                    .filter { it.isNotEmpty() }
                val (added, updated) = BaseTable.upsertByKey(context, BaseSchema.table(context, t.id)!!, outRows)
                ImportProfiles2.save(context, t.id, signature, headerLabels, clean)

                // Provenance + politique de lecture, écrites dans base_schema.json (atomicWrite + .bak).
                // Un import local sur une table liée la DÉTACHE explicitement (provenance effacée) :
                // on ne laisse jamais une provenance cloud sur des lignes d'origine locale.
                val item = current
                val before = BaseSchema.table(context, t.id)
                if (item != null) {
                    if (ImportPolicy.detachesSource(item.kind, before)) {
                        BaseSchema.setSource(context, t.id, null)
                    } else if (item.kind != KIND_LOCAL) {
                        val src = TableSource(
                            type = item.kind,
                            uri = if (item.kind == KIND_SAF) item.uri.toString() else null,
                            url = item.sourceUrl,
                            displayName = currentName.ifBlank { before?.source?.displayName },
                            sheetName = sheetName,
                            signature = signature,
                            lastSyncAt = System.currentTimeMillis(),
                            persistable = item.persistable || before?.source?.persistable == true,
                        )
                        BaseSchema.setSource(context, t.id, src)
                    }
                }
                BaseSchema.setReadOnly(context, t.id, readOnlyChoice)

                tableNonce++
                totalImported += added + updated
                AppToast.post("Table « ${t.label} » : +$added ligne(s), $updated mise(s) à jour")
                goNext()
            }

    // Toute validation passe par ici : garde-fou doublons, puis confirmation explicite si
    // l'import détache une table liée ou lève sa lecture seule (aucune baisse silencieuse).
    fun startImport(t: TableDef) {
        val keyField = t.fields.firstOrNull { it.key }
        val keyMapped = keyField != null && mapping.values.contains(keyField.id)
        // Une table encore vide ne peut rien dupliquer : on ne fait pas confirmer dans le vide.
        val vide = BaseTable.all(context, t.id).isEmpty()
        if (!dupAck && !vide && (keyField == null || !keyMapped)) { showDupGuard = true; return }
        if (!importWarnAck && ImportPolicy.requiresConfirmation(current?.kind ?: KIND_LOCAL, BaseSchema.table(context, t.id), readOnlyChoice)) {
            showImportWarn = true
            return
        }
        doImport(t)
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Import — $currentName", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sheetName.isNotBlank()) Text("Feuille : $sheetName", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(modifier = Modifier.size(48.dp), onClick = { onClose(totalImported) }) { Icon(Icons.Default.Close, contentDescription = "Annuler l'import") }
        }

        // --- Rechargement : jamais silencieux ---
        if (reloadTableId != null) {
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(10.dp)) {
                    Text("Rechargement depuis le fichier", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text("$reloadLocalRows ligne(s) locale(s) seront remplacées après validation du mapping.",
                        style = MaterialTheme.typography.bodySmall)
                    if (reloadHeadersChanged) {
                        Text("Les en-têtes du fichier ont changé : le mapping est à revérifier.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // --- Choix de la table cible (tables libres uniquement) ---
        Text("Table cible", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tables.forEach { t ->
                FilterChip(selected = t.id == table?.id, onClick = {
                    tableId = t.id
                    Prefs.get(context).edit().putString("import_default_table_id", t.id).apply()
                    // La politique de lecture dépend de la table cible : on la recalcule.
                    readOnlyChoice = ImportPolicy.defaultReadOnly(current?.kind ?: KIND_LOCAL, t)
                    importWarnAck = false
                    dupAck = false
                    resetMappingFor(t, sheets ?: listOf(sheetName to currentRows), sheetName)
                }, label = { Text(t.label) })
            }
            FilterChip(selected = false, onClick = { showNewTable = true }, label = { Text("＋ Table") })
        }
        if (table == null) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(ImportTargets.NO_TARGET_HINT, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
            }
        }

        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(
                "Table « ${table?.label ?: "—"} » : $mappedCount/$tableWidth colonne(s) assignée(s), ${unmappedCols.size} non assignée(s). « Ignorer » = colonne non importée.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp)
            )
        }
        Text("${currentRows.size - headerRowIndex - 1} lignes · en-tête ligne ${headerRowIndex + 1}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))

        LazyColumn(Modifier.weight(1f)) {
            items(tableWidth) { col ->
                val fieldKey = mapping[col] ?: IGNORE
                val unmapped = fieldKey == IGNORE
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("${colLetter(col)} — « ${headerLabels.getOrElse(col) { "" }} »",
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            currentRows.drop(headerRowIndex + 1).take(3).joinToString("  |  ") { it.getOrElse(col) { "" } },
                            style = MaterialTheme.typography.bodySmall, maxLines = 2,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                        if (unmapped) Text("non assignée", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    ColumnFieldDropdown(table = table, currentKey = fieldKey, onPick = { key ->
                        if (key == "__new__") { newFieldForCol = col; newFieldName = headerLabels.getOrElse(col) { "" }; newFieldType = FieldType.TEXT }
                        else mapping = mapping.toMutableMap().apply { this[col] = key }
                    })
                }
                HorizontalDivider()
            }
        }

        if (unmappedCols.isNotEmpty()) {
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = importUnmapped, onCheckedChange = { importUnmapped = it })
                Text("Importer aussi les ${unmappedCols.size} colonne(s) non assignée(s) en créant les champs correspondants",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.clickable { importUnmapped = !importUnmapped })
            }
        }

        // --- Lecture seule (persistée dans la table) ---
        Row(Modifier.fillMaxWidth().toggleable(value = readOnlyChoice, onValueChange = { readOnlyChoice = it }).padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = readOnlyChoice, onCheckedChange = null)
            Column {
                Text("Lecture seule", style = MaterialTheme.typography.bodyMedium)
                Text("Aucune saisie dans cette table. L'app ne modifie jamais le classeur.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { goNext() }, modifier = Modifier.weight(1f)) { Text("Ignorer ce fichier") }
            Button(onClick = { table?.let { startImport(it) } }, modifier = Modifier.weight(1f), enabled = table != null) { Text("Importer ${currentRows.size - headerRowIndex - 1} lignes") }
        }
    }

    // --- Garde-fou doublons (ré-import sans clé) ---
    if (showDupGuard) {
        AlertDialog(
            onDismissRequest = { showDupGuard = false },
            title = { Text("Importer sans clé de jointure ?") },
            text = { Text("Cette table n'a pas de champ clé mappé : réimporter ce fichier créera des lignes en double. Continuer quand même ?") },
            confirmButton = { TextButton(onClick = { showDupGuard = false; dupAck = true; table?.let { startImport(it) } }) { Text("Importer quand même") } },
            dismissButton = { TextButton(onClick = { showDupGuard = false }) { Text("Annuler") } },
        )
    }

    // --- Confirmation : détachement d'une table liée / levée de la lecture seule ---
    if (showImportWarn) {
        val warnKind = current?.kind ?: KIND_LOCAL
        val warnTable = BaseSchema.table(context, table?.id ?: "")
        AlertDialog(
            onDismissRequest = { showImportWarn = false },
            title = { Text("Confirmer le changement de provenance") },
            text = { Text(ImportPolicy.confirmationMessage(warnKind, warnTable, readOnlyChoice) ?: "") },
            confirmButton = {
                TextButton(onClick = {
                    showImportWarn = false; importWarnAck = true; table?.let { doImport(it) }
                }) { Text(if (ImportPolicy.detachesSource(warnKind, warnTable)) "Importer et détacher" else "Importer quand même") }
            },
            dismissButton = { TextButton(onClick = { showImportWarn = false }) { Text("Annuler") } },
        )
    }

    // --- Création de champ à la volée ---
    newFieldForCol?.let { col ->
        AlertDialog(
            onDismissRequest = { newFieldForCol = null },
            title = { Text("Nouveau champ dans « ${table?.label} »") },
            text = {
                Column {
                    OutlinedTextField(value = newFieldName, onValueChange = { newFieldName = it },
                        singleLine = true, label = { Text("Libellé du champ") }, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), newFieldName) })
                    Spacer(Modifier.height(8.dp))
                    ExposedDropdownMenuBox(expanded = typeOpen, onExpandedChange = { typeOpen = it }) {
                        OutlinedTextField(value = newFieldType.label, onValueChange = {}, readOnly = true,
                            label = { Text("Type") }, modifier = Modifier.menuAnchor(),
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), newFieldType.label) })
                        ExposedDropdownMenu(expanded = typeOpen, onDismissRequest = { typeOpen = false }) {
                            FieldType.entries.forEach { t ->
                                DropdownMenuItem(text = { Text(t.label) }, onClick = { newFieldType = t; typeOpen = false })
                            }
                        }
                    }
                    Text("Le champ sera ajouté au modèle de la table et réutilisable partout.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val t = table
                    val label = newFieldName.trim()
                    if (t != null && label.isNotEmpty()) {
                        val res = BaseSchema.addField(context, t.id, label, newFieldType)
                        res.refusal?.let { AppToast.post(it) }
                        res.valueOrNull?.let { f -> mapping = mapping.toMutableMap().apply { this[col] = f.id } }
                        tableNonce++
                    }
                    newFieldForCol = null
                }) { Text("Créer et assigner") }
            },
            dismissButton = { TextButton(onClick = { newFieldForCol = null }) { Text("Annuler") } }
        )
    }

    // --- Création de table à la volée ---
    if (showNewTable) {
        AlertDialog(
            onDismissRequest = { showNewTable = false },
            title = { Text("Nouvelle table") },
            text = {
                OutlinedTextField(value = newTableName, onValueChange = { newTableName = it },
                    singleLine = true, label = { Text("Nom (ex. Machines, Contrats…)") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), newTableName) })
            },
            confirmButton = {
                TextButton(onClick = {
                    val t = BaseSchema.addTable(context, newTableName)
                    tableNonce++
                    tableId = t.id
                    sheets?.let { resetMappingFor(t, it, sheetName) }
                    showNewTable = false; newTableName = ""
                }, enabled = newTableName.isNotBlank()) { Text("Créer") }
            },
            dismissButton = { TextButton(onClick = { showNewTable = false }) { Text("Annuler") } }
        )
    }
}

private fun normHeaderEq(a: String, b: String): Boolean {
    fun n(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9]+"), "")
    return n(a) == n(b)
}

/** Dropdown de choix du champ cible d'une colonne. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnFieldDropdown(table: TableDef?, currentKey: String, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    fun match(label: String) = filter.isBlank() || label.lowercase().contains(filter.trim().lowercase())
    val currentLabel = when {
        currentKey == IGNORE -> "— Ignorer —"
        else -> table?.fields?.find { it.id == currentKey }?.label ?: "— Ignorer —"
    }
    Box {
        OutlinedButton(onClick = { filter = ""; expanded = true }, enabled = table != null) {
            Text(currentLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Même règle que le choix de source des modèles : largeur qui suit l'écran (320 à 560 dp).
        // Un menu laissé à la largeur de son contenu tronquait les intitulés de champ longs.
        val menuWidth = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp * 0.92f)
            .coerceIn(320.dp, 560.dp)
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 380.dp).width(menuWidth)) {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it }, singleLine = true,
                    placeholder = { Text("Rechercher un champ…") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), filter) })
                DropdownMenuItem(text = { Text("— Ignorer —") }, onClick = { onPick(IGNORE); expanded = false })
                (table?.fields ?: emptyList()).filter { match(it.label) }.forEach { f ->
                    DropdownMenuItem(
                        text = { Text(f.label + if (f.key) " 🔑" else "") },
                        onClick = { onPick(f.id); expanded = false },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("＋ Nouveau champ…", color = MaterialTheme.colorScheme.primary) },
                    onClick = { onPick("__new__"); expanded = false },
                )
            }
        }
    }
}
