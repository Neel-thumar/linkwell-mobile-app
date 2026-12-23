package com.linkwell.app.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.linkwell.core.hub.DeviceApi
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Profile photos of the people I chat with. Photos are immutable per version
 * (`avatarVersion`), so a file named `<deviceId>-<version>` never goes stale; a new
 * version just gets a new file. Kept in the cache dir: the OS may clear it, the
 * photos are fetched again on demand.
 */
class AvatarCache(context: Context, private val api: () -> DeviceApi?) {
  private val dir = File(context.cacheDir, "avatars").apply { mkdirs() }
  private val memory = object : LruCache<String, ImageBitmap>(8 shl 20) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount
  }
  /** One of these per photo, so ten rows of the same person ask the hub once. */
  private val locks = Array(8) { Mutex() }

  /** The photo if it is already in memory: use it as the first value, so rows do not flash initials. */
  fun peek(deviceId: String, version: String): ImageBitmap? = memory.get("$deviceId-$version")

  suspend fun get(deviceId: String, version: String): ImageBitmap? {
    val key = "$deviceId-$version"
    memory.get(key)?.let { return it }
    return withContext(Dispatchers.IO) { locks[(key.hashCode() and 0x7fffffff) % locks.size].withLock { memory.get(key) ?: load(deviceId, version, key) } }
  }

  private suspend fun load(deviceId: String, version: String, key: String): ImageBitmap? {
    val file = File(dir, safe(key))
    val bytes = if (file.exists()) file.readBytes() else {
      val fetched = api()?.avatar(deviceId, version) ?: return null
      file.writeBytes(fetched)
      removeOlder(deviceId, keep = file.name)
      fetched
    }
    return decode(bytes)?.also { memory.put(key, it) }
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

  /** The largest avatar drawn is about 120 dp; a photo may be 1024 px or more. */
  private fun decode(bytes: ByteArray) = ImageCache.decode(MAX_SIDE) { o -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) }?.asImageBitmap()

  /** Device ids and versions come from the hub: keep file names harmless. */
  private fun safe(s: String) = s.replace(UNSAFE, "_")

  private companion object {
    const val MAX_SIDE = 384
    val UNSAFE = Regex("[^A-Za-z0-9._-]")
  }
}
