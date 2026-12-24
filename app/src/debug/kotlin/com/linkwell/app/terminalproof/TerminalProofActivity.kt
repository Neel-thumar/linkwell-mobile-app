package com.linkwell.app.terminalproof

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.data.TerminalKey
import com.linkwell.app.ui.terminal.TerminalModel
import com.linkwell.app.ui.terminal.Terminals
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.terminal.Computer
import com.linkwell.core.terminal.TerminalLine
import com.linkwell.core.terminal.sshLine
import com.linkwell.core.terminal.wakeMessage
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val TAG = "TerminalProof"

/**
 * The real terminal screen without a hub: tools/terminal_proof.sh gives it the way (extras url, token, fp, wake, wakeKey; memory
 * only). Without extras it only logs this phone's public key. No lock question and screenshots allowed: only adb can open it.
 */
class TerminalProofActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val key = TerminalKey()
    Log.i(TAG, "public key: ${key.sshLine()}")
    val url = intent.getStringExtra("url") ?: return
    val computer = Computer(url, intent.getStringExtra("token").orEmpty(), intent.getStringExtra("fp").orEmpty())
    val wake = intent.getStringExtra("wake")
    val secret = android.util.Base64.decode(intent.getStringExtra("wakeKey").orEmpty(), android.util.Base64.DEFAULT)
    val way = object : TerminalModel.Way {
      override suspend fun name() = "Laptop (test)"
      override suspend fun connect(): TerminalLine {
        val began = System.currentTimeMillis()
        if (wake != null) runCatching {
          TerminalModel.http.newCall(Request.Builder().url(wake).post(wakeMessage(secret, began).toRequestBody()).build()).execute().close()
        }
        return TerminalLine.connect(TerminalModel.http, computer, key).also { Log.i(TAG, "connected in ${System.currentTimeMillis() - began} ms") }
      }
    }
    setContent { LinkWellTheme { Terminals(viewModel { TerminalModel(way) }, back = ::finish) } }
  }
}
