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
}

val Context.app: LinkWellApp get() = applicationContext as LinkWellApp
