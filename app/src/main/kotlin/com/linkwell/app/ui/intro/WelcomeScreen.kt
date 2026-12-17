package com.linkwell.app.ui.intro

import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.BubbleArt
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.theme.BrandGradient
import kotlinx.coroutines.launch

/** Remembers that the welcome pages were shown (plain prefs: not a secret, survives sign-out). */
object WelcomePrefs {
  private fun prefs(c: Context) = c.getSharedPreferences("ui", Context.MODE_PRIVATE)
  fun seen(c: Context) = prefs(c).getBoolean("welcomeSeen", false)
  fun markSeen(c: Context) = prefs(c).edit().putBoolean("welcomeSeen", true).apply()
}

private data class Page(val title: String, val body: String, val art: @Composable () -> Unit)

/** First open only: three short pages, then sign-in. */
@Composable
fun WelcomeScreen(onDone: () -> Unit) {
  val pages = listOf(
    Page("Chats that stay yours", "Every chat is end-to-end encrypted. The server only passes sealed messages along.") { LockArt() },
    Page("Connect with a scan", "No phone numbers, no searching. Show a QR code, they scan it, you're talking.") { ScanArt() },
    Page("History lives on your phone", "Messages are kept on your device. Edit, react, reply, or delete for everyone.") { BubbleArt() },
  )
  val pager = rememberPagerState { pages.size }
  val scope = rememberCoroutineScope()
  val last = pager.currentPage == pages.lastIndex

  Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
      TextButton(onClick = onDone, modifier = Modifier.graphicsLayer { alpha = if (last) 0f else 1f }, enabled = !last) { Text("Skip") }
    }
    HorizontalPager(pager, Modifier.weight(1f)) { i ->
      val p = pages[i]
      Column(Modifier.fillMaxSize().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) { p.art() }
        Spacer(Modifier.height(36.dp))
        Text(p.title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(p.body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
      }
    }
    // Page dots: the current one stretches into a gradient pill.
    Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.Center) {
      repeat(pages.size) { i ->
        val on = i == pager.currentPage
        val w by animateDpAsState(if (on) 26.dp else 8.dp, tween(250), label = "dot")
        Box(
          Modifier.padding(horizontal = 4.dp).size(width = w, height = 8.dp).clip(CircleShape)
            .then(if (on) Modifier.background(BrandGradient) else Modifier.background(MaterialTheme.colorScheme.outlineVariant)),
        )
      }
    }
    GradientButton(
      if (last) "Get started" else "Next",
      onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
      icon = if (last) LwIcons.ArrowForward else null,
      modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
    )
  }
}

/** Gradient shield-circle with a lock, two small bubbles floating around it. */
@Composable
private fun LockArt() {
  val t = rememberInfiniteTransition(label = "lock")
  val float by t.animateFloat(-6f, 6f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "f")
  Box(contentAlignment = Alignment.Center) {
    Box(Modifier.size(200.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)))
    Box(Modifier.size(128.dp).clip(RoundedCornerShape(40.dp)).background(BrandGradient), contentAlignment = Alignment.Center) {
      Icon(LwIcons.Lock, null, tint = Color.White, modifier = Modifier.size(56.dp))
    }
    MiniBubble(Modifier.offset(x = (-86).dp, y = (-58 + float).dp), mine = false)
    MiniBubble(Modifier.offset(x = 84.dp, y = (60 - float).dp), mine = true)
  }
}

/** A phone frame with a QR and a scan line sweeping over it. */
@Composable
private fun ScanArt() {
  val t = rememberInfiniteTransition(label = "scan")
  val sweep by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse), label = "s")
  Box(contentAlignment = Alignment.Center) {
    Box(Modifier.size(200.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)))
    Box(
      Modifier.size(width = 120.dp, height = 200.dp).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surface)
        .border(3.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(26.dp)),
      contentAlignment = Alignment.Center,
    ) {
      Box(Modifier.size(86.dp).clip(RoundedCornerShape(14.dp)).background(Color.White), contentAlignment = Alignment.Center) {
        Icon(LwIcons.QrCode, null, tint = Color(0xFF15151F), modifier = Modifier.size(70.dp))
      }
      Box(
        Modifier.offset(y = ((sweep - 0.5f) * 80).dp).size(width = 96.dp, height = 3.dp).clip(CircleShape).background(BrandGradient),
      )
    }
  }
}

@Composable
private fun MiniBubble(modifier: Modifier, mine: Boolean) {
  Box(
    modifier.size(width = 64.dp, height = 36.dp)
      .clip(if (mine) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp))
      .then(if (mine) Modifier.background(BrandGradient) else Modifier.background(MaterialTheme.colorScheme.surfaceVariant)),
    contentAlignment = Alignment.CenterStart,
  ) {
    Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      val c = if (mine) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.outlineVariant
      Box(Modifier.size(width = 34.dp, height = 5.dp).clip(CircleShape).background(c))
      Box(Modifier.size(width = 22.dp, height = 5.dp).clip(CircleShape).background(c))
    }
  }
}
