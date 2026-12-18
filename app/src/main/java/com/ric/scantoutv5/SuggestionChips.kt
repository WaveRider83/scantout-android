package com.ric.scantoutv5

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Suggestions de nommage : flux de tuiles (FlowRow, gap 6dp) dont la largeur suit le contenu —
 * un identifiant OCR de 15-17 caractères n'est jamais coupé — avec icône de source à gauche
 * (◆ OCR / ■ groupe / ● récent). Au-delà de 8 entrées la tuile « +N » ferme le flux : un tap
 * déplie la liste complète (défilement vertical), un tap sur « réduire » replie.
 * Sélecteur segmenté Pertinence · A→Z · Récent · Branche, mémorisé par contexte de champ
 * ([rememberKey]). Tap = appliquer, appui long = copier dans le presse-papier ; l'icône
 * presse-papier en bout de chaque tuile copie aussi (choix explicite : le bouton reste visible).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SuggestionChips(
    suggestions: List<Suggestion>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    rememberKey: String = "generic",
) {
    if (suggestions.isEmpty()) return
    var modeIdx by rememberSaveable(rememberKey) { mutableIntStateOf(0) }
    var expanded by rememberSaveable(rememberKey) { mutableStateOf(false) }

    val shown = remember(suggestions, modeIdx) {
        when (modeIdx) {
            // A→Z
            1 -> suggestions.sortedBy { it.text.lowercase() }
            // Récent = inverse de l'ordre fourni par l'appelant
            2 -> suggestions.asReversed()
            // Branche = OCR + groupes explicites (on écarte le repli / l'index global)
            3 -> suggestions.filter { it.source != SuggestionSource.RECENT }
            else -> suggestions
        }
    }
    // Compact : tuiles de 32 dp, gouttière de 4 dp → deux rangées tiennent en 68 dp. Le flux est
    // borné à cette hauteur et découpé proprement : les suggestions ne prennent jamais la moitié
    // du dialogue (demande Ric 18/12). « +N » déplie pour voir la suite.
    val collapsedMax = 4
    val tileHeight = 32.dp
    val gap = 4.dp
    val cells: List<Cell> = when {
        expanded && shown.size > collapsedMax ->
            // « réduire » reste à la place de la tuile « +N » : second tap = repli, sans défiler
            shown.take(collapsedMax - 1).map { Cell.Item(it) } + Cell.Less +
                shown.drop(collapsedMax - 1).map { Cell.Item(it) }
        expanded -> shown.map { Cell.Item(it) }
        shown.size > collapsedMax ->
            shown.take(collapsedMax - 1).map { Cell.Item(it) } + Cell.More(shown.size - (collapsedMax - 1))
        else -> shown.map { Cell.Item(it) }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "SUGGESTIONS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            ModeSelector(selected = modeIdx, onSelect = { modeIdx = it })
        }
        // Le sélecteur reste rendu même si le mode courant ne remonte rien : sinon « Branche »
        // sur une liste 100 % récente laisserait l'utilisateur coincé sans moyen de revenir.
        if (shown.isEmpty()) {
            Text(
                "Aucune suggestion de branche",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            )
        } else {
            // Flux de tuiles : chaque tuile prend la largeur de son contenu (les identifiants
            // OCR de 15-17 caractères ne doivent jamais être coupés), ellipsis au-delà du max.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val maxTileWidth = maxWidth
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (expanded) Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())
                            // Replié : DEUX rangées au maximum, le reste passe par « +N ».
                            else Modifier.heightIn(max = tileHeight * 2 + gap).clipToBounds()
                        ),
                ) {
                    cells.forEach { cell ->
                        when (cell) {
                            is Cell.Item -> SuggestionTile(cell.value, onPick, maxTileWidth, tileHeight)
                            is Cell.More -> MoreTile("+${cell.count}", maxTileWidth, tileHeight) { expanded = true }
                            Cell.Less -> MoreTile("réduire ▴", maxTileWidth, tileHeight) { expanded = false }
                        }
                    }
                }
            }
        }
    }
}

/** Compatibilité des appelants qui ne portent pas encore de source (écrans WO, hors périmètre v2). */
@Composable
fun SuggestionChips(
    suggestions: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    SuggestionChips(
        suggestions = suggestions.map { Suggestion(it, SuggestionSource.RECENT) },
        onPick = onPick,
        modifier = modifier,
        rememberKey = "compat",
    )
}

private sealed interface Cell {
    data class Item(val value: Suggestion) : Cell
    data class More(val count: Int) : Cell
    data object Less : Cell
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionTile(s: Suggestion, onPick: (String) -> Unit, maxWidth: Dp, tileHeight: Dp) {
    val context = LocalContext.current
    val tint = when (s.source) {
        SuggestionSource.OCR -> MaterialTheme.colorScheme.primary
        SuggestionSource.GROUP -> MaterialTheme.colorScheme.tertiary
        SuggestionSource.RECENT -> MaterialTheme.colorScheme.secondary
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(min = 44.dp, max = maxWidth)
            .height(tileHeight)
            .clip(RoundedCornerShape(9.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClick = { onPick(s.text) },
                onLongClick = { copyToClipboard(context, s.text) },
            )
            .padding(horizontal = 7.dp),
    ) {
        Text(
            when (s.source) {
                SuggestionSource.OCR -> "◆"
                SuggestionSource.GROUP -> "■"
                SuggestionSource.RECENT -> "●"
            },
            color = tint,
            fontSize = 10.sp,
            maxLines = 1,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            s.text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            // poids SANS remplissage : le libellé cède la place à l'icône copier, qui reste
            // toujours visible en bout de tuile (choix explicite de Ric, en plus de l'appui long).
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(3.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable { copyToClipboard(context, s.text) },
        ) {
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = "Copier ${s.text}",
                modifier = Modifier.size(13.dp),
                tint = tint.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun MoreTile(label: String, maxWidth: Dp, tileHeight: Dp, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .widthIn(min = 44.dp, max = maxWidth)
            .height(tileHeight)
            .clip(RoundedCornerShape(9.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
    ) {
        Text(
            label,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ModeSelector(selected: Int, onSelect: (Int) -> Unit) {
    val modes = listOf("Pertinence", "A→Z", "Récent", "Branche")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(2.dp),
    ) {
        modes.forEachIndexed { i, label ->
            val on = i == selected
            Text(
                label,
                fontSize = 10.sp,
                maxLines = 1,
                softWrap = false,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 7.dp, vertical = 4.dp),
            )
        }
    }
}

/** Copie un texte dans le presse-papier + toast discret. */
fun copyToClipboard(context: android.content.Context, text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("suggestion", text))
    AppToast.post("Copié : ${text.take(40)}")
}
