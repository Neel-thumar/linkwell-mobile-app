package com.linkwell.app

import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Android may write the back stack to disk, so a key may hold only these harmless things: never a code, link, key, password or text. */
class NavKeysTest {
  private val allowed = setOf("chatId", "localId", "focus", "ticket", "justMade", "enterKey", "topic", "visit")
  private val withFields: List<KSerializer<*>> = listOf(
    ChatCodeKey.serializer(), ShareKey.serializer(), ChatKey.serializer(), SendPreviewKey.serializer(), ChatInfoKey.serializer(),
    ChatPrivacyKey.serializer(), MediaKey.serializer(), MediaFilesKey.serializer(), StarredKey.serializer(), WallpaperKey.serializer(), HelpKey.serializer(),
  )

  @Test fun keysHoldOnlyIdsAndChoices() = withFields.forEach { s ->
    val d = s.descriptor
    val extra = (0 until d.elementsCount).map { d.getElementName(it) }.filter { it !in allowed }
    assertEquals(d.serialName, emptyList<String>(), extra)
  }

  @Test fun roomKeyIsAnId() = assertEquals(1, AgentRoomKey.serializer().descriptor.elementsCount)

  @Test fun handoffForgetsWhatIsNoLongerOpen() {
    val a = Handoff.put("a"); val b = Handoff.put("b")
    Handoff.keepOnly(setOf(b))
    assertNull(Handoff.get(a)); assertEquals("b", Handoff.get(b))
    Handoff.keepOnly(emptySet())
  }

  @Test fun longSharedTextIsCut() {
    assertEquals("abc", shortened("abc"))
    assertEquals(4000, shortened("x".repeat(9000)).length)
  }
}
