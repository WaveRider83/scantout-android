package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Rayons

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Avancement d'une préparation de partage (archive ZIP, lot du groupe, PDF).
 *
 * Le dialogue de partage se ferme dès que le travail démarre et le sélecteur système n'ouvre
 * qu'une fois le fichier prêt : sans cet état, l'écran redevient muet pendant la préparation d'une
 * archive de 110 Mo. Total = 0 → avancement indéterminé (travail dont on ne connaît pas le nombre
 * d'étapes : génération PDF, compression).
 *
 * Un seul travail à la fois : `start` remplace l'état précédent, `stop` l'efface. Rien n'est
 * affiché si aucun travail n'est en cours.
 */
object ShareProgress {
    data class State(val id: Long, val etape: String, val done: Int, val total: Int) {
        val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state
    private var counter = 0L

    fun start(etape: String, total: Int = 0) {
        synchronized(this) { counter += 1 }
        _state.value = State(counter, etape, 0, total.coerceAtLeast(0))
    }

    fun update(done: Int, etape: String? = null, total: Int? = null) {
        val cur = _state.value ?: return
        _state.value = cur.copy(
            etape = etape ?: cur.etape,
            done = done.coerceAtLeast(0),
            total = total ?: cur.total,
        )
    }

    fun stop() {
        _state.value = null
    }
}

/** Bandeau d'avancement : sous la barre d'état, même position que les messages [AppToast]. */
@Composable
fun ShareProgressHost() {
    val st by produceState<ShareProgress.State?>(initialValue = null) { ShareProgress.state.collect { value = it } }
    Box(
        modifier = Modifier.padding(top = 64.dp, start = 12.dp, end = 24.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        AnimatedVisibility(visible = st != null, enter = fadeIn(), exit = fadeOut()) {
            val s = st ?: return@AnimatedVisibility
            Column(
                modifier = Modifier
                    .clip(Rayons.Medium)
                    .background(Color(0xE60A0E1A))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .widthIn(max = 340.dp),
            ) {
                Text(
                    if (s.total > 0) "${s.etape} · ${s.done}/${s.total}" else s.etape,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFECEFF8),
                )
                Spacer(Modifier.height(6.dp))
                val f = s.fraction
                if (f != null) {
                    LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().height(4.dp))
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp))
                }
            }
        }
    }
}
