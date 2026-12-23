package com.linkwell.app.ui.intro

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.LinkRings
import com.linkwell.app.ui.theme.Brand
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cold-start animation after the system splash (same colour, same mark, so it reads as one motion):
 * the two rings slide together and link, the wordmark rises in, then [onFinished]. About 1.1 s.
 */
@Composable
fun LaunchAnimation(onFinished: () -> Unit) {
  val apart = remember { Animatable(1f) }      // 1 = rings far apart, 0 = linked
  val ringAlpha = remember { Animatable(0.6f) }
  val pulse = remember { Animatable(1f) }
  val word = remember { Animatable(0f) }       // wordmark progress

  LaunchedEffect(Unit) {
    listOf(
      async { ringAlpha.animateTo(1f, tween(250)) },
      async { apart.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow)) },
    ).awaitAll()
    launch { pulse.animateTo(1.08f, tween(140)); pulse.animateTo(1f, spring(dampingRatio = 0.4f)) }
    word.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
    delay(180)
    onFinished()
  }

  Box(Modifier.fillMaxSize().background(Brand.Leaf), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      LinkRings(
        Modifier.size(120.dp).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value; alpha = ringAlpha.value },
        under = Brand.Leaf, apart = { apart.value },
      )
      Spacer(Modifier.height(12.dp))
      Text(
        "LinkWell", style = MaterialTheme.typography.headlineLarge, color = Brand.Petal,
        modifier = Modifier.graphicsLayer { alpha = word.value; translationY = (1f - word.value) * 24.dp.toPx() },
      )
    }
  }
}
