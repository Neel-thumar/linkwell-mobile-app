package com.linkwell.app.voice

import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** TinyASR's files in [root], shared between the choices of [Hearing]. A file with its final name is complete and checked. */
class EarFiles(private val root: File) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var job: Job? = null
  private val _state = MutableStateFlow(onDisk())
  val state: StateFlow<Map<Hearing, PackState>> = _state.asStateFlow()

  fun file(pack: EarPack) = File(root, pack.file)
  fun ready(h: Hearing) = h.packs.all { file(it).isFile }
  /** What is still to be downloaded for it. */
  fun missing(h: Hearing): Long = h.packs.filterNot { file(it).isFile }.sumOf { it.bytes }
  private fun onDisk(): Map<Hearing, PackState> = Hearing.entries.associateWith { if (ready(it)) PackState.Ready else PackState.Missing }

  /** One at a time. Goes on when the screen is left, but not when Android ends the app. */
  @Synchronized fun download(h: Hearing) {
    if (job?.isActive == true || ready(h)) return
    val all = missing(h)
    fun show(s: PackState) { _state.value = onDisk() + (h to s) }
    show(PackState.Downloading(0f))
    job = scope.launch {
      val packed = File(root, "download.gz"); val open = File(root, "download.new")
      var end: PackState? = null
      try {
        root.mkdirs()
        if (root.usableSpace < all * 3) throw FetchProblem("There isn't enough free space on this phone.")
        var before = 0L; var shown = 0f
        for (p in h.packs.filterNot { file(it).isFile }) {
          Fetch.file(p.url, p.sha256, packed, { coroutineContext.job.ensureActive() }) { n ->
            val x = ((before + n).toFloat() / all).coerceIn(0f, 1f)
            if (x - shown >= 0.01f) { shown = x; show(PackState.Downloading(x)) }
          }
          GZIPInputStream(packed.inputStream(), 1 shl 16).use { i -> open.outputStream().use { i.copyTo(it, 1 shl 16) } }
          if (!open.renameTo(file(p))) throw IOException("rename")
          before += p.bytes
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        end = PackState.Failed((e as? FetchProblem)?.message ?: "It didn't download. Check your internet and try again.")
      } finally {
        packed.delete(); open.delete()
        _state.value = onDisk() + (end?.let { mapOf(h to it) } ?: emptyMap())
      }
    }
  }

  @Synchronized fun cancel() { job?.cancel() }

  /** Make sure nobody listens with it any more. The small files stay while another language needs them. */
  fun remove(h: Hearing) {
    h.languages.values.forEach { file(it).delete() }
    if (Hearing.entries.none { it != Hearing.Phone && ready(it) }) { file(EarPack.Vad).delete(); file(EarPack.Languages).delete() }
    _state.value = onDisk()
  }
}
