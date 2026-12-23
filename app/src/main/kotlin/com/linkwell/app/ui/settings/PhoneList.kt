package com.linkwell.app.ui.settings

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.hub.AppSessionDto
import com.linkwell.core.hub.DeviceDto

enum class PhoneKind { Phone, Computer }

/**
 * One line of "My phones". The server keeps two unconnected things: the device (gets and sends messages) and the
 * sign-in to the account (starts chats, adds people). They can only be matched by name.
 */
data class MyPhone(
  /** Null for a sign-in without a device of the same name. */
  val deviceId: String?,
  val name: String,
  val kind: PhoneKind,
  val current: Boolean = false,
  /** Account sign-ins under this name; signing out ends all of them. */
  val sessionIds: List<String> = emptyList(),
  val lastUsed: String? = null,
  /** When it was added; null from an older server. */
  val added: String? = null,
  /** Another phone in the list has the same name, so [sessionIds] may be its sign-in too. */
  val sameName: Boolean = false,
)

/** Switched-off devices are left out (the server cannot delete them). This phone comes first. */
internal fun myPhones(devices: List<DeviceDto>, sessions: List<AppSessionDto>, myDeviceId: String): List<MyPhone> {
  val active = devices.filter { it.status == "active" }
  val others = active.filter { it.id != myDeviceId }
  // Never this phone's own sign-in, not even for another phone with its name.
  val signIns = sessions.filter { !it.current }.groupBy { it.label.orEmpty() }
  val mine = active.filter { it.id == myDeviceId }.map { MyPhone(it.id, shortName(it.name), PhoneKind.Phone, current = true, added = it.createdAt) }
  val rest = others.map { d ->
    val label = AccountFlows.label(d.name).orEmpty()
    val found = if (label.isEmpty()) emptyList() else signIns[label].orEmpty()
    val twins = others.count { AccountFlows.label(it.name).orEmpty() == label } > 1
    MyPhone(d.id, shortName(d.name), kindOf(d.name), sessionIds = found.map { it.id }, lastUsed = if (twins) null else found.maxOfOrNull { it.lastSeenAt }?.ifEmpty { null }, added = d.createdAt, sameName = twins)
  }
  val names = others.mapNotNull { AccountFlows.label(it.name) }.toSet()
  val loose = signIns.filterKeys { it.isEmpty() || it !in names }.values.flatten()
    .map { MyPhone(null, shortName(it.label.orEmpty()), PhoneKind.Phone, sessionIds = listOf(it.id), lastUsed = it.lastSeenAt.ifEmpty { null }) }
  return mine + rest.sortedBy { it.kind } + loose
}

// AccountFlows.createScriptChat names a computer "<title> script".
private fun kindOf(name: String) = if (name.endsWith(" script")) PhoneKind.Computer else PhoneKind.Phone

internal fun shortName(name: String): String =
  name.removePrefix("LinkWell · ").removeSuffix(" script").trim().replaceFirstChar { it.uppercase() }.ifEmpty { "Phone" }

/** [short]: what matters now, in two lines. [more]: the rest, for who asks. */
internal data class SignOutWords(val short: String, val more: String)

/**
 * Exactly what signing [phone] out does (AccountFlows.disableDevice and revokeAppSession), no more.
 * [signInsKnown] false: an older server that does not list account sign-ins, so they cannot be ended from here.
 */
internal fun signOutWords(phone: MyPhone, signInsKnown: Boolean): SignOutWords = when {
  phone.deviceId == null -> SignOutWords(
    "It can't start chats or add people anymore. Chats already on it stay there.", "LinkWell can't tell whether it still gets messages.",
  )
  phone.kind == PhoneKind.Computer -> SignOutWords(
    "It stops getting your actions and can't send messages. Messages already on it stay there.", "To use it again, open Chat info of its chat and tap Set up the computer again.",
  )
  else -> SignOutWords(
    "It stops getting and sending messages. Chats already on it stay there.",
    listOfNotNull(
      "LinkWell can't delete those chats from here.",
      "It also can't start chats or add people anymore.".takeIf { phone.sessionIds.isNotEmpty() },
      "It may still be able to start chats and add people.".takeIf { !signInsKnown },
      "To use it again, someone has to enter your password on it.",
      "Another phone has the same name, so that one may ask for your password too.".takeIf { phone.sameName && phone.sessionIds.isNotEmpty() },
    ).joinToString(" "),
  )
}

/** The device is off, but ending its account sign-in failed. */
internal class HalfSignedOut(cause: Throwable) : Exception(cause)
