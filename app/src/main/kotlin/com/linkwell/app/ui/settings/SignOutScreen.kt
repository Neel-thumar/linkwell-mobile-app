package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.PageIntro

/**
 * STUB (package E): the sign-out page: what goes (container.localCounts), what helps (AddPhoneKey, save my chats), then
 * **Sign out and delete** (container.signOut; navigation switches by itself). Spec 4.11.
 */
@Composable
fun SignOutScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  LwScreen(title = "", back = back, snackbar = snackbar, bottom = {
    LwButton("Sign out and delete", { runner.run { container.signOut() } }, Modifier.fillMaxWidth(), ButtonKind.Danger, busy = runner.busy)
  }) { PageIntro("Sign out of this phone?", "Your messages and photos here will be deleted. LinkWell can't bring them all back.") }
}
