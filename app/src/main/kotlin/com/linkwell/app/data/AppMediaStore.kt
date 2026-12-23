package com.linkwell.app.data

import android.content.Context
import com.linkwell.core.chat.MediaStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Sent and received files, decrypted, in the app's private storage: `files/media/<chatId>/<localId>`.
 * Private to LinkWell (no other app can read it); shared only when the user opens, shares or saves one
 * (through the FileProvider in AndroidManifest.xml).
 */
class AppMediaStore(context: Context) : MediaStore {
  val root = File(context.filesDir, "media")

  override suspend fun save(chatId: String, localId: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
    val dir = File(root, safe(chatId)).apply { mkdirs() }
    val file = File(dir, safe(localId))
    val tmp = File(dir, file.name + ".part")
    tmp.writeBytes(bytes)
    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    file.absolutePath
  }

  override suspend fun read(path: String): ByteArray? = withContext(Dispatchers.IO) { inside(path)?.takeIf { it.exists() }?.readBytes() }

  override suspend fun delete(path: String) { withContext(Dispatchers.IO) { inside(path)?.delete() } }

  /** Removes one chat's files (clear history). */
  fun deleteChat(chatId: String) { File(root, safe(chatId)).deleteRecursively() }

  fun deleteAll() { root.deleteRecursively() }

  /** Bytes of files kept for [chatId]. */
  fun chatBytes(chatId: String): Long = File(root, safe(chatId)).walkTopDown().filter { it.isFile }.sumOf { it.length() }

  fun totalBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

  private val rootPath by lazy { root.canonicalPath + File.separator }

  /** Paths come from our own database; still refuse anything outside the media folder. */
  private fun inside(path: String): File? = File(path).takeIf { it.canonicalPath.startsWith(rootPath) }

  private fun safe(s: String) = s.replace(UNSAFE, "_")

  private companion object { val UNSAFE = Regex("[^A-Za-z0-9._-]") }
}
