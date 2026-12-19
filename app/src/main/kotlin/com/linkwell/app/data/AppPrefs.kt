package com.linkwell.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** When the app lock asks again after LinkWell went to the background. */
enum class LockAfter(val seconds: Long, val label: String) {
  IMMEDIATELY(0, "Immediately"),
  ONE_MINUTE(60, "After 1 minute"),
  FIVE_MINUTES(300, "After 5 minutes"),
}

/**
 * App-wide settings of this phone (not secret, so plain SharedPreferences).
 * Each setting is a StateFlow so the UI and MainActivity react at once.
 * Kept across sign-out on purpose: they describe the phone, not the account.
 */
class AppPrefs(context: Context) {
  private val sp = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

  private val _theme = MutableStateFlow(enumOr(sp.getString(THEME, null), ThemeMode.SYSTEM))
  val theme: StateFlow<ThemeMode> = _theme.asStateFlow()
  fun setTheme(v: ThemeMode) { sp.edit().putString(THEME, v.name).apply(); _theme.value = v }

  /** Ask for fingerprint, face or screen lock when LinkWell opens. */
  private val _appLock = MutableStateFlow(sp.getBoolean(APP_LOCK, false))
  val appLock: StateFlow<Boolean> = _appLock.asStateFlow()
  fun setAppLock(v: Boolean) { sp.edit().putBoolean(APP_LOCK, v).apply(); _appLock.value = v }

  private val _lockAfter = MutableStateFlow(enumOr(sp.getString(LOCK_AFTER, null), LockAfter.ONE_MINUTE))
  val lockAfter: StateFlow<LockAfter> = _lockAfter.asStateFlow()
  fun setLockAfter(v: LockAfter) { sp.edit().putString(LOCK_AFTER, v.name).apply(); _lockAfter.value = v }

  /** Blocks screenshots and screen recording, and blanks the app in Recents (FLAG_SECURE). */
  private val _secureScreen = MutableStateFlow(sp.getBoolean(SECURE_SCREEN, false))
  val secureScreen: StateFlow<Boolean> = _secureScreen.asStateFlow()
  fun setSecureScreen(v: Boolean) { sp.edit().putBoolean(SECURE_SCREEN, v).apply(); _secureScreen.value = v }

  /** Enter sends the message (instead of a new line). */
  private val _enterSends = MutableStateFlow(sp.getBoolean(ENTER_SENDS, false))
  val enterSends: StateFlow<Boolean> = _enterSends.asStateFlow()
  fun setEnterSends(v: Boolean) { sp.edit().putBoolean(ENTER_SENDS, v).apply(); _enterSends.value = v }

  /** Download received photos and voice messages as soon as they arrive (other files wait for a tap). */
  private val _autoDownload = MutableStateFlow(sp.getBoolean(AUTO_DOWNLOAD, true))
  val autoDownload: StateFlow<Boolean> = _autoDownload.asStateFlow()
  fun setAutoDownload(v: Boolean) { sp.edit().putBoolean(AUTO_DOWNLOAD, v).apply(); _autoDownload.value = v }

  /** Wallpaper for chats without their own (same format as chat_prefs.wallpaper). */
  private val _wallpaper = MutableStateFlow(sp.getString(WALLPAPER, null))
  val defaultWallpaper: StateFlow<String?> = _wallpaper.asStateFlow()
  fun setDefaultWallpaper(v: String?) { sp.edit().putString(WALLPAPER, v).apply(); _wallpaper.value = v }

  /** Message text size in chats (1.0 = normal). */
  private val _textScale = MutableStateFlow(sp.getFloat(TEXT_SCALE, 1f))
  val textScale: StateFlow<Float> = _textScale.asStateFlow()
  fun setTextScale(v: Float) { sp.edit().putFloat(TEXT_SCALE, v).apply(); _textScale.value = v }

  /** Version of the profile photo this device uploaded (the hub does not list me among my peers). Cleared on sign-out. */
  private val _myAvatar = MutableStateFlow(sp.getString(MY_AVATAR, null))
  val myAvatarVersion: StateFlow<String?> = _myAvatar.asStateFlow()
  fun setMyAvatarVersion(v: String?) { sp.edit().putString(MY_AVATAR, v).apply(); _myAvatar.value = v }

  private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
    name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

  private companion object {
    const val THEME = "theme"
    const val APP_LOCK = "app_lock"
    const val LOCK_AFTER = "lock_after"
    const val SECURE_SCREEN = "secure_screen"
    const val ENTER_SENDS = "enter_sends"
    const val MY_AVATAR = "my_avatar_version"
    const val AUTO_DOWNLOAD = "auto_download"
    const val WALLPAPER = "default_wallpaper"
    const val TEXT_SCALE = "text_scale"
  }
}
