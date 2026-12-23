package com.linkwell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.Elevation
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space

// ---- Sheets: a short list of things to do, or a small task. ----

/** Bottom sheet with an optional title. Fill it with [SheetRow]s, or texts and buttons in [Space.gutter]. Scrolls when it must. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LwSheet(onDismiss: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
  val c = LinkWellTheme.colors
  ModalBottomSheet(
    onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    shape = Corners.sheet, containerColor = c.raised, contentColor = c.ink,
  ) { SheetBody(title, content) }
}

/** The inside of [LwSheet], separate so previews can draw it. */
@Composable
fun SheetBody(title: String?, content: @Composable ColumnScope.() -> Unit) {
  Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = Space.l)) {
    title?.let {
      Text(it, style = MaterialTheme.typography.titleLarge, color = LinkWellTheme.colors.ink, modifier = Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.s).semantics { heading() })
    }
    content()
  }
}

/** One thing to do in a sheet. With [detail] for unfamiliar choices ("Scan a code" / "A friend is showing you one"). */
@Composable
fun SheetRow(text: String, icon: Painter, modifier: Modifier = Modifier, detail: String? = null, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
  val c = LinkWellTheme.colors
  Row(
    modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = if (detail == null) 52.dp else 68.dp)
      .padding(horizontal = Space.gutter, vertical = Space.s),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l),
  ) {
    val ink = if (danger) c.danger else c.ink
    if (detail != null) {
      Box(Modifier.size(44.dp).background(c.theirsInset, Corners.control), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(Sizes.icon), tint = ink) }
    } else Icon(icon, null, Modifier.size(Sizes.icon), tint = if (danger) c.danger else c.inkSoft)
    Column(Modifier.weight(1f)) {
      Text(text, style = if (detail != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge, color = ink)
      detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.inkSoft) }
    }
  }
}

// ---- Dropdown menu: under its ⋮ button (owner's preference), at most six items. ----

/** Put this in the same Box as the button that opens it. */
@Composable
fun LwMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = DropdownMenu(
  expanded, onDismiss, Modifier.widthIn(min = 210.dp), shape = Corners.card, containerColor = LinkWellTheme.colors.raised,
  tonalElevation = Elevation.flat, shadowElevation = Elevation.menu, content = content,
)

@Composable
fun LwMenuItem(text: String, icon: Painter, danger: Boolean = false, onClick: () -> Unit) {
  val c = LinkWellTheme.colors
  DropdownMenuItem(
    text = { Text(text, style = MaterialTheme.typography.bodyLarge, color = if (danger) c.danger else c.ink) }, onClick = onClick,
    leadingIcon = { Icon(icon, null, Modifier.size(Sizes.icon), tint = if (danger) c.danger else c.inkSoft) },
    modifier = Modifier.heightIn(min = Space.target),
  )
}

/** Before an item that ends or deletes something. */
@Composable
fun LwMenuDivider() = HorizontalDivider(Modifier.padding(vertical = Space.xs), color = LinkWellTheme.colors.line)

// ---- Dialogs: one question. Buttons are stacked, so long labels and large text fit. ----

/** Any dialog: title, body, then [buttons] in a stack. Prefer the ready ones below. */
@Composable
fun LwDialog(title: String, onDismiss: () -> Unit, dismissable: Boolean = true, buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
  Dialog(onDismiss, DialogProperties(dismissOnBackPress = dismissable, dismissOnClickOutside = dismissable)) { DialogBody(title, buttons, content) }
}

/** The inside of [LwDialog], separate so previews can draw it. */
@Composable
fun DialogBody(title: String, buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
  val c = LinkWellTheme.colors
  Surface(shape = Corners.dialog, color = c.raised, contentColor = c.ink, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
    Column(Modifier.padding(top = Space.xl, bottom = Space.l)) {
      Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = Space.xl).semantics { heading() })
      Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = Space.m), content = content)
      Column(Modifier.fillMaxWidth().padding(horizontal = Space.xl).padding(top = Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs), content = buttons)
    }
  }
}

/** Body text inside a dialog. */
@Composable
fun DialogText(text: String) =
  Text(text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft, modifier = Modifier.padding(horizontal = Space.xl))

/**
 * "Are you sure?" The title is the question with the name in it, [body] says what is lost and for whom, [confirm] is
 * the verb ("Leave", "Delete messages"). [saferText]: a way out offered first ("Save a copy").
 */
