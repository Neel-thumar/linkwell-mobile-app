package com.linkwell.core.hub

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Wire shapes of the Linkwell hub API (/api/v1). Source of truth:
// /home/neel/commut/packages/contracts/src/index.ts. Unknown fields are ignored
// (see HubJson), so a newer server does not break this app.

@Serializable data class AccountInfo(val id: String, val username: String, val role: String)

@Serializable data class AccountSessionResponse(val account: AccountInfo, val csrfToken: String)

/** [createdAt]: when it was added (ISO time); null when the hub does not say. */
@Serializable data class DeviceDto(val id: String, val name: String, val status: String = "active", val createdAt: String? = null)

@Serializable data class DeviceListResponse(val devices: List<DeviceDto>)

@Serializable data class IssueCredentialResponse(val token: String)

/** A token of a device (never the token itself). */
@Serializable data class CredentialDto(val id: String, val deviceId: String = "")

@Serializable data class CredentialListResponse(val credentials: List<CredentialDto> = emptyList())

/** Which device is in which chat. */
@Serializable data class AssignmentDto(val deviceId: String, val channelId: String)

@Serializable data class AssignmentListResponse(val assignments: List<AssignmentDto> = emptyList())

@Serializable
data class ChannelDto(
  val id: String,
  val type: String,
  val name: String,
  val status: String = "active",
  val retentionCount: Int = 30,
  val maxPayloadBytes: Int = 65536,
  val encrypted: Boolean = false,
  /** Public label of the chat's current encryption key (8 hex chars; never the key). Feature `key-id`. */
  val keyId: String? = null,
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
  /** The device this sign-in runs as (feature `session-device`); null until the app on it has said so. */
  val deviceId: String? = null,
)

@Serializable
data class AppLoginResponse(
  val account: AccountInfo,
  val token: String,
  val session: AppSessionDto,
  val idleTimeoutSeconds: Long = 0,
)

/** [serverClientId]: whom Google makes its ID token for. [signup]: new people may make an account this way. */
@Serializable data class GoogleInfo(val serverClientId: String, val signup: Boolean = false)

/**
 * Answer to a Google ID token: `signed_in` with the fields of [AppLoginResponse], or `username_needed` with a [ticket] (a secret,
 * memory only) for somebody who has no account yet.
 */
@Serializable
data class GoogleLoginResponse(
  val status: String,
  val account: AccountInfo? = null,
  val token: String? = null,
  val ticket: String? = null,
  val suggestedUsername: String = "",
)

@Serializable data class AppSessionListResponse(val sessions: List<AppSessionDto>)

/** A sign-up invite this account made (feature `user-invites`). The hub never repeats its token. */
@Serializable
data class SignUpInviteDto(
  val id: String,
  val maxUses: Int = 1,
  val useCount: Int = 0,
  val createdAt: String = "",
  val expiresAt: String = "",
  val revokedAt: String? = null,
)

/** `GET /auth/invites`: used and ended ones included. [limit]: people in total, 0 = inviting is off. */
@Serializable data class SignUpInviteListResponse(val invites: List<SignUpInviteDto> = emptyList(), val limit: Int = 0, val remaining: Int = 0)

/** Not a data class: [token] lets a person in and must not end up in a log through toString. */
@Serializable class CreateSignUpInviteResponse(val link: SignUpInviteDto, val token: String)

/** A chat with messages newer than the `after` cursor of a changes request. */
@Serializable data class ChannelChangeDto(val channelId: String, val latestCursor: String, val latestAt: String = "")

/** `GET /devices/me/changes`. [cursor] is ONE global sequence across all chats. */
@Serializable
data class ChangesResponse(
  val cursor: String? = null,
  val channels: List<ChannelChangeDto> = emptyList(),
  /** Every chat this device can read now; a new or missing id means the chat list changed. */
  val channelIds: List<String> = emptyList(),
  /** Feature `read-events`: other devices' read positions that moved since `readsAfter`. */
  val reads: ReadsDto? = null,
  /** Feature `presence`: changes when a peer goes online/offline or changes photo or name. */
  val peersVersion: String? = null,
  /** Feature `calls`, asked with `calls=1`: a call ringing this phone right now. Absent when none. */
  val incomingCall: IncomingCallDto? = null,
)

