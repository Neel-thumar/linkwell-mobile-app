package com.linkwell.core.chat

/** Where a shared file is on its way. */
enum class AttState {
  /** Mine, being encrypted and uploaded, or waiting for a retry. */
  UPLOADING,
  /** Announced in a message; not on this phone yet. */
  REMOTE,
  DOWNLOADING,
  /** On this phone ([Attachment.path]). */
  READY,
  /** The hub no longer has it (everyone fetched it, or it expired). */
  EXPIRED,
  /** Download or upload failed; tap to retry. */
  FAILED,
}

/**
 * A photo, voice note or file attached to a message. The bytes are encrypted with [key]
 * (a fresh key per file) in the hub's temporary file relay; see _context/files.md.
 */
data class Attachment(
  val messageLocalId: String,
  val chatId: String,
  /** Hub file id; empty while a file of mine is not uploaded yet. */
  val blobId: String,
  /** base64url key for the file. Kept until the file is downloaded (or forever for my own, to retry). */
  val key: String,
  /** SHA-256 (hex) of the encrypted bytes. */
  val sha256: String,
  val mime: String,
  /** Size of the original file in bytes. */
  val size: Long,
  val name: String,
  val width: Int = 0,
  val height: Int = 0,
  /** Voice notes: length in milliseconds. */
  val durationMs: Long = 0,
  /** Small JPEG preview (base64), shown before the file arrives. */
  val thumb: String? = null,
  /** File on this phone, once [state] is READY (or for my own file while uploading). */
  val path: String? = null,
  val state: AttState = AttState.REMOTE,
) {
  val isImage: Boolean get() = mime.startsWith("image/")
  val isAudio: Boolean get() = mime.startsWith("audio/")
  val isVideo: Boolean get() = mime.startsWith("video/")
  /** Text for the chat list and notifications: "Photo", "Voice message", or the file name. */
  val preview: String get() = when {
    isImage -> "Photo"
    isAudio -> "Voice message"
    isVideo -> "Video"
    else -> name.ifBlank { "File" }
  }
}

/** The file bytes on this phone (the app keeps them in its private storage). */
interface MediaStore {
  /** Saves [bytes] for message [localId] in chat [chatId]; returns the path to remember. */
  suspend fun save(chatId: String, localId: String, bytes: ByteArray): String
  suspend fun read(path: String): ByteArray?
  suspend fun delete(path: String)
}

/** What the sender knows about a file before sending. */
data class FileMeta(
  val mime: String,
  val name: String,
  val width: Int = 0,
  val height: Int = 0,
  val durationMs: Long = 0,
  /** Base64 JPEG preview, at most ~12 KB. */
  val thumb: String? = null,
)
