package com.linkwell.app.ui.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.linkwell.app.data.db.AgentRoomRow
import com.linkwell.app.ui.components.SheetBody
import com.linkwell.app.ui.qr.USED_CODE
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.agent.AgentMessage
import com.linkwell.core.agent.AgentPreview
import com.linkwell.core.agent.AgentRoom
import com.linkwell.core.agent.AgentRoomDto
import com.linkwell.core.agent.AgentSendState
import com.linkwell.core.agent.AgentSlotDto
import java.time.Instant

// Made-up AI chats, drawn without a phone: see _context/design-system.md.

private val now: Instant = Instant.now()
private fun at(minutes: Long) = now.plusSeconds(minutes * 60).toString()

private val rows = listOf(
  AgentRoomRow("1", "Plan the Goa trip", "Claude", true, "open", at(1300), at(-90), "Here are three trains that leave before eight. The first one has a window seat left.", false, at(-3), 2),
  AgentRoomRow("2", null, null, false, "waiting", at(1435), at(-5), null, null, null, 0),
  AgentRoomRow("3", "Fix my CV", "Claude", true, "open", at(42), at(-1400), "Thanks!", true, at(-600), 0),
  AgentRoomRow("4", "Recipes", "Claude", true, "expired", at(-4000), at(-5400), "Use less salt next time", false, at(-4100), 0),
)

@Composable private fun Rooms(rows: List<AgentRoomRow>) = AgentRoomsContent(rows, now, null, {}, {}, {}, {}, {})
@Preview(widthDp = 360, heightDp = 700) @Composable fun AiChatsLight() = LinkWellTheme(false, true) { Rooms(rows) }
@Preview(widthDp = 360, heightDp = 700) @Composable fun AiChatsDark() = LinkWellTheme(true, true) { Rooms(rows) }
@Preview(widthDp = 360, heightDp = 1100, fontScale = 2f) @Composable fun AiChatsBig() = LinkWellTheme(false, true) { Rooms(rows) }
@Preview(widthDp = 360, heightDp = 700) @Composable fun AiChatsEmpty() = LinkWellTheme(false, true) { Rooms(emptyList()) }

private val room = AgentRoom("1", "", "b", "a", "Plan the Goa trip", "Claude", true, "open", at(1300), true, at(-90))
private val talk = listOf(
  AgentMessage("1", "1", "1", 1, true, "I need a train to Goa on Saturday, before eight", at(-9)),
  AgentMessage("2", "1", "2", 2, false, "Let me look.", at(-8)),
  AgentMessage("3", "1", "3", 3, false, "Three trains leave **before eight**:\n- 05:10 Mandovi\n- 06:25 Tejas, the fastest one, with breakfast\n- 07:10 Jan Shatabdi\n```\nPNR  CLASS  PRICE\n```\nTimes from [the timetable](https://example.org/trains)", at(-8)),
  AgentMessage("4", "1", "4", 4, true, "The third one, please", at(-3)),
  AgentMessage("5", "1", null, null, true, "Two seats by the window", at(-2), AgentSendState.FAILED),
)

@Composable private fun Room(room: AgentRoom?, talk: List<AgentMessage>?, invitation: Invitation? = null, copied: Boolean = false) = AgentRoomContent(
  room, talk, now, null, "", false, {}, {}, {}, {}, {}, keeping = false, working = false, {}, {}, {},
) { InviteSteps(invitation, false, {}, it, copied, {}, {}) }
private val waiting = room.copy(peerName = null, peerJoined = false, status = "waiting", expiresAt = at(1439))
@Preview(widthDp = 360, heightDp = 760) @Composable fun AiChatLight() = LinkWellTheme(false, true) { Room(room, talk) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun AiChatDark() = LinkWellTheme(true, true) { Room(room.copy(expiresAt = at(42)), talk) }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun AiChatBig() = LinkWellTheme(false, true) { Room(room, talk) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun AiChatEnded() = LinkWellTheme(false, true) { Room(room.copy(status = "closed"), talk) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun AiChatInvite() = LinkWellTheme(false, true) { Room(waiting, emptyList(), Invitation("…", at(29))) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun AiChatInviteCopied() = LinkWellTheme(true, true) { Room(waiting, emptyList(), Invitation("…", at(29)), copied = true) }
@Preview(widthDp = 360, heightDp = 1300, fontScale = 2f) @Composable fun AiChatInviteBig() = LinkWellTheme(false, true) { Room(waiting, emptyList()) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun AiChatReplaced() = LinkWellTheme(false, true) { Room(waiting, talk.take(4)) }

private fun join(fill: AgentJoinForm.() -> Unit) = AgentJoinForm("priya").apply(fill)
@Composable private fun Join(fill: AgentJoinForm.() -> Unit) = AgentJoinContent(remember { join(fill) }, null, {}, {}, {})
private val preview = AgentPreview("b", "a", AgentRoomDto("open", "Plan the Goa trip", at(-5), at(1400), slots = listOf(AgentSlotDto("a", name = "Claude", claimed = true))))
@Preview(widthDp = 360, heightDp = 760) @Composable fun AiJoinLight() = LinkWellTheme(false, true) { Join { preview = com.linkwell.app.ui.agent.preview } }
@Preview(widthDp = 360, heightDp = 1200, fontScale = 2f) @Composable fun AiJoinBig() = LinkWellTheme(false, true) { Join { preview = com.linkwell.app.ui.agent.preview } }
@Preview(widthDp = 360, heightDp = 500) @Composable fun AiJoinUsed() = LinkWellTheme(true, true) { Join { stop = USED_CODE } }

@Composable private fun InSheet(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
  Box(Modifier.background(LinkWellTheme.colors.raised).padding(top = 24.dp)) { SheetBody(title, content) }
@Preview(widthDp = 360) @Composable fun AiStartSheet() = LinkWellTheme(false, true) { InSheet("Start an AI chat") { StartForm(false, null, "priya") { _, _ -> } } }
@Preview(widthDp = 360, fontScale = 2f) @Composable fun AiStartSheetBig() = LinkWellTheme(true, true) { InSheet("Start an AI chat") { StartForm(false, null, "") { _, _ -> } } }
@Preview(widthDp = 360) @Composable fun AiJoinSheet() = LinkWellTheme(false, true) { InSheet("Join with a code or link") { JoinForm({}) {} } }
