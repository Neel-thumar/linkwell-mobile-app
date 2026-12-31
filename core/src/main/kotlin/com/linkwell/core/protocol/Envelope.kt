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
  /** A shared file (kind `file`); `b` is then the caption. */
  @SerialName("f") val file: FileInfo? = null,
  /** Plain-text fallback for clients that only show {"text"} (the hub's web chat). Never set when encrypted. */
  @SerialName("text") val fallbackText: String? = null,
  /** Device control payload (kinds `cmd`, `reply`, `menu`, ...): see core/control and _context/device-control-protocol.md. */
  @SerialName("d") val data: kotlinx.serialization.json.JsonObject? = null,
  /** `voice`: these words were spoken (kind `msg`), so the answer will be read aloud. See _context/voice-mode.md. */
  @SerialName("via") val via: String? = null,
  /** One or two short sentences to read aloud instead of `b` (kind `msg`). */
  @SerialName("say") val say: String? = null,
) {
  object Kind {
    const val MESSAGE = "msg"
    const val EDIT = "edit"
    const val DELETE = "del"
    const val REACT = "react"
    /** Renames the group for everyone: `b` = new name. The newest (highest cursor) wins. */
    const val RENAME = "name"
    /** A photo, voice note or file in the hub's temporary file relay: `f` says where and how to open it. */
    const val FILE = "file"
  }

  companion object {
    const val VERSION = 1
  }
}

/** Where a shared file is and how to open it (inside an encrypted message). Short names are wire format. */
@Serializable
data class FileInfo(
  /** Hub file id. */
  @SerialName("id") val blobId: String,
  /** base64url AES-256 key of this file. */
  @SerialName("key") val key: String,
  /** SHA-256 (hex) of the encrypted bytes the hub holds. */
  @SerialName("sha") val sha256: String,
  @SerialName("mime") val mime: String,
  /** Original size in bytes. */
  @SerialName("size") val size: Long,
  @SerialName("name") val name: String = "",
  @SerialName("w") val width: Int = 0,
  @SerialName("h") val height: Int = 0,
  /** Voice notes: milliseconds. */
  @SerialName("dur") val durationMs: Long = 0,
  /** Base64 JPEG preview. */
  @SerialName("thumb") val thumb: String? = null,
)
