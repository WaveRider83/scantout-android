package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Rayons

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Toast maison : chip discrète en haut, une seule à la fois, auto-effacement 2 s. Remplace Toast.makeText. */
object AppToast {
    data class Msg(val id: Long, val text: String, val saveIcon: Boolean = false)

    private val _state = MutableStateFlow<Msg?>(null)
    val state: StateFlow<Msg?> = _state
    private var counter = 0L

    fun post(text: String, saveIcon: Boolean = false) {
        synchronized(this) { counter += 1 }
        _state.value = Msg(counter, text, saveIcon)
    }

    fun dismiss(id: Long) {
        if (_state.value?.id == id) _state.value = null
    }
}

@Composable
fun AppToastHost() {
    val msg by produceState<AppToast.Msg?>(initialValue = null) { AppToast.state.collect { value = it } }
    Box(
        modifier = Modifier.padding(top = 64.dp, start = 12.dp, end = 24.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        msg?.let { m ->
            LaunchedEffect(m.id) {
                delay(2000)
                AppToast.dismiss(m.id)
            }
            AnimatedVisibility(
                visible = true,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut() + slideOutVertically { -it },
            ) {
                Box(
                    modifier = Modifier
                        .clip(Rayons.Pill)
                        .background(Color(0xD90A0E1A))
                        .clickable { AppToast.dismiss(m.id) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .widthIn(max = 340.dp),
                ) {
                    Text(m.text, style = MaterialTheme.typography.bodySmall, color = Color(0xFFECEFF8))
                }
            }
        }
    }
}
