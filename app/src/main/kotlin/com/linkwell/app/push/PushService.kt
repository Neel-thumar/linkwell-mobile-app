package com.linkwell.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.linkwell.app.app
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Google hands over the hub's pushes here, on its own thread, also when the app was closed. The process may only be sure to live
 * until this returns, so the work is waited for.
 */
class PushService : FirebaseMessagingService() {
  override fun onMessageReceived(message: RemoteMessage) {
    val event = pushEventOf(message.data) ?: return
    runBlocking { withTimeoutOrNull(WORK_MS) { runCatching { app.push.received(event) } } }
  }

  @Deprecated("See FirebaseSource")
  override fun onNewToken(token: String) = app.push.newToken()

  private companion object { const val WORK_MS = 9_000L }
}
