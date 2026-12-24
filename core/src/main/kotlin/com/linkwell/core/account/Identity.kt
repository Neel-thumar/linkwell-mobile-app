package com.linkwell.core.account

/**
 * This phone's identity on one hub. [token] is the long-lived device token used
 * for messages. Managing chats needs the account:
 * - [appToken]: the app session token (`hubs_`, 365 days, 60 days idle) on hubs
 *   with `app-sessions`. The password is then never stored.
 * - [password]: only on older hubs without app sessions, to reopen the 8-hour
 *   cookie session. Swapped for an [appToken] once the hub supports it.
 * A phone added by pairing QR has neither and cannot manage chats (see [canManage]).
 */
data class Identity(
  val server: String,
  val deviceId: String,
  val deviceName: String,
  val token: String,
  val username: String,
  val password: String?,
  val appToken: String? = null,
  /** The hub knows that the sign-in of [appToken] runs on [deviceId]: switching the device off ends both. A new [appToken] starts with false. */
  val linked: Boolean = false,
  /** Last signed in with Google: the account has most likely no password, so Google is asked first. */
  val viaGoogle: Boolean = false,
) {
  val canManage: Boolean get() = appToken != null || password != null
}
