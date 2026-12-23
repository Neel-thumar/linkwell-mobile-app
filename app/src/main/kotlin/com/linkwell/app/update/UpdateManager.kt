package com.linkwell.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.linkwell.app.BuildConfig
import com.linkwell.core.crypto.FileCrypto
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.update.AppRelease
import com.linkwell.core.update.Updates
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** What the update check knows. */
sealed interface UpdateState {
  data object Idle : UpdateState
  data object Checking : UpdateState
  data class UpToDate(val latest: String?) : UpdateState
  data class Available(val release: AppRelease) : UpdateState
  data class Downloading(val release: AppRelease, val progress: Float) : UpdateState
  /** Downloaded and verified; [file] is handed to Android's installer. */
  data class Ready(val release: AppRelease, val file: File) : UpdateState
  /** [message] is a plain sentence for the user, never the text of an exception. */
  data class Failed(val message: String, val release: AppRelease? = null) : UpdateState
}

/** Its message is written for the user. */
internal class UpdateProblem(message: String) : Exception(message)

private inline fun expect(value: Boolean, otherwise: () -> String) { if (!value) throw UpdateProblem(otherwise()) }

/** What to tell the user about a failed download. [free]: bytes left on the phone, [size]: the update's, 0 when unknown. */
internal fun problem(e: Exception, free: Long, size: Long): String = when {
  e is UpdateProblem -> e.message.orEmpty()
  e is IOException && free < size.coerceAtLeast(1024 * 1024) -> "There isn't enough free space on this phone for the update."
  e is IOException -> "The download didn't finish. Check your internet and try again."
  else -> "The update couldn't be prepared. Please try again."
}

/**
 * In-app updates for the sideloaded app (the Play Store's in-app updates don't apply).
 * Calm by design (owner's wish): the automatic check runs only after the app has been open for
 * [QUIET_DELAY_MS], at most once a day, and only shows a small dismissible strip. Settings has
 * "Check for updates" with the release notes. Before installing, the APK must match the GitHub
 * digest, this app's package, a higher version code and this app's signing certificate; Android's
 * installer still asks the user to confirm. Spec: _context/release.md "In-app updates".
 */
class UpdateManager(private val context: Context) : DefaultLifecycleObserver {
  private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  /** Made on first use (minutes after start at the earliest). No limit on the whole call: an update may download slowly. */
  private val http: OkHttpClient by lazy {
    OkHttpHub.defaultClient().newBuilder().callTimeout(0, TimeUnit.SECONDS).connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
  }
  private var quietJob: Job? = null
  private var download: Job? = null

  private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
  val state: StateFlow<UpdateState> = _state.asStateFlow()

  /** The version the user closed the strip for (the strip stays hidden for it). */
  private val _dismissed = MutableStateFlow(prefs.getString(DISMISSED, null))
  val dismissed: StateFlow<String?> = _dismissed.asStateFlow()

  val currentVersion: String = BuildConfig.VERSION_NAME

  fun install() = ProcessLifecycleOwner.get().lifecycle.addObserver(this)

  override fun onStart(owner: LifecycleOwner) {
    quietJob?.cancel()
    quietJob = scope.launch {
      delay(QUIET_DELAY_MS)
      val last = prefs.getLong(LAST_CHECK, 0)
      if (System.currentTimeMillis() - last >= DAY_MS && _state.value is UpdateState.Idle) check(manual = false)
    }
  }

  override fun onStop(owner: LifecycleOwner) { quietJob?.cancel() }

  /** Asks GitHub for the newest version. Background checks fail silently. */
  suspend fun check(manual: Boolean) = withContext(Dispatchers.IO) {
    val before = _state.value
    if (before is UpdateState.Downloading || before is UpdateState.Ready) return@withContext
    if (manual) _state.value = UpdateState.Checking
    try {
      val releases = Updates.fetch(http)
      prefs.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
      val newer = Updates.newer(currentVersion, releases)
      _state.value = if (newer != null) UpdateState.Available(newer) else UpdateState.UpToDate(releases.firstOrNull()?.version)
    } catch (e: Exception) {
      _state.value = if (manual) UpdateState.Failed("Couldn't check for updates. Check your connection and try again.") else before
    }
  }

  fun checkNow() { scope.launch { check(manual = true) } }

  fun dismiss(version: String) {
    prefs.edit().putString(DISMISSED, version).apply()
    _dismissed.value = version
  }

  /** Downloads and verifies the APK; then [installIntent] can start Android's installer. */
  fun download(release: AppRelease) {
    if (download?.isActive == true) return
    download = scope.launch {
      try {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "linkwell-${release.version}.apk")
        _state.value = UpdateState.Downloading(release, 0f)
        val req = Request.Builder().url(release.apkUrl).header("User-Agent", "LinkWell-Android").build()
        val digest = MessageDigest.getInstance("SHA-256")
        http.newCall(req).execute().use { r ->
          if (!r.isSuccessful) throw UpdateProblem("The update can't be downloaded right now. Please try again later.")
          val total = r.body.contentLength().takeIf { it > 0 } ?: release.sizeBytes
          r.body.byteStream().use { input ->
            file.outputStream().use { out ->
              val buf = ByteArray(64 * 1024)
              var done = 0L
              var lastShown = 0f
              while (true) {
                val n = input.read(buf); if (n < 0) break
                out.write(buf, 0, n); digest.update(buf, 0, n); done += n
                val p = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                if (p - lastShown >= 0.01f) { lastShown = p; _state.value = UpdateState.Downloading(release, p) }
              }
            }
          }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        release.sha256?.let { expect(it == sha) { "The download was damaged. Try again." } }
        verify(file)
        _state.value = UpdateState.Ready(release, file)
      } catch (e: Exception) {
        _state.value = UpdateState.Failed(problem(e, context.cacheDir.usableSpace, release.sizeBytes), release)
      }
    }
  }

  /** Same package, newer version code, same signing certificate as this app. */
  private fun verify(file: File) {
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
    val apk = pm.getPackageArchiveInfo(file.path, flags) ?: throw UpdateProblem("The downloaded file is not a valid app.")
    val me = pm.getPackageInfo(context.packageName, flags)
    expect(apk.packageName == context.packageName) {
      if (BuildConfig.DEBUG) "This is the development build: updates install only in the released LinkWell app." else "The download is not LinkWell."
    }
    expect(versionCode(apk) > versionCode(me)) { "The download is not newer than this version." }
    expect(certs(apk) == certs(me) && certs(me).isNotEmpty()) { "The download is not signed by LinkWell. It was not installed." }
  }

  @Suppress("DEPRECATION")
  private fun versionCode(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) p.longVersionCode else p.versionCode.toLong()

  @Suppress("DEPRECATION")
  private fun certs(p: PackageInfo): Set<String> {
    val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val info = p.signingInfo ?: return emptySet()
      if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
    } else p.signatures
    return sigs.orEmpty().map { FileCrypto.sha256Hex(it.toByteArray()) }.toSet()
  }

  /** True when Android lets LinkWell open its installer (Settings › Install unknown apps). */
  fun canInstall(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

  /** Opens the system page where the user allows LinkWell to install updates. */
  fun permissionIntent(): Intent =
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

  /** Android's installer for the downloaded APK (the user confirms there). */
  fun installIntent(file: File): Intent {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
  }

  private companion object {
    /** The automatic check waits until the app has been in use this long. */
    const val QUIET_DELAY_MS = 3 * 60_000L
    const val DAY_MS = 24 * 60 * 60_000L
    const val LAST_CHECK = "last_check"
    const val DISMISSED = "dismissed_version"
  }
}
