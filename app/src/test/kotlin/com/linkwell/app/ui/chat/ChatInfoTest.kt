package com.linkwell.app.ui.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.linkwell.app.ChatExit
import com.linkwell.app.data.db.SearchHit
import com.linkwell.core.chat.Peer
import com.linkwell.core.hub.MemberDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatInfoTest {
  @Test fun `only leaving promises that messages stay on this phone`() {
    fun body(e: ChatExit) = exitWords(e, "Goa trip", true, 12).body
    assertTrue("stay on this phone" in body(ChatExit.LEAVE))
    assertTrue("Others keep their messages" in body(ChatExit.DELETE_FOR_EVERYONE))
    assertTrue("disappears from your phone" in body(ChatExit.DELETE_FOR_EVERYONE))
    assertTrue("12 messages are deleted from this phone" in body(ChatExit.REMOVE_FROM_PHONE))
  }

  @Test fun `deleting names the amount and the photos`() {
    assertTrue(clearWords(412).body.startsWith("All 412 messages are deleted from this phone, with photos and files."))
    assertTrue(clearWords(1).body.startsWith("The message is deleted"))
  }

  @Test fun `people carry their role, presence and photo, me first`() {
    val people = peopleOf(
      listOf(MemberDto("1", "ravi", "readonly"), MemberDto("2", "neel", "owner")), "neel",
      listOf(Peer("d1", "ravi", setOf("c"), online = true, null, null), Peer("d2", "ravi", setOf("c"), online = false, null, "v1")),
    )
    assertEquals(listOf("neel", "ravi"), people.map { it.name })
    assertTrue(people[0].me && people[0].owner)
    assertTrue(people[1].readOnly && people[1].online)
    assertEquals("d2" to "v1", people[1].deviceId to people[1].photo)
  }

  @Test fun `key ids tell who has the newer key`() {
    assertEquals(KeyMatch.Fine, keyMatch(listOf("a", "b"), null))
    assertEquals(KeyMatch.Fine, keyMatch(emptyList(), "a"))
    assertEquals(KeyMatch.Fine, keyMatch(listOf("a", "b"), "a"))
    assertEquals(KeyMatch.WritesWithAnother, keyMatch(listOf("a", "b"), "b"))
    assertEquals(KeyMatch.NewerElsewhere, keyMatch(listOf("a", "b"), "c"))
  }

  @Test fun `every stored wallpaper still has a background`() {
    // The ids phones may have stored since version 1.
    for (id in listOf("default", "midnight", "aurora", "sunset", "ocean", "forest", "rose", "sand", "mint", "graphite")) assertNotNull(id, Wallpapers.presetOf("preset:$id"))
    val all = Wallpapers.choices + Wallpapers.retired
    assertEquals(all.size, all.map { it.id }.toSet().size)
    assertEquals("/data/a.jpg", Wallpapers.imagePath("image:/data/a.jpg"))
    assertNull(Wallpapers.presetOf("preset:unknown"))
  }

  @Test fun `a zoomed photo cannot be dragged off the screen`() {
    val box = Size(100f, 200f)
    val fit = fitted(400, 400, box)
    assertEquals(Size(100f, 100f), fit)
    assertEquals(Offset.Zero, boundPan(Offset(30f, 30f), 1f, box, fit))
    assertEquals(Offset(50f, 0f), boundPan(Offset(80f, 40f), 2f, box, fit))
    assertEquals(Offset(-100f, -50f), boundPan(Offset(-500f, -500f), 3f, box, fit))
  }

  @Test fun `starred rows say who, where and what`() {
    fun hit(sender: String, mine: Boolean, body: String, mime: String? = null) = SearchHit("1", "c", "Goa trip", sender, mine, body, "2026-12-19T14:05:00Z", mime, null)
    assertEquals("ravi · Goa trip", starredRow(hit("ravi", false, "hi"), false).title)
    assertEquals("You", starredRow(hit("neel", true, "hi"), true).title)
    assertEquals("Photo · hi", starredRow(hit("ravi", false, "hi", "image/jpeg"), true).text)
    assertEquals("Voice message", starredRow(hit("ravi", false, "", "audio/mp4"), true).text)
  }

  @Test fun `file kinds are short endings`() {
    assertEquals("PDF", fileKind("Tickets.pdf"))
    assertNull(fileKind("no ending"))
    assertNull(fileKind("1. a long sentence"))
  }
}
