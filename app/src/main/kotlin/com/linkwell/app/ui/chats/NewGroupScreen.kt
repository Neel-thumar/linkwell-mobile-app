package com.linkwell.app.ui.chats

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.theme.Space

/** STUB (package B): name, then **Create group**; [created] goes on to the group's code (ChatCodeKey, justMade). Spec 4.4. */
@Composable
fun NewGroupScreen(back: () -> Unit, created: (chatId: String) -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  var name by rememberSaveable { mutableStateOf("") }
  val made = remember { arrayOf("") }
  LwScreen(title = "New group", back = back, snackbar = snackbar, bottom = {
    LwButton("Create group", {
      runner.run(onDone = { created(made[0]) }) {
        val s = requireNotNull(container.session.value)
        made[0] = s.flows.createChat(name, direct = false); s.engine.refreshChats()
      }
    }, Modifier.fillMaxWidth(), enabled = name.isNotBlank(), busy = runner.busy)
  }) { LwField(name, { name = it }, "Group name", Modifier.padding(Space.gutter), maxLength = 80) }
}
