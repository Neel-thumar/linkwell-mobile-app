package com.linkwell.app.calls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.linkwell.app.MainActivity

/**
 * Keeps the microphone and the call alive while the user is in another app during a call
 * (Android stops microphone use of background apps without a foreground service). Runs only
 * for the length of a call; the "Call in progress" notification is required by Android.
 */
class CallService : Service() {
  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val name = intent?.getStringExtra(EXTRA_NAME).orEmpty()
    val nm = getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(NotificationChannel(CHANNEL, "Call in progress", NotificationManager.IMPORTANCE_LOW))
    val page = if (intent?.getBooleanExtra(EXTRA_OWN_PAGE, false) == true) CallActivity::class.java else MainActivity::class.java
    val open = PendingIntent.getActivity(
      this, 0, Intent(this, page).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val n: Notification = NotificationCompat.Builder(this, CHANNEL)
      .setSmallIcon(com.linkwell.app.R.drawable.ic_call_fill)
      .setContentTitle("Call in progress")
      .setContentText(name.ifBlank { "LinkWell" })
      .setOngoing(true).setCategory(NotificationCompat.CATEGORY_CALL).setContentIntent(open).build()
    if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(ID, n)
    return START_NOT_STICKY
  }

  companion object {
    private const val CHANNEL = "calls"
    private const val ID = 4101
    private const val EXTRA_NAME = "name"
    private const val EXTRA_OWN_PAGE = "own_page"

    /** [ownPage]: the call is on [CallActivity], not in the app. */
    fun start(context: Context, peerName: String, ownPage: Boolean) {
      runCatching { androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, CallService::class.java).putExtra(EXTRA_NAME, peerName).putExtra(EXTRA_OWN_PAGE, ownPage)) }
    }

    fun stop(context: Context) { context.stopService(Intent(context, CallService::class.java)) }
  }
}
