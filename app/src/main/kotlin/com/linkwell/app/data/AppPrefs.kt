package com.linkwell.app.data

import android.content.Context
import com.linkwell.app.BuildConfig
import com.linkwell.app.ui.theme.VoiceLook
import com.linkwell.app.voice.Hearing
import com.linkwell.app.voice.Voice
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

  // ---- voice mode ----

  /** The chat voice mode talks to. May be gone, or of another account. */
  private val _voiceChat = MutableStateFlow(sp.getString(VOICE_CHAT, null))
  val voiceChat: StateFlow<String?> = _voiceChat.asStateFlow()
  fun setVoiceChat(v: String?) { sp.edit().putString(VOICE_CHAT, v).apply(); _voiceChat.value = v }

  private val _voice = MutableStateFlow(Voice.of(sp.getString(VOICE, null)))
  val voice: StateFlow<Voice> = _voice.asStateFlow()
  fun setVoice(v: Voice) { sp.edit().putString(VOICE, v.id).apply(); _voice.value = v }

  /** Who listens, and to which language. */
  private val _hearing = MutableStateFlow(Hearing.of(sp.getString(HEARING, null)))
  val hearing: StateFlow<Hearing> = _hearing.asStateFlow()
  fun setHearing(v: Hearing) { sp.edit().putString(HEARING, v.id).apply(); _hearing.value = v }

  /** How the voice page looks. */
  private val _voiceLook = MutableStateFlow(VoiceLook.of(sp.getString(VOICE_LOOK, null)))
  val voiceLook: StateFlow<VoiceLook> = _voiceLook.asStateFlow()
  fun setVoiceLook(v: VoiceLook) { sp.edit().putString(VOICE_LOOK, v.id).apply(); _voiceLook.value = v }

  /** The chat the voice button and the voice icon open. Null: the one talked to last ([voiceChat]). */
  private val _voiceHome = MutableStateFlow(sp.getString(VOICE_HOME, null))
  val voiceHome: StateFlow<String?> = _voiceHome.asStateFlow()
  fun setVoiceHome(v: String?) { sp.edit().putString(VOICE_HOME, v).apply(); _voiceHome.value = v }

  /** The voice button on the Chats page. */
  private val _voiceButton = MutableStateFlow(sp.getBoolean(VOICE_BUTTON, true))
  val voiceButton: StateFlow<Boolean> = _voiceButton.asStateFlow()
  fun setVoiceButton(v: Boolean) { sp.edit().putBoolean(VOICE_BUTTON, v).apply(); _voiceButton.value = v }

  /** 1.0 = the voice's own speed. */
  private val _voiceSpeed = MutableStateFlow(sp.getFloat(VOICE_SPEED, 1f))
  val voiceSpeed: StateFlow<Float> = _voiceSpeed.asStateFlow()
  fun setVoiceSpeed(v: Float) { sp.edit().putFloat(VOICE_SPEED, v).apply(); _voiceSpeed.value = v }

  /** Listen again by itself after each answer. */
  private val _handsFree = MutableStateFlow(sp.getBoolean(HANDS_FREE, false))
  val handsFree: StateFlow<Boolean> = _handsFree.asStateFlow()
  fun setHandsFree(v: Boolean) { sp.edit().putBoolean(HANDS_FREE, v).apply(); _handsFree.value = v }

  /** Understand speech on this phone only (Android 12, not on every phone: then this has no effect). */
  private val _hearOnPhone = MutableStateFlow(sp.getBoolean(HEAR_ON_PHONE, true))
  val hearOnPhone: StateFlow<Boolean> = _hearOnPhone.asStateFlow()
  fun setHearOnPhone(v: Boolean) { sp.edit().putBoolean(HEAR_ON_PHONE, v).apply(); _hearOnPhone.value = v }

  /** Show how long each step of an answer took. */
  private val _voiceTimes = MutableStateFlow(sp.getBoolean(VOICE_TIMES, BuildConfig.DEBUG))
  val voiceTimes: StateFlow<Boolean> = _voiceTimes.asStateFlow()
  fun setVoiceTimes(v: Boolean) { sp.edit().putBoolean(VOICE_TIMES, v).apply(); _voiceTimes.value = v }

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
    const val VOICE_CHAT = "voice_chat"
    const val VOICE = "voice"
    const val HEARING = "voice_hearing"
    const val VOICE_HOME = "voice_home"
    const val VOICE_BUTTON = "voice_button"
    const val VOICE_LOOK = "voice_look"
    const val VOICE_SPEED = "voice_speed"
    const val HANDS_FREE = "voice_hands_free"
    const val HEAR_ON_PHONE = "voice_hear_on_phone"
    const val VOICE_TIMES = "voice_times"
  }
}
