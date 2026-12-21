package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Rayons

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Édition d'un modèle de fiche.
 *
 * Les champs se réordonnent au glisser-déposer (appui long puis déplacement) ; l'ordre est
 * mémorisé immédiatement et fixe aussi bien l'affichage que l'ordre des colonnes en sortie
 * Word/Excel.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FicheModelSheet(
    modelId: String,
    onDismiss: () -> Unit,
    onChanged: () -> Unit = {},
) {
    val ctx = LocalContext.current
    var rev by remember { mutableStateOf(0) }
    // La feuille règle les DEUX modèles de base : le format de sortie de la fiche de groupe et
    // celui de la fiche de capture se règlent ici et nulle part ailleurs.
    var editId by remember(modelId) { mutableStateOf(modelId) }
    val model = remember(editId, rev) { FicheModelStore.byId(ctx, editId) }

    if (model == null) {
        onDismiss()
        return
    }

    val rowHeight = 52.dp
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { rowHeight.toPx() }
    var order by remember(model.id, rev) { mutableStateOf(model.fields) }
    var dragIndex by remember { mutableStateOf(-1) }
    var dragOffset by remember { mutableStateOf(0f) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(model.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (model.builtin) "Modèle de base · éditable" else "Modèle réutilisable",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    FicheModelStore.DEFAULT_GROUP_ID to "Fiche groupe",
                    FicheModelStore.DEFAULT_CAPTURE_ID to "Fiche capture",
                ).forEach { (id, label) ->
                    FilterChip(
                        selected = editId == id,
                        onClick = {
                            if (editId != id) {
                                editId = id
                                order = FicheModelStore.byId(ctx, id)?.fields ?: emptyList()
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            Text(
                "Champs · appui long puis glisser pour réordonner",
                style = MaterialTheme.typography.labelMedium,
            )
            Spacer(Modifier.height(6.dp))

            Column(Modifier.fillMaxWidth()) {
                order.forEachIndexed { i, f ->
                    val dragging = i == dragIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeight)
                            .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                            .background(
                                if (dragging) MaterialTheme.colorScheme.surfaceVariant
                                else androidx.compose.ui.graphics.Color.Transparent,
                                Rayons.Small,
                            )
                            .pointerInput(order, i) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { dragIndex = i; dragOffset = 0f },
                                    onDragEnd = {
                                        dragIndex = -1
                                        dragOffset = 0f
                                        onChanged()
                                    },
                                    onDragCancel = { dragIndex = -1; dragOffset = 0f },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                        val shift = (dragOffset / rowPx).roundToInt()
                                        val from = dragIndex
                                        if (from >= 0 && shift != 0) {
                                            val to = (from + shift).coerceIn(0, order.size - 1)
                                            if (to != from) {
                                                FicheModelStore.moveField(ctx, model.id, from, to)
                                                order = FicheModelStore.byId(ctx, model.id)?.fields ?: order
                                                dragIndex = to
                                                dragOffset -= shift * rowPx
                                            }
                                        }
                                    },
                                )
                            }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.DragHandle, null,
                            Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                when (f.kind) {
                                    FicheModelStore.KIND_NOTE -> "note"
                                    FicheModelStore.KIND_FREE -> "champ libre · saisi sur la fiche"
                                    else -> "recherche base · ${f.source}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        if (f.source == model.primary) {
                            Icon(
                                Icons.Outlined.Star, "Champ principal",
                                Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            TextButton(onClick = {
                                FicheModelStore.setPrimary(ctx, model.id, f.source)
                                rev++
                                onChanged()
                            }) { Text("principal", fontSize = 11.sp) }
                        }
                        TextButton(onClick = {
                            FicheModelStore.removeField(ctx, model.id, f.source, f.kind)
                            rev++
                            onChanged()
                        }) { Text("✕", fontSize = 12.sp) }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            var addOpen by remember { mutableStateOf(false) }
            // Un champ ajouté est soit LIÉ (il vient d'une table de la base), soit LIBRE (intitulé
            // et valeur saisis à la main, valeur propre à ce groupe).
            var freeOpen by remember { mutableStateOf(false) }
            var freeName by remember { mutableStateOf("") }
            OutlinedButton(onClick = { addOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("+ Ajouter un champ")
            }
            if (addOpen) {
                // On ne choisit que parmi les sources QUI EXISTENT : un nom libre ne serait relié
                // à rien, ni à la base ni à un champ personnalisé.
                // Sources proposées : la table par défaut, les champs personnalisés, ET les
                // colonnes des autres tables de la base — c'est là que vivent les imports
                // (serial, install date, shipment…).
                val sources = remember(model.id) {
                    val custom = runCatching { com.ric.scantoutv5.wo.CustomFields.list(ctx) }
                        .getOrDefault(emptyList())
                        .map { com.ric.scantoutv5.wo.FieldSource(it.id, it.label, "Personnalisé") }
                    val autres = runCatching { com.ric.scantoutv5.wo.BaseSchema.all(ctx) }
                        .getOrDefault(emptyList())
                        .flatMap { t ->
                            t.fields.map { f ->
                                com.ric.scantoutv5.wo.FieldSource(
                                    f.id,
                                    f.label.ifBlank { f.id },
                                    "Table ${t.label}",
                                )
                            }
                        }
                    (com.ric.scantoutv5.wo.TemplateSources.ALL + custom + autres)
                        .distinctBy { it.id + "|" + it.group }
                }
                val known = sources.map { it.id }.toSet()
                AlertDialog(
                    onDismissRequest = { addOpen = false },
                    title = { Text("Ajouter un champ") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            sources.forEach { src ->
                                val deja = order.any {
                                    it.source == src.id && it.kind == FicheModelStore.KIND_BASE &&
                                        it.table == src.group.removePrefix("Table ").takeIf { _ -> src.group.startsWith("Table ") }
                                }
                                Text(
                                    "${src.label}  ·  ${src.group}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (deja) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !deja) {
                                            val ok = FicheModelStore.addField(
                                                ctx, model.id,
                                                FicheModelStore.Field(
                                                    src.id, src.label, FicheModelStore.KIND_BASE,
                                                    table = src.group.removePrefix("Table ").takeIf {
                                                        src.group.startsWith("Table ")
                                                    },
                                                ),
                                                known,
                                            )
                                            AppToast.post(
                                                if (ok) "Champ ajouté : ${src.label}"
                                                else "Déjà dans le modèle : ${src.label}"
                                            )
                                            addOpen = false
                                            rev++
                                            order = FicheModelStore.byId(ctx, model.id)?.fields ?: order
                                            onChanged()
                                        }
                                        .padding(vertical = 10.dp),
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            // Un champ libre ne se choisit pas dans la base : c'est un intitulé
                            // inventé, dont la valeur se tape sur la fiche du groupe.
                            addOpen = false
                            freeName = ""
                            freeOpen = true
                        }) { Text("+ Champ libre") }
                    },
                    dismissButton = { TextButton(onClick = { addOpen = false }) { Text("Fermer") } },
                )
            }
            if (freeOpen) {
                AlertDialog(
                    onDismissRequest = { freeOpen = false },
                    title = { Text("Nouveau champ libre") },
                    text = {
                        Column {
                            Text(
                                "L'intitulé du champ ; la valeur se saisira sur la fiche du groupe.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = freeName,
                                onValueChange = { freeName = it },
                                singleLine = true,
                                label = { Text("Intitulé du champ") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = freeName.isNotBlank(),
                            onClick = {
                                val label = freeName.trim()
                                val src = "libre_" + label.lowercase()
                                    .replace(Regex("[^a-z0-9]+"), "_").trim('_')
                                val ok = FicheModelStore.addField(
                                    ctx, model.id,
                                    FicheModelStore.Field(src.ifBlank { "libre" }, label, FicheModelStore.KIND_FREE),
                                    emptySet(),
                                )
                                AppToast.post(
                                    if (ok) "Champ libre ajouté : $label"
                                    else "Déjà dans le modèle : $label"
                                )
                                freeOpen = false
                                rev++
                                order = FicheModelStore.byId(ctx, model.id)?.fields ?: order
                                onChanged()
                            },
                        ) { Text("Ajouter") }
                    },
                    dismissButton = { TextButton(onClick = { freeOpen = false }) { Text("Annuler") } },
                )
            }

            // Où enregistrer les AUTRES numéros lus dans un groupe (sonde, accessoire…).
            // C'est le seul endroit qui autorise une écriture dans une table : sans table et sans
            // champs désignés, l'app ne propose rien. Aucun nom de table n'est écrit dans le code.
            if (model.kind == FicheModelStore.KIND_GROUP) {
                var subOpen by remember { mutableStateOf(false) }
                var addOpen by remember { mutableStateOf(false) }
                var pickSrc by remember { mutableStateOf<String?>(null) }  // champ en attente de source
                val tables = remember(rev) { com.ric.scantoutv5.wo.BaseSchema.all(ctx) }
                val rule = FicheModelStore.byId(ctx, model.id)?.sub
                val table = rule?.let { r -> tables.firstOrNull { it.id == r.tableId } }
                fun put(rule2: FicheModelStore.SubRule?) {
                    FicheModelStore.setSubRule(ctx, model.id, rule2)
                    rev++; onChanged()
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Autres numéros lus dans un groupe",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        table?.label ?: "Aucune — ces numéros restent de simples constats",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        color = if (rule == null) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(onClick = { subOpen = true }) { Text("Table") }
                }
                if (rule != null && table != null) {
                    // Le remplissage se règle champ par champ : à gauche une colonne RÉELLE de la
                    // table, à droite ce qui l'alimente. Aucun libellé de champ n'est connu du code.
                    rule.fill.forEach { (champ, source) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(champ, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                Text(
                                    FicheModelStore.sourceLabel(source),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            // La machine est le but de l'opération : son champ ne se retire pas.
                            if (source != FicheModelStore.SRC_MACHINE) {
                                TextButton(onClick = {
                                    put(FicheModelStore.SubRule(rule.tableId, rule.fill - champ))
                                }) { Text("Retirer") }
                            }
                        }
                    }
                    TextButton(onClick = { addOpen = true }) { Text("+ Champ à remplir") }
                }
                if (addOpen) {
                    AlertDialog(
                        onDismissRequest = { addOpen = false },
                        title = { Text("Champ à remplir") },
                        text = {
                            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                table?.fields?.forEach { f ->
                                    val deja = rule?.fill?.containsKey(f.label) == true
                                    if (!deja) {
                                        TextButton(onClick = {
                                            addOpen = false
                                            pickSrc = f.label
                                        }) { Text(f.label) }
                                    }
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = { TextButton(onClick = { addOpen = false }) { Text("Fermer") } },
                    )
                }
                if (pickSrc != null) {
                    AlertDialog(
                        onDismissRequest = { pickSrc = null },
                        title = { Text("Alimenter « ${pickSrc} » avec…") },
                        text = {
                            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                FicheModelStore.SOURCES.forEach { (key, label) ->
                                    TextButton(onClick = {
                                        val champ = pickSrc!!
                                        // Une source ne pilote qu'une colonne : elle est retirée de
                                        // celle qui la portait déjà.
                                        val base = (rule?.fill ?: emptyMap())
                                            .filterValues { it != key }
                                        pickSrc = null
                                        if (rule != null) {
                                            put(FicheModelStore.SubRule(
                                                rule.tableId, base + (champ to key),
                                            ))
                                        }
                                    }) { Text(label) }
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = { TextButton(onClick = { pickSrc = null }) { Text("Fermer") } },
                    )
                }
                if (subOpen) {
                    AlertDialog(
                        onDismissRequest = { subOpen = false },
                        title = { Text("Enregistrer les autres numéros dans…") },
                        text = {
                            Column {
                                TextButton(onClick = { subOpen = false; put(null) }) { Text("Aucune table") }
                                tables.filterNot { it.auto || it.readOnly }.forEach { t ->
                                    TextButton(onClick = {
                                        subOpen = false
                                        // Règle de départ : le premier champ de la table reçoit le
                                        // GTIN, et le champ qui porte le nom « SN » reçoit la machine.
                                        // Tout se change ensuite, champ par champ.
                                        val idL = t.fields.firstOrNull {
                                            it.label.contains("gtin", true) || it.label.contains("code", true)
                                        }?.label ?: t.fields.firstOrNull()?.label.orEmpty()
                                        val mL = t.fields.firstOrNull { it.label.equals("SN", true) }?.label
                                            ?: t.fields.firstOrNull()?.label.orEmpty()
                                        if (idL.isNotBlank() && mL.isNotBlank()) {
                                            put(FicheModelStore.SubRule(
                                                t.id,
                                                linkedMapOf(
                                                    idL to FicheModelStore.SRC_GTIN,
                                                    mL to FicheModelStore.SRC_MACHINE,
                                                ),
                                            ))
                                        }
                                    }) { Text("${t.label} — ${t.fields.size} champ(s)") }
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = { TextButton(onClick = { subOpen = false }) { Text("Fermer") } },
                    )
                }
            }

            if (order.isEmpty()) {
                Text(
                    "Aucun champ : ajoute-en un pour que la fiche affiche quelque chose.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
