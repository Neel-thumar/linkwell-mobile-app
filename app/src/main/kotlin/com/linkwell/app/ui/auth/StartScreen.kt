package com.linkwell.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.AgentRoomsKey
import com.linkwell.app.SignInKey
import com.linkwell.app.SignUpKey
import com.linkwell.app.app
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ButtonStack
import com.linkwell.app.ui.components.LinkWellMark
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwLink
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.NoticeKind
import com.linkwell.app.ui.components.WorkingPane
import com.linkwell.app.ui.qr.rememberCodeScanner
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space

internal const val OPENING = "Opening your chats"

/**
 * The first screen, signed out: one decision, "I'm new" or "I already use LinkWell". Spec 4.1. A scanned chat code goes to the
 * join question (navigation); a code from the person's own other phone opens their chats right here.
 */
@Composable
fun StartScreen(open: (NavKey) -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val form = viewModel { PairForm() }
  val scan = rememberCodeScanner(snackbar, onPhone = { form.pair(container, it) })
  val google = viewModel { GoogleForm() }
  val way = rememberGoogle()
  StartContent(form.pairing, form.pairProblem ?: google.problem, snackbar, open, scan, googleTap(google, way).takeIf { way != null }, google.busy)
}

@Composable
internal fun StartContent(pairing: Boolean, problem: String?, snackbar: SnackbarHostState?, open: (NavKey) -> Unit, scan: () -> Unit, google: (() -> Unit)? = null, googleBusy: Boolean = false) {
  LwScreen(snackbar = snackbar, scroll = false) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
      val room = maxHeight
      // As tall as the screen, so the buttons sit at the thumb; scrolls when large text needs more.
      Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Column(Modifier.fillMaxWidth().heightIn(min = room).navigationBarsPadding(), verticalArrangement = Arrangement.SpaceBetween) {
          Column(Modifier.padding(horizontal = Space.gutter).padding(top = 72.dp, bottom = Space.xxl), verticalArrangement = Arrangement.spacedBy(Space.xl)) {
            LinkWellMark(88.dp)
            Text(
              "Private chats with people you know.", style = MaterialTheme.typography.headlineLarge, color = LinkWellTheme.colors.ink,
              modifier = Modifier.semantics { heading() },
            )
          }
          if (pairing) WorkingPane(OPENING) else Column {
            problem?.let { Notice(it, kind = NoticeKind.Danger, icon = LwIcons.Error) }
            ButtonStack(Modifier.padding(horizontal = Space.gutter).padding(top = Space.s, bottom = Space.l)) {
              SlowNote(googleBusy)
              // On top: it may appear a moment later, and the buttons below must not move under a finger.
              google?.let { GoogleButton(it, Modifier.fillMaxWidth(), busy = googleBusy) }
              LwButton("I'm new", { open(SignUpKey) }, Modifier.fillMaxWidth(), enabled = !googleBusy)
              LwButton("I already use LinkWell", { open(SignInKey) }, Modifier.fillMaxWidth(), ButtonKind.Secondary, enabled = !googleBusy)
              LwButton("Scan a code", scan, Modifier.fillMaxWidth(), ButtonKind.Text, enabled = !googleBusy)
            }
            HorizontalDivider(Modifier.padding(horizontal = Space.gutter), color = LinkWellTheme.colors.line)
            LwLink("Use an AI chat only", { open(AgentRoomsKey) }, Modifier.align(Alignment.CenterHorizontally).padding(vertical = Space.xs))
          }
        }
      }
    }
  }
}
