package com.linkwell.app

import android.app.Application
import android.content.Context
import com.linkwell.app.sync.ForegroundSync

class LinkWellApp : Application() {
  lateinit var container: AppContainer
    private set
  lateinit var sync: ForegroundSync
    private set
  lateinit var lock: com.linkwell.app.ui.lock.AppLock
    private set
  lateinit var updates: com.linkwell.app.update.UpdateManager
    private set

  lateinit var push: com.linkwell.app.push.PushCenter
    private set

  /** Whether the app (not just a call) is on screen. */
  lateinit var screen: AppScreen
    private set

  lateinit var calls: com.linkwell.app.calls.CallController
    private set

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
    screen = AppScreen().also { it.install(this) }
    lock = com.linkwell.app.ui.lock.AppLock(container.prefs).also { it.install(screen.lifecycle) }
    // Not ForegroundSync.install(): the page of a call over the lock screen must not start it.
    sync = ForegroundSync(container).also { screen.lifecycle.addObserver(it) }
    calls = com.linkwell.app.calls.CallController(this, container, screen)
    push = com.linkwell.app.push.PushCenter(this, container, calls, screen, lock)
    calls.missed = push::missedCall
    calls.install()
    push.install()
    updates = com.linkwell.app.update.UpdateManager(this).also { it.install() }
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    // In the background nothing is drawn: give the pictures back, so Android keeps the app alive longer.
    if (level >= TRIM_MEMORY_BACKGROUND) container.images.clear() else if (level >= TRIM_MEMORY_UI_HIDDEN) container.images.trim()
  }
}

val Context.app: LinkWellApp get() = applicationContext as LinkWellApp
