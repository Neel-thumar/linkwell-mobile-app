package com.linkwell.core.update

import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.HubJson
import java.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request

/** A published LinkWell version (a GitHub release `android-v<version>` with `linkwell-<version>.apk`). */
data class AppRelease(
  val version: String,
  /** What's new, as written by the publisher (light markdown), without the install instructions. */
  val notes: String,
  val apkUrl: String,
  val sizeBytes: Long,
  /** Hex SHA-256 of the APK from GitHub's asset digest; null if GitHub did not give one. */
  val sha256: String?,
  val publishedAt: String,
  /** The release page, for "open in browser". */
  val pageUrl: String,
)

/**
 * Where updates come from: the public GitHub releases of the hub repo, which the hub's
 * `scripts/publish-apk.sh` creates and the website links to. Read-only and unauthenticated
 * (GitHub allows 60 requests an hour per address; the app asks at most once a day by itself).
 * Spec: _context/release.md "In-app updates".
 */
object Updates {
  const val FEED = "https://api.github.com/repos/Neel-thumar/communication-hub/releases?per_page=15"
  private const val TAG_PREFIX = "android-v"

  @Serializable private data class GhAsset(
    val name: String,
    val size: Long = 0,
    @SerialName("browser_download_url") val url: String,
    val digest: String? = null,
  )

  @Serializable private data class GhRelease(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("html_url") val page: String = "",
    val assets: List<GhAsset> = emptyList(),
  )

  /** Every published app version in the feed, newest first. */
  fun parse(json: String): List<AppRelease> =
    HubJson.decodeFromString<List<GhRelease>>(json)
      .filter { !it.draft && !it.prerelease && it.tag.startsWith(TAG_PREFIX) }
      .mapNotNull { r ->
        val version = r.tag.removePrefix(TAG_PREFIX)
        val apk = r.assets.firstOrNull { it.name.endsWith(".apk") && it.name.startsWith("linkwell") } ?: return@mapNotNull null
        AppRelease(
          version = version, notes = notesOf(r.body.orEmpty()), apkUrl = apk.url, sizeBytes = apk.size,
          sha256 = apk.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
          publishedAt = r.publishedAt.orEmpty(), pageUrl = r.page,
        )
      }
      .sortedWith { a, b -> compare(b.version, a.version) }

  /** The newest release above [current], or null when up to date. */
  fun newer(current: String, releases: List<AppRelease>): AppRelease? =
    releases.firstOrNull()?.takeIf { compare(it.version, current) > 0 }

  /** Compares dotted versions numerically ("1.10.0" > "1.9.2"); missing parts count as 0, a suffix like "-beta" is ignored. */
  fun compare(a: String, b: String): Int {
    fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val pa = parts(a); val pb = parts(b)
    for (i in 0 until maxOf(pa.size, pb.size)) {
      val d = pa.getOrElse(i) { 0 } - pb.getOrElse(i) { 0 }
      if (d != 0) return d
    }
    return 0
  }

  /** The release text without the website's install instructions (they start at "**Install:**"). */
  fun notesOf(body: String): String =
    body.substringBefore("**Install:**").replace("\r\n", "\n").trim()

  /** Fetches the feed (blocking: call it on an IO thread). */
  fun fetch(http: OkHttpClient, url: String = FEED): List<AppRelease> {
    val req = Request.Builder().url(url).header("Accept", "application/vnd.github+json").header("User-Agent", "LinkWell-Android").build()
    try {
      http.newCall(req).execute().use { r ->
        if (!r.isSuccessful) throw HubException.Server(r.code, "Update check failed (HTTP ${r.code})")
        return parse(r.body.string())
      }
    } catch (e: IOException) {
      throw HubException.Network(e)
    }
  }
}
