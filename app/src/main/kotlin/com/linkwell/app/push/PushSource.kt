package com.linkwell.app.push

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.linkwell.app.BuildConfig
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Firebase, only for its push messages. [getToken][FirebaseMessaging.getToken] and [deleteToken][FirebaseMessaging.deleteToken] are
 * deprecated in favour of installation ids since 25.1; why they are still used: see _CONTEXT.md#decisions.
 */
@Suppress("DEPRECATION")
class FirebaseSource private constructor() : PushSource {
  override suspend fun token(): String = FirebaseMessaging.getInstance().token.await()
  override suspend fun delete() { FirebaseMessaging.getInstance().deleteToken().await() }

  private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { t ->
      val e = t.exception
      if (e != null) cont.resumeWithException(e) else if (t.isCanceled) cont.cancel() else cont.resume(t.result)
    }
  }

  companion object {
    /** Null: this build was made without the Firebase values, or Firebase cannot start here. The app then has no push. */
    fun start(context: Context): FirebaseSource? {
      if (BuildConfig.FIREBASE_APP_ID.isEmpty()) return null
      return runCatching {
        val options = FirebaseOptions.Builder().setApplicationId(BuildConfig.FIREBASE_APP_ID).setApiKey(BuildConfig.FIREBASE_API_KEY)
          .setProjectId(BuildConfig.FIREBASE_PROJECT_ID).setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID).build()
        FirebaseApp.initializeApp(context, options)
        FirebaseSource()
      }.getOrNull()
    }
  }
}

/** Not among the things a sign-out erases: it has to remember what is still to be done after one. */
class SavedPushMemory(private val sp: SharedPreferences) : PushMemory {
  override var registeredFor: String?
    get() = sp.getString("for", null)
    set(v) = sp.edit(commit = true) { putString("for", v) }
  override var fingerprint: String?
    get() = sp.getString("print", null)
    set(v) = sp.edit(commit = true) { putString("print", v) }
  override var hasToken: Boolean
    get() = sp.getBoolean("has", false)
    set(v) = sp.edit(commit = true) { putBoolean("has", v) }
  override var dropPending: Boolean
    get() = sp.getBoolean("drop", false)
    set(v) = sp.edit(commit = true) { putBoolean("drop", v) }
}
