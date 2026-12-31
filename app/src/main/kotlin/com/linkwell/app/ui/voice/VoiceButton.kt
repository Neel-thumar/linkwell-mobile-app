package com.linkwell.app.ui.voice

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.Elevation
import com.linkwell.app.ui.theme.VoiceLook

/** Opens voice mode from the Chats page, across from "New chat": the circle of the chosen look, standing still. */
@Composable
internal fun VoiceButton(look: VoiceLook, onClick: () -> Unit, modifier: Modifier = Modifier) =
  Surface(onClick = onClick, shape = Corners.round, color = look.bottom, contentColor = look.onCore, shadowElevation = Elevation.floating, modifier = modifier.size(60.dp)) {
    val scene = remember(look) { sceneOf(look) }; val rest = remember { Pulse(7f) }
    Box(contentAlignment = Alignment.Center) {
      Canvas(Modifier.fillMaxSize()) { drawRect(Brush.verticalGradient(listOf(look.top, look.bottom))); with(scene) { orb(rest, size.minDimension * 0.52f) } }
      Icon(LwIcons.MicFill, "Voice mode", Modifier.size(22.dp))
    }
  }
