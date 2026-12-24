package com.linkwell.app.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.os.bundleOf
import com.linkwell.app.MainActivity
import com.linkwell.app.R
import com.linkwell.app.ui.share.ChatShortcuts

/**
 * The notification for new messages: one for all chats (see [Waiting]), never with a name or any words of a message. What it stands
 * for is kept in the notification itself, so it survives the end of the process and is gone when the person swipes it away.
 */
class MessageNotices(private val context: Context, private val manager: NotificationManager) {
  // Android needs a moment until a new notification is among the active ones.
  private var last: Waiting? = null
  private var lastAt = 0L

  private fun waiting(): Waiting? {
    if (System.currentTimeMillis() - lastAt > SETTLE_MS) {
      last = manager.activeNotifications.firstOrNull { it.id == ID }?.notification?.extras?.let { Waiting(it.getStringArray(CHATS).orEmpty().toList(), it.getLong(SOUNDED)) }
    }
    return last
  }

  @Synchronized
  fun show(chatId: String) {
    val (next, sound) = waiting().with(chatId, System.currentTimeMillis())
    post(next, sound)
  }

  /** The chat was opened or read: it no longer counts. */
  @Synchronized
  fun read(chatId: String) {
    manager.cancel(chatId, MISSED)
    val now = waiting() ?: return
    if (chatId !in now.chats) return
    val left = now.without(chatId)
    if (left != null) post(left, sound = false) else clearMessages()
  }

  @Synchronized
  fun clear() {
    clearMessages()
    runCatching { manager.activeNotifications.filter { it.id == MISSED }.forEach { manager.cancel(it.tag, MISSED) } }
  }

  private fun clearMessages() { manager.cancel(ID); last = null; lastAt = System.currentTimeMillis() }

  private fun post(waiting: Waiting, sound: Boolean) {
    last = waiting; lastAt = System.currentTimeMillis()
    manager.notify(
      ID,
      builder().setContentTitle(waiting.text).setContentIntent(open(ID, waiting.opens)).setNumber(waiting.chats.size)
        .setCategory(NotificationCompat.CATEGORY_MESSAGE).setSilent(!sound)
        .addExtras(bundleOf(CHATS to waiting.chats.toTypedArray(), SOUNDED to waiting.soundedAt)).build(),
    )
  }

  /** A call rang while the app was closed and nobody answered. Quiet: the phone rang already. */
  fun missedCall(chatId: String) = manager.notify(
    chatId, MISSED, builder().setSmallIcon(R.drawable.ic_call_fill).setContentTitle("Missed call").setContentIntent(open(chatId.hashCode(), chatId))
      .setCategory(NotificationCompat.CATEGORY_MISSED_CALL).setSilent(true).build(),
  )

  fun test() = manager.notify(
    TEST, builder().setContentTitle("Notifications work").setContentText("New messages show up here like this.").setContentIntent(open(TEST, null)).build(),
  )

  private fun builder(): NotificationCompat.Builder {
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "New messages", NotificationManager.IMPORTANCE_HIGH))
    return NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setColor(context.getColor(R.color.brand_leaf))
      .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
  }

  /** Opens the app itself, behind its lock; MainActivity takes the chat from there. */
  private fun open(code: Int, chatId: String?): PendingIntent = PendingIntent.getActivity(
    context, code, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(ChatShortcuts.EXTRA_CHAT_ID, chatId),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
  )

  private companion object {
    const val CHANNEL = "messages"
    const val ID = 4201
    const val MISSED = 4202
    const val TEST = 4203
    const val CHATS = "linkwell.chats"
    const val SOUNDED = "linkwell.sounded"
    const val SETTLE_MS = 1_500L
  }
}
