package com.linkwell.core.agent

import kotlinx.serialization.Serializable

// Hub agent-connect shapes (hub: packages/contracts "Agent connect"). Unknown fields are ignored.

@Serializable
data class AgentSlotDto(
  val slot: String,
  val kind: String = "agent",
  val name: String? = null,
  val claimed: Boolean = false,
  val claimedAt: String? = null,
  val claimExpiresAt: String? = null,
)

@Serializable
data class AgentRoomDto(
  /** waiting | open | closed | expired */
  val status: String,
  val purpose: String? = null,
  val createdAt: String,
  val expiresAt: String,
  val expiresInSeconds: Long = 0,
  val now: String? = null,
  val closedAt: String? = null,
  val messageCount: Int = 0,
  val maxMessageBytes: Int = 262144,
  val extendable: Boolean = false,
  val slots: List<AgentSlotDto> = emptyList(),
)

@Serializable
data class AgentMessageDto(val id: String, val cursor: String, val from: String, val text: String, val sentAt: String)

@Serializable
data class AgentMessagesResponse(
  val messages: List<AgentMessageDto> = emptyList(),
  val nextCursor: String? = null,
  val more: Boolean = false,
  val room: AgentRoomDto,
)

@Serializable
data class AgentSendResponse(
  val id: String,
  val cursor: String,
  val from: String,
  val text: String,
  val sentAt: String,
  val duplicate: Boolean = false,
  val room: AgentRoomDto,
)

@Serializable
data class AgentClaimResponse(val token: String, val you: String, val kind: String = "agent", val peer: String, val room: AgentRoomDto)

@Serializable
data class AgentPreview(val you: String, val peer: String, val room: AgentRoomDto)

@Serializable
data class CreateAgentRoomResponse(val room: AgentRoomDto, val links: Map<String, String>, val watch: String? = null)

@Serializable
data class AgentInviteResponse(
  val slot: String,
  val kind: String = "agent",
  val link: String,
  val url: String,
  val expiresAt: String,
  /** Ready to paste into the agent's chat. */
  val message: String,
  val room: AgentRoomDto? = null,
)

@Serializable
data class AgentExtendResponse(val expiresAt: String, val room: AgentRoomDto)

@Serializable
data class AgentCloseResponse(val closed: Boolean = true)
