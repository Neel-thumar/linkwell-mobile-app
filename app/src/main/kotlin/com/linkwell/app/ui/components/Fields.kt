package com.linkwell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.AtkinsonMono
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space

/**
 * A labelled text field. The label stays above the text (it never shrinks or disappears), help or the [error]
 * sits under it; an error replaces the help and gets an icon, so it does not depend on colour.
 * Does not add side padding: put it in a column with [Space.gutter].
 */
@Composable
fun LwField(
  value: String,
  onValueChange: (String) -> Unit,
  label: String,
  modifier: Modifier = Modifier,
  help: String? = null,
  error: String? = null,
  placeholder: String? = null,
  password: Boolean = false,
  /** For keys and codes: letters that cannot be confused. */
  mono: Boolean = false,
  enabled: Boolean = true,
  singleLine: Boolean = true,
  maxLength: Int = Int.MAX_VALUE,
  keyboardType: KeyboardType = KeyboardType.Text,
  capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
  imeAction: ImeAction = ImeAction.Done,
  onDone: () -> Unit = {},
  focus: FocusRequester? = null,
  /** For example a Paste button. */
  trailing: @Composable (() -> Unit)? = null,
) {
  val c = LinkWellTheme.colors
  val source = remember { MutableInteractionSource() }
  val focused by source.collectIsFocusedAsState()
  var shown by remember { mutableStateOf(false) }
  val style = MaterialTheme.typography.bodyLarge.let { if (mono) it.copy(fontFamily = AtkinsonMono) else it }
  BasicTextField(
    value = value, onValueChange = { onValueChange(it.take(maxLength)) },
    modifier = modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier).semantics { error?.let { error(it) } },
    enabled = enabled, singleLine = singleLine, textStyle = style.copy(color = if (enabled) c.ink else c.inkSoft), cursorBrush = SolidColor(c.accent), interactionSource = source,
    visualTransformation = if (password && !shown) PasswordVisualTransformation() else VisualTransformation.None,
    keyboardOptions = KeyboardOptions(
      keyboardType = if (password) KeyboardType.Password else keyboardType, imeAction = imeAction, capitalization = capitalization,
      autoCorrectEnabled = if (password || mono) false else null,
    ),
    keyboardActions = KeyboardActions(onDone = { onDone() }, onGo = { onDone() }, onSend = { onDone() }),
    decorationBox = { inner ->
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = c.ink)
        val edge = when { error != null -> c.danger; focused -> c.accent; else -> c.lineStrong }
        Row(
          Modifier.fillMaxWidth().heightIn(min = Sizes.button).border(if (focused || error != null) 2.dp else 1.dp, edge, Corners.control)
            .padding(start = Space.l, end = if (password || trailing != null) Space.xs else Space.l),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(Modifier.weight(1f).padding(vertical = Space.m), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty() && placeholder != null) Text(placeholder, style = style, color = c.inkSoft)
            inner()
          }
          if (password) LwIconButton(if (shown) LwIcons.VisibilityOff else LwIcons.Visibility, if (shown) "Hide password" else "Show password", { shown = !shown }, tint = c.inkSoft)
          trailing?.invoke()
        }
        when {
          error != null -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(LwIcons.Error, null, Modifier.padding(top = 1.dp).size(Sizes.iconTiny), tint = c.danger)
            Text(error, style = MaterialTheme.typography.bodySmall, color = c.danger)
          }
          help != null -> Text(help, style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
        }
      }
    },
  )
}

/** Search in a list. Filled and borderless, so it looks different from a form field. */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  BasicTextField(
    value, onValueChange, modifier.fillMaxWidth(), singleLine = true,
    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    decorationBox = { inner ->
      Row(
        Modifier.fillMaxWidth().heightIn(min = Space.target).clip(Corners.control).background(c.sunken).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(LwIcons.Search, null, Modifier.size(Sizes.iconSmall), tint = c.inkSoft)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = Space.s), contentAlignment = Alignment.CenterStart) {
          if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = c.inkSoft)
          inner()
        }
        if (value.isNotEmpty()) LwIconButton(LwIcons.Close, "Clear search", { onValueChange("") }, tint = c.inkSoft)
      }
    },
  )
}

/** Replaces the chat's top bar while searching in it. [position] = "3 of 12" or null when nothing matches. */
@Composable
fun FindBar(query: String, onQuery: (String) -> Unit, position: String?, onOlder: () -> Unit, onNewer: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  val requester = remember { FocusRequester() }
  LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
  Column(modifier.background(c.paper)) {
    Row(Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      LwIconButton(LwIcons.ArrowBack, "Close search", onClose)
      BasicTextField(
        query, onQuery, Modifier.weight(1f).focusRequester(requester), singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onOlder() }),
        decorationBox = { inner ->
          Column {
            Box(contentAlignment = Alignment.CenterStart) {
              if (query.isEmpty()) Text("Search this chat", style = MaterialTheme.typography.bodyLarge, color = c.inkSoft)
              inner()
            }
            if (query.isNotBlank()) Text(position ?: "Nothing found", style = MaterialTheme.typography.labelMedium, color = c.inkSoft)
          }
        },
      )
      LwIconButton(LwIcons.ArrowUp, "Older match", onOlder, enabled = position != null)
      LwIconButton(LwIcons.ArrowDown, "Newer match", onNewer, enabled = position != null)
    }
    HorizontalDivider(color = c.line)
  }
}
