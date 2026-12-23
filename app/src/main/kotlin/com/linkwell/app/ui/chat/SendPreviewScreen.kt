package com.linkwell.app.ui.chat

import androidx.compose.runtime.Composable
import com.linkwell.app.SendContent
import com.linkwell.app.ui.components.NotBuilt

/**
 * STUB (package C): what was picked, before it is sent: photos with remove buttons, or a file with name and size, a caption and **Send**.
 * Prepare and send in AppScope, then [sent]. [back] sends nothing. Spec 4.6.
 */
@Composable
fun SendPreviewScreen(chatId: String, content: SendContent, back: () -> Unit, sent: () -> Unit) = NotBuilt("Send", back)
