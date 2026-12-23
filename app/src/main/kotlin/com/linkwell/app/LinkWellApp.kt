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

  lateinit var calls: com.linkwell.app.calls.CallController
    private set

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
    sync = ForegroundSync(container).also { it.install() }
    calls = com.linkwell.app.calls.CallController(this, container).also { it.install() }
    lock = com.linkwell.app.ui.lock.AppLock(container.prefs).also { it.install() }
    updates = com.linkwell.app.update.UpdateManager(this).also { it.install() }
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    // In the background nothing is drawn: give the pictures back, so Android keeps the app alive longer.
    if (level >= TRIM_MEMORY_BACKGROUND) container.images.clear() else if (level >= TRIM_MEMORY_UI_HIDDEN) container.images.trim()
  }
}

val Context.app: LinkWellApp get() = applicationContext as LinkWellApp
