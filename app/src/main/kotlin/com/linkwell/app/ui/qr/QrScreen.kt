package com.linkwell.app.ui.qr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.linkwell.app.QrKey

/** Shows a QR for another phone to scan. The QR may hold secrets, so it is never shared as text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrScreen(key: QrKey, done: () -> Unit) {
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(key.title) },
        navigationIcon = { IconButton(onClick = done) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
      )
    },
  ) { pad ->
    Column(
      Modifier.fillMaxSize().padding(pad).padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      QrCode(key.qr, Modifier.fillMaxWidth())
      Text(key.hint, style = MaterialTheme.typography.bodyLarge)
      Button(onClick = done, modifier = Modifier.fillMaxWidth()) { Text(if (key.openChatId != null) "Open chat" else "Done") }
    }
  }
}
