package com.linkwell.core.hub

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Wire shapes of the Linkwell hub API (/api/v1). Source of truth:
// /home/neel/commut/packages/contracts/src/index.ts. Unknown fields are ignored
// (see HubJson), so a newer server does not break this app.

@Serializable data class AccountInfo(val id: String, val username: String, val role: String)

@Serializable data class AccountSessionResponse(val account: AccountInfo, val csrfToken: String)

@Serializable data class DeviceDto(val id: String, val name: String, val status: String = "active")

@Serializable data class IssueCredentialResponse(val token: String)

@Serializable
data class ChannelDto(
  val id: String,
  val type: String,
  val name: String,
  val status: String = "active",
  val retentionCount: Int = 30,
  val maxPayloadBytes: Int = 65536,
  val encrypted: Boolean = false,
  val role: String? = null,
  val readOnly: Boolean? = null,
)

@Serializable data class ChannelListResponse(val channels: List<ChannelDto>)

@Serializable
data class DeviceSessionResponse(
  val device: DeviceDto,
  val scopes: List<String> = emptyList(),
  val expiresAt: String? = null,
  val channels: List<ChannelDto> = emptyList(),
)

@Serializable
data class MessageDto(
  val id: String,
  val channelId: String,
  val senderDeviceId: String,
  val type: String = "",
  val payload: JsonElement,
  val createdAt: String,
  val cursor: String,
  val replyTo: String? = null,
)

@Serializable data class ReaderDto(val deviceId: String, val lastReadCursor: String, val lastReadAt: String? = null)

@Serializable data class DeviceNameDto(val id: String, val name: String)

@Serializable
data class MessageListResponse(
  val messages: List<MessageDto>,
  val nextCursor: String? = null,
  val readers: List<ReaderDto> = emptyList(),
  val devices: List<DeviceNameDto> = emptyList(),
)

@Serializable data class MemberDto(val accountId: String, val username: String, val role: String)

@Serializable data class MemberListResponse(val members: List<MemberDto>)

@Serializable data class CreateInviteResponse(val token: String)

@Serializable
data class InvitePreview(
  val channelName: String,
  val channelType: String,
  val audience: String,
  val role: String,
  val requireApproval: Boolean = false,
  val history: String = "from_join",
  val invitedBy: String = "",
)

@Serializable data class AcceptInviteResponse(val status: String, val channelId: String? = null)

@Serializable data class PairingCodeResponse(val code: String, val expiresAt: String)

@Serializable
data class PairResponse(val deviceName: String, val token: String, val scopes: List<String> = emptyList(), val expiresAt: String? = null)

@Serializable data class PublicConfig(val signupEnabled: Boolean = false, val readOnly: Boolean = false, val notice: String = "")

/** One app sign-in of the account (`POST /auth/app-login`). Never carries the token. */
@Serializable
data class AppSessionDto(
  val id: String,
  val label: String? = null,
  val createdAt: String = "",
  val lastSeenAt: String = "",
  val expiresAt: String = "",
  val current: Boolean = false,
)

@Serializable
data class AppLoginResponse(
  val account: AccountInfo,
  val token: String,
  val session: AppSessionDto,
  val idleTimeoutSeconds: Long = 0,
)

@Serializable data class AppSessionListResponse(val sessions: List<AppSessionDto>)

/** A chat with messages newer than the `after` cursor of a changes request. */
@Serializable data class ChannelChangeDto(val channelId: String, val latestCursor: String, val latestAt: String = "")

/** `GET /devices/me/changes`. [cursor] is ONE global sequence across all chats. */
@Serializable
data class ChangesResponse(
  val cursor: String? = null,
  val channels: List<ChannelChangeDto> = emptyList(),
  /** Every chat this device can read now; a new or missing id means the chat list changed. */
  val channelIds: List<String> = emptyList(),
)

/** `GET /capabilities` (no auth). Every limit is optional so an older or newer hub never breaks parsing. */
@Serializable
data class CapabilitiesResponse(
  val apiVersion: Int = 1,
  val features: List<String> = emptyList(),
  val liveWebSocket: Boolean = false,
  val limits: CapabilityLimits = CapabilityLimits(),
)

@Serializable
data class CapabilityLimits(
  val minPollIntervalSeconds: Int? = null,
  val changesMaxWaitSeconds: Int? = null,
  val retentionMax: Int? = null,
  val retentionDefault: Int? = null,
  val chatTextMaxChars: Int? = null,
  val encryptedTextMaxChars: Int? = null,
  val jsonPayloadMaxBytes: Int? = null,
  val messagePageMax: Int? = null,
  val browserSessionHours: Int? = null,
  val browserIdleMinutes: Int? = null,
  val appSessionDays: Int? = null,
  val appIdleDays: Int? = null,
  val deviceTokenMaxDays: Int? = null,
  val deviceTokenDefaultDays: Int? = null,
  val pairingCodeMinutes: Int? = null,
)

@Serializable data class ErrorBody(val error: ErrorDetail)

@Serializable data class ErrorDetail(val code: String, val message: String = "", val requestId: String? = null)
