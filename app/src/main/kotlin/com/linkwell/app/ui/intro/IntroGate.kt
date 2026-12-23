package com.linkwell.app.ui.intro

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.linkwell.app.ui.theme.Motion

/** Plays once per process, so returning to the app or rotating never replays it. */
private object LaunchPlayed { var done = false }

/** The launch animation on a cold start, then [content]. With reduced motion the app opens at once. */
@Composable
fun IntroGate(content: @Composable () -> Unit) {
  if (Motion.reduced) LaunchPlayed.done = true
  var launching by remember { mutableStateOf(!LaunchPlayed.done) }
  AnimatedContent(
    launching, transitionSpec = { (fadeIn(tween(380)) + scaleIn(tween(380), initialScale = 0.96f)) togetherWith fadeOut(tween(260)) }, label = "intro",
  ) { launch ->
    if (launch) LaunchAnimation { LaunchPlayed.done = true; launching = false } else content()
  }
}
