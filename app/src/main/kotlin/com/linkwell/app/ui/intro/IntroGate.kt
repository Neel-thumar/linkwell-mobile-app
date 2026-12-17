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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app

private enum class Stage { LAUNCH, WELCOME, APP }

/** Plays once per process, so returning to the app or rotating never replays it. */
private object LaunchPlayed { var done = false }

/**
 * What the user sees before the app proper: the launch animation (each cold start),
 * then the welcome pages (first open, only while signed out), then [content].
 */
@Composable
fun IntroGate(content: @Composable () -> Unit) {
  val context = LocalContext.current
  val session by context.app.container.session.collectAsStateWithLifecycle()
  fun afterLaunch() = if (session == null && !WelcomePrefs.seen(context)) Stage.WELCOME else Stage.APP
  var stage by remember { mutableStateOf(if (LaunchPlayed.done) afterLaunch() else Stage.LAUNCH) }

  AnimatedContent(
    targetState = stage,
    transitionSpec = { (fadeIn(tween(380)) + scaleIn(tween(380), initialScale = 0.96f)) togetherWith fadeOut(tween(260)) },
    label = "intro",
  ) { s ->
    when (s) {
      Stage.LAUNCH -> LaunchAnimation { LaunchPlayed.done = true; stage = afterLaunch() }
      Stage.WELCOME -> WelcomeScreen { WelcomePrefs.markSeen(context); stage = Stage.APP }
      Stage.APP -> content()
    }
  }
}
