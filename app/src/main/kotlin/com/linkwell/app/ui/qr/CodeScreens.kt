package com.linkwell.app.ui.qr

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.app
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.components.CodeFrame
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.Spinner
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// STUBS (package B) with the final signatures. The code's text holds secrets: it lives in this screen's memory only (remember or a
// ViewModel, never rememberSaveable), is drawn, and is never logged, copied or shared.

/** STUB: "Let your friend scan this". container.directCode(), then engine.watchJoins; [joined] opens the chat. Spec 4.2. */
@Composable
fun MyCodeScreen(back: () -> Unit, joined: (chatId: String) -> Unit) {
  val container = LocalContext.current.app.container
  var chatId by remember { mutableStateOf<String?>(null) }
  CodeStub("Let your friend scan this", "Works for one person, for 7 days.", back, onDone = { chatId?.let(joined) ?: back() }) {
    val s = requireNotNull(container.session.value)
    val waiting = container.store.chats().firstOrNull { !it.gone && s.engine.waitingForOther(it) }?.id
    val id = waiting ?: s.flows.createChat("", direct = true).also { s.engine.refreshChats() }
    chatId = id
    s.flows.inviteQr(requireNotNull(container.store.chat(id)))
  }
}

/** STUB: the code of a chat or group, with "3 people joined" while it is open; the "Done" button calls [openChat]. Spec 4.4. */
@Composable
fun ChatCodeScreen(chatId: String, back: () -> Unit, openChat: () -> Unit) {
  val container = LocalContext.current.app.container
  CodeStub("Scan to join", "Works for 7 days. Show it only to people you trust.", back, openChat) {
    val s = requireNotNull(container.session.value)
    val chat = container.store.chat(chatId) ?: run { s.engine.refreshChats(); requireNotNull(container.store.chat(chatId)) }
    s.flows.inviteQr(chat)
  }
}

/** STUB: "Scan with your new phone", ten-minute countdown, then "Make a new code". flows.addDeviceQr. Spec 4.8. */
@Composable
fun PhoneCodeScreen(back: () -> Unit) {
  val container = LocalContext.current.app.container
  CodeStub("Scan with your new phone", "This code opens your chats. Show it to nobody else.", back, back) {
    requireNotNull(container.session.value).flows.addDeviceQr("LinkWell · added phone")
  }
}

@Composable
private fun CodeStub(title: String, body: String, back: () -> Unit, onDone: () -> Unit, make: suspend () -> String) {
  var code by remember { mutableStateOf<String?>(null) }
  var error by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(Unit) {
    try { code = withContext(Dispatchers.IO) { make() } } catch (e: CancellationException) { throw e } catch (e: Exception) { error = friendlyError(e) }
  }
  LwScreen(title = "", back = back, closes = true, snackbar = remember { SnackbarHostState() }, bottom = { LwButton("Done", onDone, Modifier.fillMaxWidth()) }) {
    PageIntro(title, error ?: body)
    Box(Modifier.fillMaxWidth().padding(Space.gutter), contentAlignment = Alignment.Center) { CodeFrame { code?.let { QrCode(it) } ?: Spinner(Space.huge) } }
    SlowNote(busy = code == null && error == null)
  }
}
