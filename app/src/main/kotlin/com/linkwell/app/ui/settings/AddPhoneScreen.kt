package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.PhoneCodeKey
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.Space

/** What to do on the new phone, what comes over and what does not, then the code. */
@Composable
fun AddPhoneScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val snackbar = remember { SnackbarHostState() }
  val withAccount = rememberAccountGate(snackbar)
  AddPhoneContent(snackbar, onShow = { withAccount { open(PhoneCodeKey) } }, back = back)
}

@Composable
internal fun AddPhoneContent(snackbar: SnackbarHostState? = null, onShow: () -> Unit, back: () -> Unit) = LwScreen(
  title = "Add another phone", back = back, snackbar = snackbar,
  bottom = { LwButton("Show code", onShow, Modifier.fillMaxWidth(), icon = LwIcons.QrCode) },
) {
  PageIntro("Use LinkWell on two phones", "Both phones get your new messages.")
  NumberedSteps(
    listOf(
      Step("Open LinkWell on the new phone."),
      Step("There, tap “I already use LinkWell”.", "Then tap “Scan from my other phone”."),
      Step("Here, tap “Show code”.", "Point the new phone at it. The code works for 10 minutes."),
    ),
    Modifier.padding(vertical = Space.m),
  )
  Notice(
    "Your chats and recent messages. Older messages, and some photos and files, stay only on this phone.",
    Modifier.padding(top = Space.s), title = "What comes over",
  )
}