@Composable
fun ConfirmDialog(
  title: String, body: String, confirm: String, onDismiss: () -> Unit, danger: Boolean = true,
  saferText: String? = null, onSafer: () -> Unit = {}, onConfirm: () -> Unit,
) = LwDialog(title, onDismiss, buttons = { ConfirmButtons(confirm, danger, saferText, onSafer, onDismiss, onConfirm) }) { DialogText(body) }

@Composable
internal fun ColumnScope.ConfirmButtons(confirm: String, danger: Boolean, saferText: String?, onSafer: () -> Unit, onDismiss: () -> Unit, onConfirm: () -> Unit) {
  saferText?.let { LwButton(it, { onDismiss(); onSafer() }, Modifier.fillMaxWidth(), ButtonKind.Secondary) }
  LwButton(confirm, { onDismiss(); onConfirm() }, Modifier.fillMaxWidth(), if (danger) ButtonKind.Danger else ButtonKind.Primary)
  LwButton("Cancel", onDismiss, Modifier.fillMaxWidth(), ButtonKind.Text)
}

/** Deleting a message: always asks for whom. [onForEveryone] null when it is not mine or too late. */
@Composable
fun DeleteMessageDialog(onDismiss: () -> Unit, onForEveryone: (() -> Unit)?, onForMe: () -> Unit) =
  LwDialog("Delete message?", onDismiss, buttons = {
    onForEveryone?.let { LwButton("Delete for everyone", { onDismiss(); it() }, Modifier.fillMaxWidth(), ButtonKind.Danger) }
    LwButton("Delete only for me", { onDismiss(); onForMe() }, Modifier.fillMaxWidth(), ButtonKind.Secondary)
    LwButton("Cancel", onDismiss, Modifier.fillMaxWidth(), ButtonKind.Text)
  }) { DialogText(if (onForEveryone != null) "For everyone: it is removed from everyone's chat. Someone may have already read it." else "It is removed from this phone. Others still have it.") }

/** Pick one of a few; picking applies it and closes. */
@Composable
fun <T> ChoiceDialog(title: String, options: List<T>, selected: T, label: (T) -> String, onDismiss: () -> Unit, detail: (T) -> String? = { null }, onPick: (T) -> Unit) =
  LwDialog(title, onDismiss, buttons = { LwButton("Cancel", onDismiss, Modifier.fillMaxWidth(), ButtonKind.Text) }) {
    options.forEach { o -> ChoiceRow(label(o), o == selected, { onDismiss(); onPick(o) }, Modifier.padding(horizontal = Space.xs), detail(o)) }
  }

/**
 * One short text (a name, a chat key). [check] returns an error sentence or null; the dialog stays open and shows it.
 * [onConfirm] gets the trimmed text.
 */
@Composable
fun InputDialog(
  title: String, label: String, confirm: String, onDismiss: () -> Unit, body: String? = null, initial: String = "", placeholder: String? = null,
  allowEmpty: Boolean = false, maxLength: Int = 80, mono: Boolean = false, password: Boolean = false, check: (String) -> String? = { null }, onConfirm: (String) -> Unit,
) {
  // A password or key must not be written to saved state.
  var text by if (mono || password) remember { mutableStateOf(initial) } else rememberSaveable { mutableStateOf(initial) }
  var error by remember { mutableStateOf<String?>(null) }
  val focus = remember { FocusRequester() }
  fun submit() {
    val t = text.trim()
    if (t.isEmpty() && !allowEmpty) return
    error = check(t)
    if (error == null) { onDismiss(); onConfirm(t) }
  }
  LwDialog(title, onDismiss, buttons = {
    LwButton(confirm, ::submit, Modifier.fillMaxWidth(), enabled = allowEmpty || text.isNotBlank())
    LwButton("Cancel", onDismiss, Modifier.fillMaxWidth(), ButtonKind.Text)
  }) {
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    body?.let { DialogText(it) }
    LwField(
      text, { text = it; error = null }, label, Modifier.padding(horizontal = Space.xl).padding(top = Space.m), error = error, placeholder = placeholder,
      mono = mono, password = password, maxLength = maxLength, onDone = ::submit, focus = focus,
      capitalization = if (mono || password) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
    )
  }
}
