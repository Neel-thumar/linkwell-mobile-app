package com.linkwell.core

import com.linkwell.core.update.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
  private val feed = """
  [
    {"tag_name":"v9.9.9","draft":false,"prerelease":false,"body":"hub release","assets":[]},
    {"tag_name":"android-v1.10.0","draft":true,"prerelease":false,"body":"draft","assets":[{"name":"linkwell-1.10.0.apk","size":1,"browser_download_url":"https://x/d"}]},
    {"tag_name":"android-v1.1.0","draft":false,"prerelease":false,
     "body":"## What's new\r\n- Photos\r\n- Voice messages\r\n\r\n**Install:** open this page on your phone",
     "published_at":"2026-12-20T10:00:00Z","html_url":"https://github.com/x/releases/tag/android-v1.1.0",
     "assets":[{"name":"linkwell-1.1.0.apk","size":17000000,"browser_download_url":"https://github.com/x/linkwell-1.1.0.apk","digest":"sha256:ABCDEF"}]},
    {"tag_name":"android-v1.0.0","draft":false,"prerelease":false,"body":"First","assets":[{"name":"linkwell-1.0.0.apk","size":12,"browser_download_url":"https://github.com/x/linkwell-1.0.0.apk"}]}
  ]
  """

  @Test fun `only published android releases with an apk, newest first`() {
    val list = Updates.parse(feed)
    assertEquals(listOf("1.1.0", "1.0.0"), list.map { it.version })
    val r = list.first()
    assertEquals("## What's new\n- Photos\n- Voice messages", r.notes)
    assertEquals("abcdef", r.sha256)
    assertEquals(17000000L, r.sizeBytes)
    assertNull(list[1].sha256)
  }

  @Test fun `newer only when the latest is above the current version`() {
    val list = Updates.parse(feed)
    assertEquals("1.1.0", Updates.newer("1.0.0", list)?.version)
    assertNull(Updates.newer("1.1.0", list))
    assertNull(Updates.newer("1.2", list))
    assertTrue(Updates.compare("1.10.0", "1.9.2") > 0)
    assertEquals(0, Updates.compare("1.1", "1.1.0"))
    assertEquals(0, Updates.compare("2.0.0-beta", "2.0.0"))
  }
}
