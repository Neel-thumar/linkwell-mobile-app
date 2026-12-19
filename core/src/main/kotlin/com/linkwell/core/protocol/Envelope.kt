package com.linkwell.core.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * LinkWell protocol v1: what our apps put inside a hub "json" channel message.
 * The hub only relays it; every LinkWell app applies the rules. Full spec:
 * _context/message-protocol.md. Rules for adding things later:
 *  - New kinds: add a constant; old apps ignore kinds they do not know.
 *  - New fields: optional with defaults; old apps ignore unknown fields.
 *  - Breaking change: bump [v]; apps show "update the app" for a higher v.
 */
@Serializable
data class Envelope(
  /** Protocol version. */
  @SerialName("lw") val v: Int = VERSION,
  /** Kind of message, see [Kind]. */
  @SerialName("k") val kind: String,
  /** Text body: the message (msg), the new text (edit) or the new group name (name). */
  @SerialName("b") val body: String? = null,
  /** Sender's display name (the hub only knows the sending device). */
  @SerialName("from") val from: String? = null,
  /** Hub message id this one acts on (edit, del, react). */
  @SerialName("ref") val ref: String? = null,
  /** Emoji for react; empty string removes the reaction. */
  @SerialName("e") val emoji: String? = null,
  /** Plain-text fallback for clients that only show {"text"} (the hub's web chat). Never set when encrypted. */
  @SerialName("text") val fallbackText: String? = null,
) {
  object Kind {
    const val MESSAGE = "msg"
    const val EDIT = "edit"
    const val DELETE = "del"
    const val REACT = "react"
    /** Renames the group for everyone: `b` = new name. The newest (highest cursor) wins. */
    const val RENAME = "name"
  }

  companion object {
    const val VERSION = 1
  }
}
