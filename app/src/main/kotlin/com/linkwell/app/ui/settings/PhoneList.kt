package com.linkwell.app.ui.settings

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.hub.AppSessionDto
import com.linkwell.core.hub.DeviceDto

enum class PhoneKind { Phone, Computer }

/**
 * One line of "My phones". The server keeps two things: the device (gets and sends messages) and the sign-in to the account
 * (starts chats, adds people). A phone with a new enough LinkWell has linked them; else they can only be matched by name.
 */
data class MyPhone(
  /** Null for a sign-in without a device of the same name. */
  val deviceId: String?,
  val name: String,
  val kind: PhoneKind,
  val current: Boolean = false,
  /** Its sign-in is linked: it ends together with the device. */
  val linked: Boolean = false,
  /** Unlinked account sign-ins, by name; signing out has to end each of them. */
  val sessionIds: List<String> = emptyList(),
  val lastUsed: String? = null,
  /** When it was added; null from an older server. */
  val added: String? = null,
  /** Another phone in the list has the same name, so [sessionIds] may be its sign-in too. */
  val sameName: Boolean = false,
  /** No sign-in was found for this phone, but there are some that may belong to any phone. */
  val unsure: Boolean = false,
)

/** Switched-off devices are left out (the server cannot delete them). This phone comes first. */
internal fun myPhones(devices: List<DeviceDto>, sessions: List<AppSessionDto>, myDeviceId: String): List<MyPhone> {
  val active = devices.filter { it.status == "active" }
  val others = active.filter { it.id != myDeviceId }
  // Never this phone's own sign-in, not even for another phone with its name.
  val (linked, unlinked) = sessions.filter { !it.current }.partition { s -> others.any { it.id == s.deviceId } }
  val byDevice = linked.groupBy { it.deviceId }
  // Linked to this phone's or a switched-off device: nobody else's, so no name decides about it.
  val signIns = unlinked.filter { it.deviceId == null }.groupBy { it.label.orEmpty() }
  val names = others.filter { it.id !in byDevice }.mapNotNull { AccountFlows.label(it.name) }.toSet()
  val loose = unlinked.filter { it.deviceId != null || it.label.isNullOrEmpty() || it.label !in names }
  val mine = active.filter { it.id == myDeviceId }.map { MyPhone(it.id, shortName(it.name), PhoneKind.Phone, current = true, added = it.createdAt) }
  val rest = others.map { d ->
    byDevice[d.id]?.let { own ->
      return@map MyPhone(d.id, shortName(d.name), kindOf(d.name), linked = true, lastUsed = own.maxOf { it.lastSeenAt }.ifEmpty { null }, added = d.createdAt)
    }
    val label = AccountFlows.label(d.name).orEmpty()
    val found = if (label.isEmpty()) emptyList() else signIns[label].orEmpty()
    val twins = others.count { it.id !in byDevice && AccountFlows.label(it.name).orEmpty() == label } > 1
    MyPhone(
      d.id, shortName(d.name), kindOf(d.name), sessionIds = found.map { it.id }, lastUsed = if (twins) null else found.maxOfOrNull { it.lastSeenAt }?.ifEmpty { null },
      added = d.createdAt, sameName = twins, unsure = found.isEmpty() && loose.any { it.deviceId == null },
    )
  }
  val strays = loose.map { MyPhone(null, shortName(it.label.orEmpty()), PhoneKind.Phone, sessionIds = listOf(it.id), lastUsed = it.lastSeenAt.ifEmpty { null }) }
  return mine + rest.sortedBy { it.kind } + strays
}

// AccountFlows.createScriptChat names a computer "<title> script".
private fun kindOf(name: String) = if (name.endsWith(" script")) PhoneKind.Computer else PhoneKind.Phone

internal fun shortName(name: String): String =
  name.removePrefix("LinkWell · ").removeSuffix(" script").trim().replaceFirstChar { it.uppercase() }.ifEmpty { "Phone" }

/** [short]: what matters now, in two lines. [more]: the rest, for who asks. */
internal data class SignOutWords(val short: String, val more: String)

/**
 * Exactly what signing [phone] out does (AccountFlows.signOutPhone), no more.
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
      "It also can't start chats or add people anymore.".takeIf { phone.linked || phone.sessionIds.isNotEmpty() },
      "It may still be able to start chats and add people.".takeIf { !signInsKnown },
      "It may still be able to start chats and add people. If this list has a line you don't know, sign that out too.".takeIf { signInsKnown && phone.unsure },
      "To use it again, someone has to sign in to your account on it.",
      "Another phone has the same name, so that one may ask you to sign in again too.".takeIf { phone.sameName && phone.sessionIds.isNotEmpty() },
    ).joinToString(" "),
  )
}

/** What is true once it worked. "Signed out" only when nothing of the phone is known to be left. */
internal fun signedOutLine(phone: MyPhone, signInsKnown: Boolean): String = when {
  phone.deviceId == null -> "${phone.name} can't start chats anymore"
  phone.kind == PhoneKind.Phone && (!signInsKnown || phone.unsure) -> "${phone.name} gets no more messages"
  else -> "${phone.name} is signed out"
}
