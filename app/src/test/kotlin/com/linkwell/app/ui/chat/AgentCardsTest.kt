package com.linkwell.app.ui.chat

import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import com.linkwell.core.control.CardAction
import com.linkwell.core.control.Control
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCardsTest {
  private val now = Instant.parse("2030-01-01T00:00:00Z")
  private val stop = CardAction("a1", "Stop", "danger", null, null, null, singleUse = true, disabled = false)
  private fun card(rev: Int, ends: Instant? = null) = Control.Card("m1", rev, "", "", "", emptyList(), ends)
  private val act = Control.Act("x", "m1", 1, "a1", "Stop", true, now.toEpochMilli())

  @Test fun `a button waits a minute for the answer, a single-use one stays used after it`() {
    val later = now.plusSeconds(60); val again = stop.copy(singleUse = false)
    assertEquals(ActionState.Ready, stateOf(stop, card(1), emptyList(), now))
    assertEquals(ActionState.Used, stateOf(stop, card(2), listOf(act), now))
    assertEquals(ActionState.Used, stateOf(again, card(1), listOf(act), now)); assertEquals(ActionState.Ready, stateOf(again, card(2), listOf(act), now))
    assertEquals(ActionState.Ready, stateOf(stop, card(1), listOf(act), later)); assertEquals(ActionState.Used, stateOf(stop, card(2), listOf(act), later))
  }

  @Test fun `buttons end with their time or the card's`() {
    assertEquals(ActionState.Expired, stateOf(stop.copy(expiresAt = now), card(1), emptyList(), now))
    assertEquals(ActionState.Expired, stateOf(stop, card(1, now), emptyList(), now))
    assertEquals(ActionState.Off, stateOf(stop.copy(disabled = true), card(1), emptyList(), now))
  }

  @Test fun `waiting ends when the computer updates the card`() {
    assertTrue(waitingWords(card(1), listOf(act), now)!!.contains("Waiting")); assertTrue(waitingWords(card(1), listOf(act), now.plusSeconds(60))!!.contains("try again"))
    assertNull(waitingWords(card(2), listOf(act), now))
  }

  @Test fun `only my own acts that went out count`() {
    fun row(mine: Boolean, state: SendState) = ChatMessage("l", null, "c", 1, "d", "me", mine, null, Content.CONTROL, createdAt = "", state = state,
      raw = """{"k":"act","d":{"id":"x","ref":"m1","rev":1,"action_id":"a1","label":"Stop","danger":true,"ts":${now.toEpochMilli()}}}""")
    assertEquals(mapOf("m1" to listOf(act)), actsOf(listOf(row(true, SendState.SENT), row(true, SendState.FAILED), row(false, SendState.SENT))))
  }
}
