package com.linkwell.app.ui.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.linkwell.app.ui.components.DialogText
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwDialog

/**
 * STUB (package A): drawn over the app when the server signed this phone out (container.signedOutByHub). Asks for the password in
 * place and calls container.signInAgain; nothing is deleted (spec 4.11). [useAnotherAccount] opens the sign-out page; while that page
 * is on top [hidden] is true and this must draw nothing.
 */
@Composable
fun SignInAgainGate(useAnotherAccount: () -> Unit, hidden: Boolean) {
  if (hidden) return
  LwDialog("Please sign in again", onDismiss = {}, dismissable = false, buttons = { LwButton("Go to sign out", useAnotherAccount, Modifier.fillMaxWidth()) }) {
    DialogText("Your chats are safe on this phone. Signing in again from here is being built.")
  }
}
