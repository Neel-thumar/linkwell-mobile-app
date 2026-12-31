package com.linkwell.app.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** The second icon "LinkWell Voice" (an activity-alias of MainActivity in the manifest). */
object VoiceIcon {
  /** The manifest's names start with the code's package, also in the Dev app. */
  private const val NAME = "com.linkwell.app.VoiceLauncher"
  private fun component(context: Context) = ComponentName(context.packageName, NAME)

  fun openedBy(intent: Intent): Boolean = intent.component?.className == NAME

  fun shown(context: Context): Boolean = context.packageManager.getComponentEnabledSetting(component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

  fun show(context: Context, on: Boolean) = context.packageManager.setComponentEnabledSetting(
    component(context), if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP,
  )
}
