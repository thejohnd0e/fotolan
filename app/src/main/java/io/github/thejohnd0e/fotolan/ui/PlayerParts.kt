package io.github.thejohnd0e.fotolan.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.thejohnd0e.fotolan.R
import kotlinx.coroutines.delay

/** A play or pause sign that shows for a moment after the slideshow is switched on or off. */
class Flash(val play: Boolean)

@Composable
fun PlayFlash(flash: Flash?) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(flash) {
        if (flash == null) return@LaunchedEffect
        visible = true
        delay(700)
        visible = false
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(if (flash?.play == true) R.drawable.ic_play else R.drawable.ic_pause),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(52.dp),
                )
            }
        }
    }
}

/** Keeps the screen on while [on]. */
@Composable
fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}
