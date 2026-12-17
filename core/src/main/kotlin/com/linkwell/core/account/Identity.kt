package com.linkwell.core.account

/**
 * This phone's identity on one hub. [token] is the long-lived device token used
 * for messages. [password] is kept (encrypted on the phone) only for accounts that
 * signed in with a password, so the app can reopen the 8-hour account session
 * when the user creates a chat or adds a device. A phone added by pairing QR has
 * no password and cannot manage chats (see [canManage]).
 */
data class Identity(
  val server: String,
  val deviceId: String,
  val deviceName: String,
  val token: String,
  val username: String,
  val password: String?,
) {
  val canManage: Boolean get() = password != null
}
