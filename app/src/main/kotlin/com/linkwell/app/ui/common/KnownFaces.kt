package com.linkwell.app.ui.common

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Whose photo a chat of two shows. */
data class KnownFace(val deviceId: String, val version: String)

/**
 * The last known photo of each chat of two. The hub says who has which photo, so without a connection every start
 * would show letters although the picture is on this phone. Kept in the folder of the pictures, so signing out and
 * "clear cache" remove both together. Only ids, no names.
 */
class KnownFaces private constructor(context: Context) {
  private val file = File(File(context.cacheDir, "avatars"), "known.txt")
  private val faces = ConcurrentHashMap(runCatching { readFaces(file.readText()) }.getOrDefault(emptyMap()))

  fun of(chatId: String): KnownFace? = faces[chatId]

  /** Everything the hub said about [now]'s chats; null: that person has no photo. Call off the main thread. */
  @Synchronized fun save(now: Map<String, KnownFace?>) {
    if (!file.exists()) faces.clear() // signed out or cleared meanwhile
    val before = faces.toMap()
    for ((id, face) in now) if (face == null) faces.remove(id) else faces[id] = face
    if (faces.toMap() == before) return
    runCatching { file.parentFile?.mkdirs(); file.writeText(writeFaces(faces)) }
  }

  companion object {
    @Volatile private var one: KnownFaces? = null
    /** The one already read, for the first frame. */
    fun peek(chatId: String): KnownFace? = one?.of(chatId)
    /** Reads a small file the first time. */
    fun get(context: Context): KnownFaces = one ?: synchronized(this) { one ?: KnownFaces(context.applicationContext).also { one = it } }
  }
}

internal fun writeFaces(faces: Map<String, KnownFace>) = faces.entries.joinToString("\n") { (id, f) -> "$id\t${f.deviceId}\t${f.version}" }
internal fun readFaces(text: String): Map<String, KnownFace> =
  text.lines().map { it.split('\t') }.filter { it.size == 3 }.associate { (id, device, version) -> id to KnownFace(device, version) }
