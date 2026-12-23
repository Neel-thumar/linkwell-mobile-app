package com.linkwell.app.calls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.linkwell.app.R
import com.linkwell.app.app
import com.linkwell.core.hub.IncomingCallDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * An incoming call while the app is closed. The notification itself rings (its channel's sound, repeated) and ends by itself; over
 * the lock screen Android opens [CallActivity] instead. Ids only in its intents.
 */
object RingNotification {
  private const val CHANNEL = "ringing"
  private const val ID = 4102
  private const val EXTRA_CALL = "call"

  fun show(context: Context, call: IncomingCallDto, caller: String) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
      setSound(
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
      )
      enableVibration(true)
      vibrationPattern = longArrayOf(0, 700, 900)
      lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    })
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val page = PendingIntent.getActivity(context, 1, CallActivity.intent(context, call, answer = false), flags)
    // An activity and not a receiver: only a visible page may start the microphone.
    val answer = PendingIntent.getActivity(context, 2, CallActivity.intent(context, call, answer = true), flags)
    val decline = PendingIntent.getBroadcast(context, 3, Intent(context, DeclineReceiver::class.java).putExtra(EXTRA_CALL, call.id), flags)
    val kind = if (call.video) "Video call" else "Voice call"
    fun builder() = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_call_fill).setColor(context.getColor(R.color.brand_leaf))
      .setContentTitle(caller).setContentText(kind).setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setOngoing(true).setContentIntent(page).setFullScreenIntent(page, true)
      .setTimeoutAfter(call.expiresInSeconds.coerceAtLeast(1) * 1000L)
      .addExtras(androidx.core.os.bundleOf(EXTRA_CALL to call.id))
    fun post(n: Notification) = manager.notify(ID, n.apply { this.flags = this.flags or Notification.FLAG_INSISTENT })
    val person = Person.Builder().setName(caller).setImportant(true).build()
    // Some phones refuse the call style; the plain one has the same two buttons.
    runCatching { post(builder().setStyle(NotificationCompat.CallStyle.forIncomingCall(person, decline, answer).setIsVideo(call.video)).build()) }
      .onFailure { runCatching { post(builder().addAction(R.drawable.ic_call_end_fill, "Decline", decline).addAction(R.drawable.ic_call_fill, "Answer", answer).build()) } }
  }

  /** [callId]: only when it is this call that is shown. */
  fun cancel(context: Context, callId: String? = null) {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (callId == null || manager.activeNotifications.any { it.id == ID && it.notification.extras.getString(EXTRA_CALL) == callId }) manager.cancel(ID)
  }

  internal fun callOf(intent: Intent): String? = intent.getStringExtra(EXTRA_CALL)
}

class DeclineReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val id = RingNotification.callOf(intent) ?: return
    val done = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
      try { withTimeoutOrNull(8_000) { context.app.calls.declineFromNotification(id) } } finally { done.finish() }
    }
  }
}
