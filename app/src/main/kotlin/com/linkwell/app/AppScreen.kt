package com.linkwell.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.linkwell.app.calls.CallActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Is the app itself on screen? Like ProcessLifecycleOwner, but [CallActivity] does not count: over the lock screen it shows only a
 * call, so the app lock's time away goes on, nothing is synced and no open chat is marked as read.
 */
class AppScreen : LifecycleOwner, Application.ActivityLifecycleCallbacks {
  private val registry = LifecycleRegistry(this)
  override val lifecycle: Lifecycle get() = registry
  private val main = Handler(Looper.getMainLooper())
  private var started = 0
  private val _visible = MutableStateFlow(false)
  val visible: StateFlow<Boolean> = _visible.asStateFlow()

  // Turning the phone stops and starts the activity: that is not leaving.
  private val leave = Runnable { _visible.value = false; registry.currentState = Lifecycle.State.CREATED }

  fun install(app: Application) {
    registry.currentState = Lifecycle.State.CREATED
    app.registerActivityLifecycleCallbacks(this)
  }

  override fun onActivityStarted(activity: Activity) {
    if (activity is CallActivity) return
    started++
    main.removeCallbacks(leave)
    _visible.value = true
    registry.currentState = Lifecycle.State.STARTED
  }

  override fun onActivityStopped(activity: Activity) {
    if (activity is CallActivity) return
    if (--started == 0) main.postDelayed(leave, LEAVE_MS)
  }

  override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
  override fun onActivityResumed(activity: Activity) = Unit
  override fun onActivityPaused(activity: Activity) = Unit
  override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
  override fun onActivityDestroyed(activity: Activity) = Unit

  private companion object { const val LEAVE_MS = 700L }
}
