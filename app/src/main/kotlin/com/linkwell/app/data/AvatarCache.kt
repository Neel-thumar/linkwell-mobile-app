package com.linkwell.app.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.linkwell.core.hub.DeviceApi
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Profile photos of the people I chat with. Photos are immutable per version
 * (`avatarVersion`), so a file named `<deviceId>-<version>` never goes stale; a new
 * version just gets a new file. Kept in the cache dir: the OS may clear it, the
 * photos are fetched again on demand.
 */
class AvatarCache(context: Context, private val api: () -> DeviceApi?) {
  private val dir = File(context.cacheDir, "avatars").apply { mkdirs() }
  private val memory = LruCache<String, ImageBitmap>(48)

  suspend fun get(deviceId: String, version: String): ImageBitmap? = withContext(Dispatchers.IO) {
    val key = "$deviceId-$version"
    memory.get(key)?.let { return@withContext it }
    val file = File(dir, safe(key))
    val bytes = if (file.exists()) file.readBytes() else {
      val fetched = api()?.avatar(deviceId, version) ?: return@withContext null
      file.writeBytes(fetched)
      removeOlder(deviceId, keep = file.name)
      fetched
    }
    decode(bytes)?.also { memory.put(key, it) }
  }

  /** Stores the photo I just uploaded, so it shows at once. */
  suspend fun put(deviceId: String, version: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
    val key = "$deviceId-$version"
    File(dir, safe(key)).writeBytes(bytes)
    removeOlder(deviceId, keep = safe(key))
    decode(bytes)?.let { memory.put(key, it) }
    Unit
  }

  fun clear() { dir.listFiles()?.forEach { it.delete() }; memory.evictAll() }

  private fun removeOlder(deviceId: String, keep: String) {
    dir.listFiles { f -> f.name.startsWith(safe(deviceId) + "-") && f.name != keep }?.forEach { it.delete() }
  }

  private fun decode(bytes: ByteArray) = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

  /** Device ids and versions come from the hub: keep file names harmless. */
  private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
