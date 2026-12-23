package com.linkwell.app.ui.chat

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavKey

/**
 * STUB (package D): privacy of one chat in plain words; behind "Advanced" the complete key tools (show, copy, enter, make a new one).
 * [enterKey]: come straight to "Type a chat key" (from the unlock sheet). After a new key: open(ChatCodeKey(chatId, justMade = true)).
 * Replaces ChatKeyScreen.kt, which is deleted then.
 */
@Composable
fun ChatPrivacyScreen(chatId: String, enterKey: Boolean, open: (NavKey) -> Unit, back: () -> Unit) = ChatKeyScreen(chatId, back)
