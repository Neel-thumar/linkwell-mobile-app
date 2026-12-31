package com.linkwell.app.voice

import com.linkwell.core.hub.OkHttpHub
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

sealed interface PackState {
  data object Missing : PackState
  data class Downloading(val progress: Float) : PackState
  /** Checking and unpacking; takes a while on a slow phone. */
  data object Unpacking : PackState
  data object Ready : PackState
  /** [message] is a sentence for the user. */
  data class Failed(val message: String) : PackState
}

/**
 * The downloaded voices in [root], one folder per pack. A folder with its final name is complete: the archive is
 * checked against its SHA-256 first and unpacked under another name.
 */
class VoiceFiles(private val root: File) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val jobs = HashMap<VoicePack, Job>()
  private val http: OkHttpClient by lazy {
    OkHttpHub.defaultClient().newBuilder().callTimeout(0, TimeUnit.SECONDS).connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
  }
  private val _state = MutableStateFlow(VoicePack.entries.associateWith { if (folder(it).isDirectory) PackState.Ready else PackState.Missing })
  val state: StateFlow<Map<VoicePack, PackState>> = _state.asStateFlow()

  fun folder(pack: VoicePack) = File(root, pack.name)
  fun ready(pack: VoicePack) = _state.value[pack] == PackState.Ready
  private fun set(pack: VoicePack, s: PackState) = _state.update { it + (pack to s) }

  /** Goes on when the screen is left, but not when Android ends the app. */
  @Synchronized fun download(pack: VoicePack) {
    if (jobs[pack]?.isActive == true || ready(pack)) return
    set(pack, PackState.Downloading(0f))
    jobs[pack] = scope.launch {
      val archive = File(root, "${pack.name}.part"); val open = File(root, "${pack.name}.new")
      try {
        root.mkdirs()
        // The archive and the unpacked files are here together for a moment.
        if (root.usableSpace < pack.bytes * 3) throw Problem("There isn't enough free space on this phone for this voice.")
        fetch(pack, archive) { job().ensureActive() }
        set(pack, PackState.Unpacking)
        open.deleteRecursively()
        archive.inputStream().use { unpack(it, open) { job().ensureActive() } }
        folder(pack).deleteRecursively()
        if (!open.renameTo(folder(pack))) throw IOException("rename")
        set(pack, PackState.Ready)
      } catch (e: CancellationException) {
        set(pack, PackState.Missing)
        throw e
      } catch (e: Exception) {
        set(pack, PackState.Failed((e as? Problem)?.message ?: "The voice didn't download. Check your internet and try again."))
      } finally {
        archive.delete(); open.deleteRecursively()
      }
    }
  }

  private fun CoroutineScope.job() = coroutineContext.job

  @Synchronized fun cancel(pack: VoicePack) { jobs[pack]?.cancel() }

  /** Make sure nothing speaks with it any more. */
  fun remove(pack: VoicePack) { folder(pack).deleteRecursively(); set(pack, PackState.Missing) }

  private class Problem(message: String) : Exception(message)

  private fun fetch(pack: VoicePack, to: File, check: () -> Unit) {
    val digest = MessageDigest.getInstance("SHA-256")
    http.newCall(Request.Builder().url(pack.url).header("User-Agent", "LinkWell-Android").build()).execute().use { r ->
      if (!r.isSuccessful) throw Problem("This voice can't be downloaded right now. Please try again later.")
      r.body.byteStream().use { input ->
        to.outputStream().use { out ->
          val buf = ByteArray(64 * 1024); var done = 0L; var shown = 0f
          while (true) {
            check()
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n); digest.update(buf, 0, n); done += n
            val p = (done.toFloat() / pack.bytes).coerceIn(0f, 1f)
            if (p - shown >= 0.01f) { shown = p; set(pack, PackState.Downloading(p)) }
          }
        }
      }
    }
    if (digest.digest().joinToString("") { "%02x".format(it) } != pack.sha256) throw Problem("The download was damaged. Try again.")
  }

  companion object {
    /** Unpacks a .tar.bz2 without its top folder. Nothing can land outside [to]. */
    internal fun unpack(archive: InputStream, to: File, check: () -> Unit = {}) {
      val base = to.canonicalFile
      TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(archive, 1 shl 16), true)).use { tar ->
        while (true) {
          check()
          val e = tar.nextEntry ?: break
          val name = e.name.removePrefix("./").substringAfter('/', "")
          if (name.isEmpty()) continue
          val file = File(base, name).canonicalFile
          if (!file.path.startsWith(base.path + File.separator)) throw IOException("bad path")
          if (e.isDirectory) { file.mkdirs(); continue }
          if (!e.isFile) continue // no links
          file.parentFile?.mkdirs()
          file.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) { check(); val n = tar.read(buf); if (n < 0) break; out.write(buf, 0, n) }
          }
        }
      }
    }
  }
}
