package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.AddPhoneKey
import com.linkwell.app.Session
import com.linkwell.app.app
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.dayOf
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.components.ConfirmButtons
import com.linkwell.app.ui.components.DialogText
import com.linkwell.app.ui.components.LwDialog
import com.linkwell.app.ui.theme.*
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal sealed interface PhonesState {
  data object Loading : PhonesState
  /** This phone was added with a code: seeing the others needs the password once. */
  data object NeedsPassword : PhonesState
  data class Failed(val message: String) : PhonesState
  data class Ready(val phones: List<MyPhone>, val signInsKnown: Boolean) : PhonesState
}

/** The phones and computers of my account, and signing one out (a lost phone). */
@Composable
fun PhonesScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val runner = rememberRunner(snackbar)
  val withAccount = rememberAccountGate(snackbar)
  var state by remember { mutableStateOf<PhonesState>(PhonesState.Loading) }
  var reload by remember { mutableIntStateOf(0) }
  var asking by remember { mutableStateOf<MyPhone?>(null) }
  LaunchedEffect(session, reload) {
    if (!session.identity.canManage) { state = PhonesState.NeedsPassword; return@LaunchedEffect }
    if (state !is PhonesState.Ready) state = PhonesState.Loading
    state = try {
      loadPhones(session)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      PhonesState.Failed(friendlyError(e))
    }
  }
  PhonesContent(
    state, busyId = { runner.isBusy(it) }, busy = runner.busy, snackbar = snackbar,
    onSignOut = { asking = it }, onRetry = { reload++ }, onPassword = { withAccount { reload++ } }, onAdd = { open(AddPhoneKey) }, back = back,
  )
  asking?.let { phone ->
    val known = (state as? PhonesState.Ready)?.signInsKnown == true
    LwDialog("Sign out ${phone.name}?", { asking = null }, buttons = { ConfirmButtons("Sign out", true, null, {}, { asking = null }, onConfirm = {
      runner.run(
        onDone = { reload++; scope.launch { snackbar.showSnackbar("${phone.name} is signed out") } }, tag = phone,
        onError = { e ->
          if (e is HalfSignedOut) {
            reload++
            scope.launch { snackbar.showSnackbar("It gets no more messages, but it may still start chats. Please sign it out again.") }
          }
          e is HalfSignedOut
        },
      ) { signOutPhone(session, phone) }
    }) }) { SignOutBody(signOutWords(phone, known)) }
  }
}

/** Two lines, and the rest behind "More". */
@Composable
internal fun SignOutBody(words: SignOutWords, startsOpen: Boolean = false) {
  var more by remember { mutableStateOf(startsOpen) }
  DialogText(words.short)
  if (more) Box(Modifier.padding(top = Space.m)) { DialogText(words.more) }
  else LwButton("More", { more = true }, Modifier.padding(horizontal = Space.m), ButtonKind.Text)
}

private suspend fun loadPhones(session: Session): PhonesState.Ready {
  val devices = session.flows.devices()
  val known = session.caps.appSessions
  val sessions = if (known) session.flows.appSessions() else emptyList()
  return PhonesState.Ready(myPhones(devices, sessions, session.identity.deviceId), known)
}

/** First the messages, because that is what matters on a lost phone; then its access to the account. */
private suspend fun signOutPhone(session: Session, phone: MyPhone) {
  phone.deviceId?.let { session.flows.disableDevice(it) }
  for (id in phone.sessionIds) {
    try {
      session.flows.revokeAppSession(id)
    } catch (e: HubException.NotFound) {
      // Already ended.
    } catch (e: Exception) {
      throw if (phone.deviceId != null) HalfSignedOut(e) else e
    }
  }
}

@Composable
internal fun PhonesContent(
  state: PhonesState, busyId: (MyPhone) -> Boolean, busy: Boolean, snackbar: SnackbarHostState? = null,
  onSignOut: (MyPhone) -> Unit, onRetry: () -> Unit, onPassword: () -> Unit, onAdd: () -> Unit, back: () -> Unit,
) = LwScreen(title = "My phones", back = back, snackbar = snackbar) {
  when (state) {
    PhonesState.Loading -> { SkeletonRows(2); SlowNote(true, Modifier.padding(horizontal = Space.gutter)) }
    PhonesState.NeedsPassword -> {
      PageIntro("Enter your password once", "Then you can see your other phones here, and sign them out.")
      LwButton("Enter password", onPassword, Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.s))
    }
    is PhonesState.Failed -> Notice(state.message, icon = LwIcons.CloudOff, action = "Try again", onAction = onRetry)
    is PhonesState.Ready -> {
      Explain("Lost a phone? Sign it out here.", Modifier.padding(horizontal = Space.gutter, vertical = Space.s))
      state.phones.forEach { PhoneRow(it, busyId(it), !busy) { onSignOut(it) } }
      SlowNote(busy, Modifier.padding(horizontal = Space.gutter))
      SettingSection {
        SettingItem("Add another phone", LwIcons.Add, opens = true, onClick = onAdd)
      }
    }
  }
}

@Composable
private fun PhoneRow(phone: MyPhone, busy: Boolean, enabled: Boolean, onSignOut: () -> Unit) {
  val button: @Composable () -> Unit = { LwButton("Sign out", onSignOut, kind = ButtonKind.Text, enabled = enabled, busy = busy) }
  val beside = !phone.current && !isLargeText
  Column {
    LwRow(
      phone.name, phoneDetail(phone),
      leading = { Avatar(phone.name, Sizes.avatarSmall, icon = if (phone.kind == PhoneKind.Computer) LwIcons.ComputerFill else LwIcons.Phone) },
      trailing = if (beside) button else null,
    )
    // At large text sizes the button would squeeze the name.
    if (!phone.current && !beside) Column(Modifier.padding(start = Space.gutter)) { button() }
  }
}

private fun phoneDetail(p: MyPhone): String = when {
  p.current -> "This phone"
  p.kind == PhoneKind.Computer -> "Computer"
  p.lastUsed != null -> "Last used " + shortTime(p.lastUsed)
  // A name says nothing about what kind of thing it is.
  else -> null
}.let { what -> listOfNotNull(what, p.added?.let { "added " + dayOf(it) }).joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { "Phone" } }
