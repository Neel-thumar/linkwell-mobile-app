package com.linkwell.core.hub

import kotlinx.serialization.json.JsonElement

/**
 * What the app needs from the hub, split by credential.
 * The hub has two identities: an account (cookie session, 8 h, needs CSRF) for
 * managing chats and devices, and a device token (bearer, up to 365 days) for
 * reading and sending messages. A phone keeps its device token long term and
 * only opens an account session when it manages something.
 */
interface PublicApi {
  suspend fun publicConfig(): PublicConfig
  suspend fun previewInvite(token: String): InvitePreview
  /** Redeems a pairing code (one use, 10 min). Returns the new device token. */
  suspend fun pair(code: String): PairResponse
}

/** Calls made with the account session. [login] must succeed first. */
interface AccountApi {
  suspend fun login(username: String, password: String): AccountSessionResponse
  suspend fun signup(inviteToken: String, username: String, password: String): AccountSessionResponse
  suspend fun logout()
  suspend fun createDevice(name: String): DeviceDto
  suspend fun issueDeviceToken(deviceId: String, ttlDays: Int, label: String): String
  suspend fun channels(): List<ChannelDto>
  suspend fun createChannel(type: String, name: String, retentionCount: Int, maxPayloadBytes: Int): ChannelDto
  suspend fun setChannelEncrypted(channelId: String, encrypted: Boolean): ChannelDto
  suspend fun assignDevice(deviceId: String, channelId: String)
  /** [maxUses] null = unlimited. Returns the invite token (shown once by the hub). */
  suspend fun createInvite(channelId: String, maxUses: Int?, ttlDays: Int, history: String): String
  suspend fun acceptInvite(token: String): AcceptInviteResponse
  suspend fun leaveChannel(channelId: String)
  suspend fun pairingCode(deviceId: String): PairingCodeResponse
}

/** Calls made with the device token. */
interface DeviceApi {
  suspend fun session(): DeviceSessionResponse
  suspend fun messages(
    channelId: String,
    limit: Int = 100,
    before: String? = null,
    after: String? = null,
    peek: Boolean = true,
  ): MessageListResponse
  suspend fun publish(channelId: String, payload: JsonElement, replyTo: String? = null): MessageDto
  suspend fun members(channelId: String): List<MemberDto>
}
