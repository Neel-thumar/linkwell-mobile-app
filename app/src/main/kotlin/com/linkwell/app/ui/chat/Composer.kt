package com.linkwell.app.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.ui.common.clock
import com.linkwell.app.ui.components.ComposerArea
import com.linkwell.app.ui.components.ComposerButton
import com.linkwell.app.ui.components.ComposerContext
import com.linkwell.app.ui.components.ComposerField
import com.linkwell.app.ui.components.ComposerPanel
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwSheet
import com.linkwell.app.ui.components.RecordingBar
import com.linkwell.app.ui.components.SheetRow
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.Spinner
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.delay

/** Why there is no composer. */
enum class NoWriting(val text: String) {
  Gone("You're no longer in this chat."),
  Locked("This phone can't open this chat yet."),
  ReadOnly("You can read this chat, but not write in it."),
}

/** Longest text typed here; a longer one that was shared into the chat stays whole. */
private const val MAX_TEXT = 4000

/**
 * What is typed and what is done with it. While [edit] is set the field holds the edit and the draft waits.
 * [files]: this chat can carry photos, files and voice messages. [onMicDown]: a finger touches the mic; true when that already does
 * something, and the tap then does nothing more.
 */
@Composable
internal fun Composer(
  text: String, onText: (String) -> Unit, reply: ReplyTo?, edit: EditOf?, files: Boolean, enterSends: Boolean, focus: FocusRequester?,
  onSend: () -> Unit, onSaveEdit: () -> Unit, onCancel: () -> Unit, onAttach: () -> Unit, onCamera: () -> Unit, onMic: () -> Unit, onMicDown: () -> Boolean = { false },
  above: @Composable ColumnScope.() -> Unit = {},
) {
  val value = edit?.text ?: text
  val ready = value.isNotBlank()
  val submit = { if (edit != null) onSaveEdit() else onSend() }
  ComposerArea(above = {
    above()
    // Keeps its words while it closes.
    var last by remember { mutableStateOf(edit to reply) }
    if (edit != null || reply != null) last = edit to reply
    AnimatedVisibility(edit != null || reply != null, enter = Motion.expand(), exit = Motion.collapse()) {
      val (e, r) = last
      if (e != null) ComposerContext("Edit message", e.original, LwIcons.Edit, null, onCancel)
      else if (r != null) ComposerContext("Reply to ${r.name}", r.text, LwIcons.Reply, r.name, onCancel)
    }
  }) {
    if (files && edit == null) ComposerButton(LwIcons.Add, "Photo or file", onAttach, Modifier.testTag("attach"))
    ComposerField(
      value, onText, maxLength = maxOf(MAX_TEXT, value.length), enterSends = enterSends, onSend = submit, focus = focus,
      end = if (files && edit == null && value.isEmpty()) ({ LwIconButton(LwIcons.Camera, "Take a photo", onCamera, Modifier.testTag("camera"), tint = LinkWellTheme.colors.inkSoft) }) else null,
    )
    when {
      edit?.saving == true -> Box(Modifier.size(Space.target), contentAlignment = Alignment.Center) { Spinner() }
      edit != null -> ComposerButton(LwIcons.Check, "Save", onSaveEdit, Modifier.testTag("send"), primary = true, enabled = ready)
      files && !ready -> ComposerButton(LwIcons.Mic, "Record a voice message", onMic, Modifier.testTag("mic").onTouch(onMicDown), primary = true)
      else -> ComposerButton(LwIcons.Send, "Send", onSend, Modifier.testTag("send"), primary = ready, enabled = ready)
    }
  }
}

@Composable
private fun Modifier.onTouch(action: () -> Boolean): Modifier {
  val now by rememberUpdatedState(action)
  return pointerInput(Unit) { awaitEachGesture { val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); if (now()) down.consume() } }
}

/** Calls [action] when the last finger is lifted, also from something that is no longer on the screen. */
@Composable
internal fun Modifier.allFingersUp(action: () -> Unit): Modifier {
  val now by rememberUpdatedState(action)
  return pointerInput(Unit) {
    awaitEachGesture {
      awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      try { do { val e = awaitPointerEvent(PointerEventPass.Initial) } while (e.changes.any { it.pressed }) } finally { now() }
    }
  }
}

/** While a voice message is recorded, or waits after the recording had to stop. Only this follows the clock. */
@Composable
internal fun VoiceComposer(running: Boolean, holding: Boolean, elapsedMs: () -> Long, onDelete: () -> Unit, onSend: () -> Unit, onHear: () -> Unit) {
  var ms by remember { mutableLongStateOf(elapsedMs()) }
  LaunchedEffect(running) { do { ms = elapsedMs(); delay(200) } while (running) }
  val play by VoicePlayer.state.collectAsStateWithLifecycle()
  val heard = !running && play.id == ConversationModel.HEARD
  RecordingBar(clock(if (heard) play.positionMs else ms), running, holding, onDelete, onSend, onHear = onHear, playing = heard && play.playing)
}

@Composable
internal fun NoComposer(why: NoWriting, unlocking: Boolean, onUnlock: () -> Unit) {
  if (why == NoWriting.Locked) {
    SlowNote(unlocking)
    ComposerPanel(why.text, icon = LwIcons.LockOutline, action = "Unlock", busy = unlocking, onAction = onUnlock)
  } else ComposerPanel(why.text, icon = if (why == NoWriting.Gone) LwIcons.Block else LwIcons.Info)
}

@Composable
internal fun AttachSheet(onDismiss: () -> Unit, onPhotos: () -> Unit, onFile: () -> Unit) = LwSheet(onDismiss) { AttachRows({ onDismiss(); onPhotos() }, { onDismiss(); onFile() }) }

@Composable
internal fun AttachRows(onPhotos: () -> Unit, onFile: () -> Unit) {
  SheetRow("Photos", LwIcons.Photos, detail = "You see them before they are sent", onClick = onPhotos)
  SheetRow("File", LwIcons.FileDoc, detail = "A document or anything else on this phone", onClick = onFile)
}