@Serializable data class ReadEventDto(val channelId: String, val deviceId: String, val latestReadCursor: String, val readAt: String = "")

@Serializable data class ReadsDto(val events: List<ReadEventDto> = emptyList(), val cursor: String? = null, val more: Boolean = false)

/** One other device in my chats (feature `presence`). */
@Serializable
data class PeerDto(
  val deviceId: String,
  val name: String = "",
  val channelIds: List<String> = emptyList(),
  val online: Boolean = false,
  val lastSeenAt: String? = null,
  /** Null = no profile photo. Cache the image by this. */
  val avatarVersion: String? = null,
)

@Serializable data class PeersResponse(val peers: List<PeerDto> = emptyList(), val version: String = "")

@Serializable data class AvatarResponse(val avatarVersion: String, val type: String = "", val bytes: Int = 0)

// ---- shared files (feature `blobs`) ----
@Serializable data class BlobUploadDto(val url: String, val method: String = "PUT", val headers: Map<String, String> = emptyMap(), val expiresAt: String = "")

@Serializable data class BlobCreateResponse(val blobId: String, val size: Long = 0, val expiresAt: String = "", val recipients: Int = 0, val upload: BlobUploadDto)

@Serializable data class BlobStatusResponse(val blobId: String = "", val status: String = "", val size: Long = 0, val expiresAt: String = "")

@Serializable data class BlobDownloadResponse(val blobId: String = "", val size: Long = 0, val expiresAt: String = "", val url: String, val urlExpiresAt: String = "")

@Serializable data class BlobAckResponse(val deleted: Boolean = false)

/** `GET /capabilities` (no auth). Every limit is optional so an older or newer hub never breaks parsing. */
@Serializable
data class CapabilitiesResponse(
  val apiVersion: Int = 1,
  val features: List<String> = emptyList(),
  val liveWebSocket: Boolean = false,
  /** Present with the `calls` feature. */
  val calls: CallsInfo? = null,
  /** Present with the `google-app-login` feature. */
  val google: GoogleInfo? = null,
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
  val presenceOnlineSeconds: Int? = null,
  val avatarMaxBytes: Int? = null,
  val blobMaxBytes: Long? = null,
  val blobTtlDays: Int? = null,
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

// ---- notifications while the app is closed (feature `push`) ----
/** `GET /devices/me/push`. [enabled]: the hub sends pushes at all; [registered]: it has a push token of this phone. */
@Serializable data class PushStatusDto(val enabled: Boolean = false, val registered: Boolean = false, val mutes: List<MuteDto> = emptyList())

/** [until]: ISO time, null = until it is turned on again. */
@Serializable data class MuteDto(val channelId: String, val until: String? = null)

/** [result]: sent | gone | failed. */
@Serializable data class PushTestResponse(val result: String = "")

// ---- voice calls (feature `calls`; the hub only carries the WebRTC set-up) ----
@Serializable data class CallsInfo(val stunServers: List<String> = emptyList(), val ringSeconds: Int = 30, val setupSeconds: Int = 90, val signalMaxBytes: Int? = null, val pushedRingSeconds: Int? = null)

@Serializable data class CallPeerDto(val deviceId: String, val name: String = "")

/** A call as one side sees it. [status]: ringing | accepted | ended; [reason] (when ended): declined | missed | ended | timeout | connected. */
@Serializable
data class CallDto(
  val id: String,
  val channelId: String = "",
  val status: String,
  val reason: String? = null,
  val role: String = "",
  val peer: CallPeerDto = CallPeerDto(""),
  /** audio | video (feature `video-calls`; older hubs leave it out = audio). */
  val media: String = "audio",
)

/** `incomingCall` in a changes answer. */
@Serializable data class IncomingCallDto(val id: String, val channelId: String, val from: CallPeerDto, val expiresInSeconds: Int = 0, val media: String = "audio") {
  val video: Boolean get() = media == "video"
}

/** One set-up message from the other side: [type] is offer | answer | ice, [data] an opaque string (max 16 KiB). */
@Serializable data class CallSignalDto(val seq: Int, val type: String, val data: String)

@Serializable data class CallSignalsResponse(val call: CallDto, val signals: List<CallSignalDto> = emptyList(), val cursor: Int = 0)
