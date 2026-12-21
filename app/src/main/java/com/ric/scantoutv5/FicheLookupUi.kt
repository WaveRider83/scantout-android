package com.ric.scantoutv5

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ric.scantoutv5.theme.Couleur
import com.ric.scantoutv5.wo.BaseSchema
import com.ric.scantoutv5.wo.CustomFields
import com.ric.scantoutv5.wo.FieldSource
import com.ric.scantoutv5.wo.FicheMachine
import com.ric.scantoutv5.wo.FichesMachines
import com.ric.scantoutv5.wo.TemplateSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Suggestion de valeur pour le champ lié : [value] est cherché dans la base, [label] dit ce qu'il retrouve. */
data class FicheLookupSuggestion(val value: String, val label: String)

/**
 * Résultat du bloc « Rechercher par », remonté à l'appelant (fiche capture comme fiche groupe).
 * [free] : valeurs libres du groupe ; [shown] : champs du modèle renseignés depuis
 * l'enregistrement retrouvé (hors champ principal et champs libres).
 */
data class FicheLookupResult(
    val field: FieldSource?,
    val valueTrim: String,
    val hit: FicheMachine?,
    val checked: Boolean,
    val free: Map<String, String>,
    val shown: List<FicheValues.Value>,
)

/**
 * Sources proposées à « Rechercher par » : les champs liés du modèle courant, puis les mêmes
 * sources de base que le dialogue « + Ajouter un champ » (modèle, champs personnalisés,
 * colonnes des tables) — sans doublon, ordre conservé.
 */
internal fun ficheLookupSources(ctx: Context, model: FicheModelStore.Model?): List<FieldSource> {
    val duModele = model?.fields.orEmpty()
        .filter { it.kind == FicheModelStore.KIND_BASE }
        .map { FieldSource(it.source, it.label, "Modèle") }
    val custom = runCatching { CustomFields.list(ctx) }
        .getOrDefault(emptyList())
        .map { FieldSource(it.id, it.label, "Personnalisé") }
    val autres = runCatching { BaseSchema.all(ctx) }
        .getOrDefault(emptyList())
        .flatMap { t ->
            t.fields.map { f -> FieldSource(f.id, f.label.ifBlank { f.id }, "Table ${t.label}") }
        }
    return (duModele + TemplateSources.ALL + custom + autres).distinctBy { it.id }
}

/**
 * Bloc « Rechercher par » partagé entre la fiche capture ([FicheCaptureSection]) et la fiche
 * groupe ([GroupEditScreen]) : champ lié sélectionnable parmi toutes les sources de base
 * (« Rechercher par »), champ « Valeur », recherche de l'enregistrement (par SN ou par champ),
 * suggestions de valeurs (OCR + valeurs du groupe, filtrées par la base : seuls les candidats
 * qui retrouvent un enregistrement sont proposés ; max 6 ; tap = remplit + recherche).
 *
 * N'ÉMET QUE les nœuds du bloc (ligne « Rechercher par », champ « Valeur », suggestions,
 * message « Aucun enregistrement ») : à appeler directement dans le Column de la fiche pour
 * garder l'espacement et l'ordre de l'écran hôte. Les champs du modèle retrouvés sont dans
 * [FicheLookupResult.shown], rendus par [FicheShownRows].
 *
 * @param persistKey clé de persistance du champ lié ([Settings.ficheLookupField]) :
 *   [FicheLookupKeys.groupe] côté fiche groupe, [FicheLookupKeys.capture] côté fiche capture.
 * @param resetKey change quand la fiche change de sujet (fichier / groupe) : réinitialise la valeur.
 * @param sn pré-remplit « Valeur » quand le champ lié est « sn ».
 * @param rev incrémenté quand les sources ou le modèle changent (relance sources + recherche).
 * @param freeKey clé des valeurs libres ([FicheFreeValues.of]).
 * @param suggestKey clé des suggestions (groupe de la capture / groupe) en plus de [resetKey].
 * @param ocrKey change quand le texte OCR disponible change : relance les suggestions.
 * @param ocrText texte OCR lu à la demande (IO), hors composition.
 * @param groupValues valeurs du groupe (SN lié/détecté, nom, notes, fiche NDF, champs libres…)
 *   lues à la demande (IO), hors composition.
 */
