package com.linkwell.app.data

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WallpaperFilesTest {
  @get:Rule val tmp = TemporaryFolder()

  @Test fun `a picture goes with its chat, unless something else still shows it`() {
    val dir = tmp.newFolder("wallpapers"); val files = WallpaperFiles(dir)
    val a = File(dir, "a.jpg").apply { writeText("x") }; val b = File(dir, "b.jpg").apply { writeText("x") }
    val outside = tmp.newFile("other.jpg")
    fun s(f: File) = "image:${f.absolutePath}"
    files.deleteOf("c1", s(a), listOf(null, "preset:rose", s(a))); assertTrue(a.exists())
    files.deleteOf("c1", s(a), listOf(null, "preset:rose", s(b))); assertFalse(a.exists()); assertTrue(b.exists())
    files.deleteOf("c1", "preset:rose", emptyList()); files.deleteOf("c1", null, emptyList())
    files.deleteOf("c1", s(outside), emptyList()); files.deleteOf("c1", "image:${dir.path}/../other.jpg", emptyList()); assertTrue(outside.exists())
    val old = File(dir, "c1-1.jpg").apply { writeText("x") }; val shared = File(dir, "c1-2.jpg").apply { writeText("x") }; val other = File(dir, "c12-1.jpg").apply { writeText("x") }
    files.deleteOf("c1", null, listOf(s(shared))); assertFalse(old.exists()); assertTrue(shared.exists() && other.exists())
    files.deleteAll(); assertFalse(dir.exists()); assertTrue(outside.exists())
  }
}
