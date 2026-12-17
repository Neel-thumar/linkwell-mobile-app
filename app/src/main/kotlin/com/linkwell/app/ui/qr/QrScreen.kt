package com.linkwell.app.ui.qr

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.linkwell.app.QrKey
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.theme.HeroGradient
import com.linkwell.app.ui.theme.Iris

/** Shows a QR for another phone to scan. The QR may hold secrets, so it is never shared as text. */
@Composable
fun QrScreen(key: QrKey, done: () -> Unit) {
  // Full brightness while the code is on screen: cameras read it faster.
  val activity = LocalContext.current as? Activity
  DisposableEffect(Unit) {
    val window = activity?.window
    val before = window?.attributes?.screenBrightness
    window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
    onDispose { if (window != null && before != null) window.attributes = window.attributes.apply { screenBrightness = before } }
  }

  Box(Modifier.fillMaxSize().background(HeroGradient)) {
    Column(
      Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = done) { Icon(LwIcons.Close, "Close", tint = Color.White) }
      }
      Spacer(Modifier.height(8.dp))
      Surface(shape = RoundedCornerShape(32.dp), color = Color.White, shadowElevation = 12.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          Avatar(key.avatarName, 64.dp, icon = if (key.group) LwIcons.Group else null)
          Spacer(Modifier.height(12.dp))
          Text(key.title, style = MaterialTheme.typography.headlineSmall, color = Color(0xFF15151F), textAlign = TextAlign.Center)
          Spacer(Modifier.height(4.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(LwIcons.Lock, null, Modifier.size(12.dp), tint = Iris.I600)
            Spacer(Modifier.width(4.dp))
            Text("End-to-end encrypted invite", style = MaterialTheme.typography.labelMedium, color = Color(0xFF5E5F75))
          }
          Spacer(Modifier.height(20.dp))
          QrCode(key.qr, Modifier.fillMaxWidth())
        }
      }
      Spacer(Modifier.height(24.dp))
      Text(key.hint, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.92f), textAlign = TextAlign.Center)
      Spacer(Modifier.height(28.dp))
      Surface(onClick = done, shape = CircleShape, color = Color.White, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Box(contentAlignment = Alignment.Center) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (key.openChatId != null) "Open chat" else "Done", style = MaterialTheme.typography.labelLarge, color = Iris.I700)
            Icon(LwIcons.ArrowForward, null, Modifier.size(18.dp), tint = Iris.I700)
          }
        }
      }
      Spacer(Modifier.height(24.dp))
    }
  }
}
