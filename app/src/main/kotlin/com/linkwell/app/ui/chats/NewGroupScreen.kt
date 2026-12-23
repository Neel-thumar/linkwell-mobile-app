package com.linkwell.app.ui.chats

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.linkwell.app.app
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.hub.HubException

/** Name, then **Create group**; [created] goes on to the group's code. Spec 4.4. */
@Composable
fun NewGroupScreen(back: () -> Unit, created: (chatId: String) -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val withAccount = rememberAccountGate(snackbar)
  var name by rememberSaveable { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }
  val focus = remember { FocusRequester() }
  val here = remember { booleanArrayOf(true) }
  DisposableEffect(Unit) { here[0] = true; onDispose { here[0] = false } }
  LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

  fun create() {
    if (runner.busy) return
    error = null
    var id = ""
    runner.run(onDone = { if (here[0]) created(id) }, onError = { error = groupError(it); true }) {
      val s = container.session.value ?: throw HubException.Unauthorized("Not signed in")
      id = s.flows.createChat(name.trim(), direct = false)
      // The group exists now; a failure here must not ask for it a second time. The code screen looks for it again.
      runCatching { s.engine.refreshChats() }
    }
  }
  NewGroupContent(name, { name = it; error = null }, error, runner.busy, snackbar, back, focus) { if (name.isBlank()) error = "Give your group a name first." else withAccount { create() } }
}

/** The hub answers 400 when I used the name before, also for a deleted group. */
private fun groupError(e: Throwable): String = when (e) {
  is HubException.BadRequest, is HubException.Conflict -> "You already used this name for a group. Try another one."
  is HubException.Forbidden -> "You have as many chats as LinkWell allows. Delete one you don't need, then try again."
  else -> friendlyError(e)
}

@Composable
internal fun NewGroupContent(
  name: String, onName: (String) -> Unit, error: String?, busy: Boolean, snackbar: SnackbarHostState?, back: () -> Unit, focus: FocusRequester? = null, create: () -> Unit,
) = LwScreen(title = "", back = back, snackbar = snackbar, bottom = {
  SlowNote(busy)
  LwButton("Create group", create, Modifier.fillMaxWidth(), busy = busy)
}) {
  PageIntro("Name your group", "Next you get one code. Everyone who scans it can join.")
  LwField(
    name, onName, "Group name", Modifier.padding(horizontal = Space.gutter), error = error, placeholder = "Goa trip", maxLength = 80, enabled = !busy,
    capitalization = KeyboardCapitalization.Sentences, onDone = create, focus = focus,
  )
}