@Composable
internal fun FicheLookupBlock(
    model: FicheModelStore.Model?,
    persistKey: String,
    resetKey: Any?,
    sn: String?,
    rev: Int,
    freeKey: String?,
    suggestKey: Any? = null,
    ocrKey: Any? = null,
    ocrText: () -> String?,
    groupValues: () -> List<String>,
): FicheLookupResult {
    val ctx = LocalContext.current
    var lookupMenuOpen by remember { mutableStateOf(false) }
    val lookupSources = remember(model, rev) { ficheLookupSources(ctx, model) }
    var lookupSource by remember(persistKey, rev) {
        mutableStateOf(
            Settings.ficheLookupField(ctx, persistKey)?.takeIf { s -> lookupSources.any { it.id == s } }
                ?: lookupSources.firstOrNull { it.id == "sn" }?.id
                ?: lookupSources.firstOrNull()?.id
        )
    }
    val lookupField = lookupSources.firstOrNull { it.id == lookupSource } ?: lookupSources.firstOrNull()
    var lookupValue by remember(resetKey, lookupField?.id, sn) {
        mutableStateOf(if (lookupField?.id == "sn") sn.orEmpty() else "")
    }
    val lookupValueTrim = lookupValue.trim()
    var lookup by remember { mutableStateOf<FicheMachine?>(null) }
    var lookupChecked by remember { mutableStateOf(false) }
    LaunchedEffect(lookupField?.id, lookupValueTrim, rev) {
        lookupChecked = false
        lookup = if (lookupValueTrim.isEmpty()) null else withContext(Dispatchers.IO) {
            runCatching {
                if (lookupField?.id == "sn") FichesMachines.findBySn(ctx, lookupValueTrim)
                else FichesMachines.findByField(ctx, lookupField?.id.orEmpty(), lookupValueTrim)
            }.getOrNull()
        }
        lookupChecked = true
    }
    // Sn retenu pour la résolution : celui de l'enregistrement trouvé, ou la valeur tapée si on
    // cherche par SN (comportement historique : le SN affiché même absent de la base).
    val effectiveSn = lookup?.sn?.takeIf { it.isNotBlank() }
        ?: if (lookupField?.id == "sn") lookupValueTrim.takeIf { it.isNotEmpty() } else null
    val free = remember(freeKey, rev) { FicheFreeValues.of(ctx, freeKey) }
    val values = remember(model, effectiveSn, lookup, free, rev) {
        FicheExport.valuesFor(ctx, model, effectiveSn, lookup, free)
    }
    // Suggestions de valeurs pour le champ lié (« Valeur ») : OCR de la capture (ou de toutes les
    // pages du groupe) + valeurs du groupe (SN, fiche, fiche NDF, nom, champs libres), filtrées
    // par la base — un candidat qui ne retrouve aucun enregistrement n'est pas proposé.
    var lookupSuggestions by remember { mutableStateOf<List<FicheLookupSuggestion>>(emptyList()) }
    LaunchedEffect(lookupField?.id, resetKey, suggestKey, ocrKey, rev, lookup) {
        val fid = lookupField?.id
        if (fid == null) {
            lookupSuggestions = emptyList()
            return@LaunchedEffect
        }
        lookupSuggestions = withContext(Dispatchers.IO) {
            runCatching {
                val gv = ArrayList<String>()
                gv.addAll(groupValues())
                // Champs de la fiche déjà lus (base) et champs libres.
                values.forEach { v -> v.text?.takeIf { it.isNotBlank() }?.let { gv.add(it) } }
                free.values.forEach { if (it.isNotBlank()) gv.add(it) }
                val raw = FicheLookup.candidates(ocrText(), gv.distinct(), fid)
                // Une seule lecture de la base pour tous les candidats (mêmes résultats que
                // findBySn / findByField pris un par un).
                val hits = runCatching {
                    if (fid == "sn") FichesMachines.bySns(ctx, raw)
                    else FichesMachines.byField(ctx, fid, raw)
                }.getOrDefault(emptyMap())
                val out = ArrayList<FicheLookupSuggestion>()
                for (c in raw) {
                    if (out.size >= 6) break
                    val hit = hits[c] ?: continue
                    val label = listOf(hit.name, hit.modele, hit.sn).firstOrNull { it.isNotBlank() }.orEmpty()
                    out.add(FicheLookupSuggestion(c, label))
                }
                out
            }.getOrDefault(emptyList())
        }
    }
    val kindOf = { src: String -> model?.fields?.firstOrNull { it.source == src }?.kind }
    val shown = values.filter {
        it.source != "sn" && it.text != null && kindOf(it.source) != FicheModelStore.KIND_FREE
    }
    if (lookupField != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Rechercher par", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
            Box {
                TextButton(onClick = { lookupMenuOpen = true }, modifier = Modifier.heightIn(min = 40.dp)) {
                    Text(
                        lookupField.label, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        Icons.Outlined.KeyboardArrowDown, contentDescription = "Choisir le champ lié",
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(expanded = lookupMenuOpen, onDismissRequest = { lookupMenuOpen = false }) {
                    lookupSources.forEach { f ->
                        DropdownMenuItem(
                            text = { Text(f.label) },
                            leadingIcon = if (f.id == lookupField.id) {
                                {
                                    Icon(
                                        Icons.Outlined.Check, contentDescription = null,
                                        modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            } else null,
                            onClick = {
                                lookupMenuOpen = false
                                if (f.id != lookupSource) {
                                    lookupSource = f.id
                                    Settings.setFicheLookupField(ctx, persistKey, f.id)
                                    lookupValue = if (f.id == "sn") sn.orEmpty() else ""
                                }
                            },
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            value = lookupValue,
            onValueChange = { lookupValue = it },
            label = { Text("Valeur (${lookupField.label})") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth(),
        )
        if (lookupSuggestions.isNotEmpty()) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "Suggestions", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    lookupSuggestions.forEach { s ->
                        OutlinedButton(
                            onClick = { lookupValue = s.value },
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 40.dp),
                        ) {
                            Text(
                                if (s.label.isBlank()) s.value else "${s.value} → ${s.label}",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        if (lookupChecked && lookupValueTrim.isNotEmpty() && lookup == null) {
            Text(
                "Aucun enregistrement pour ${lookupField.label} = $lookupValueTrim",
                style = MaterialTheme.typography.labelSmall,
                color = Couleur.warning,
                modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
            )
        }
    }
    return FicheLookupResult(lookupField, lookupValueTrim, lookup, lookupChecked, free, shown)
}

/**
 * Champs du modèle retrouvés depuis l'enregistrement de la base : une ligne compacte par champ
 * renseigné (libellé à gauche, valeur à droite) — même présentation sur les deux fiches.
 */
@Composable
internal fun FicheShownRows(shown: List<FicheValues.Value>) {
    shown.forEach { v ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                v.label, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.42f),
            )
            Text(
                v.text.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.58f),
            )
        }
    }
}
