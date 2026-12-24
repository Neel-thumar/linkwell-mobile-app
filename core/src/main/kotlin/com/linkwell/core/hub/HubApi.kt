package com.linkwell.core.hub

import kotlinx.serialization.json.JsonElement

/**
 * What the app needs from the hub, split by credential.
 * The hub has two identities: an account for managing chats and devices, and a
 * device token (bearer `hubt_`, up to 365 days) for reading and sending messages.
 * The account is either an app session (bearer `hubs_` token from [AccountApi.appLogin],
 * 365 days, 60 days idle; hubs with the `app-sessions` feature) or, on older hubs,
 * a browser cookie session (8 h, needs CSRF).
 */
interface PublicApi {
  suspend fun publicConfig(): PublicConfig
  /** What this hub supports. 404 on hubs older than 2026-12-18. */
  suspend fun capabilities(): CapabilitiesResponse
  suspend fun previewInvite(token: String): InvitePreview
  /** Redeems a pairing code (one use, 10 min). Returns the new device token. */
  suspend fun pair(code: String): PairResponse
}

/** Calls made with the account session. [appLogin] or [login] must succeed first. */
interface AccountApi {
  /** Long app session (feature `app-sessions`). Account calls then use its token as bearer. */
  suspend fun appLogin(username: String, password: String, label: String?): AppLoginResponse
  /** Like [appLogin] with Google's ID token (feature `google-app-login`), or a ticket for [googleSignup]. 403: a new person, and sign-ups are off. */
  suspend fun googleLogin(idToken: String, label: String?): GoogleLoginResponse
  /** Makes the account of a new person. Sent twice, it just signs in. */
  suspend fun googleSignup(ticket: String, username: String, label: String?): AppLoginResponse
  /** Browser-style cookie session (8 h). Only for hubs without `app-sessions`. */
  suspend fun login(username: String, password: String): AccountSessionResponse
  suspend fun signup(inviteToken: String, username: String, password: String): AccountSessionResponse
  /** Ends the account session on the hub (app token or cookie) and forgets it here. */
  suspend fun logout()
  suspend fun appSessions(): List<AppSessionDto>
  suspend fun revokeAppSession(sessionId: String)
  /** Says which device this app session runs as (feature `session-device`). 404: not an active device of this account. */
  suspend fun linkSessionDevice(deviceId: String)
  /** This account's sign-up invites for new people (feature `user-invites`). */
  suspend fun signUpInvites(): SignUpInviteListResponse
  /** One use, 7 days. 403: inviting is off or paused, 409: none left. */
  suspend fun createSignUpInvite(): CreateSignUpInviteResponse
  suspend fun revokeSignUpInvite(inviteId: String)
  suspend fun createDevice(name: String): DeviceDto
  /** Every device of the account: phones and computers, switched-off ones included. */
  suspend fun devices(): List<DeviceDto>
  /** Switches a device of this account back on. 404 when it is not one of this account's devices (so it also proves ownership). */
  suspend fun enableDevice(deviceId: String): DeviceDto
  /** Switches a device off: its tokens stop working at once. 404 when it is not this account's. */
  suspend fun disableDevice(deviceId: String)
  /** Tokens ever given to a device of this account. None: nobody has used its pairing code yet. */
  suspend fun credentials(deviceId: String): List<CredentialDto>
  /** Which of this account's devices are in a chat. */
  suspend fun assignments(channelId: String): List<AssignmentDto>
  suspend fun issueDeviceToken(deviceId: String, ttlDays: Int, label: String): String
  suspend fun channels(): List<ChannelDto>
  suspend fun createChannel(type: String, name: String, retentionCount: Int, maxPayloadBytes: Int): ChannelDto
  suspend fun setChannelEncrypted(channelId: String, encrypted: Boolean): ChannelDto
  /** Publishes the key id (feature `key-id`; owner account). null clears it. */
  suspend fun setChannelKeyId(channelId: String, keyId: String?)
  suspend fun assignDevice(deviceId: String, channelId: String)
  /** [maxUses] null = unlimited. Returns the invite token (shown once by the hub). */
  suspend fun createInvite(channelId: String, maxUses: Int?, ttlDays: Int, history: String): String
  suspend fun acceptInvite(token: String): AcceptInviteResponse
  suspend fun leaveChannel(channelId: String)
  /** Owner only: removes a member (by account id) from the channel. */
  suspend fun removeMember(channelId: String, accountId: String)
  /** Owner only: [role] is `member` or `readonly`. */
  suspend fun setMemberRole(channelId: String, accountId: String, role: String)
  /** Owner only: switches the channel off for everyone (the hub's way to delete a chat). */
  suspend fun disableChannel(channelId: String)
  /** [scopes] null = the hub's default device scopes. Add `channel:manage` (feature `channel-manage`) to let that device manage chats. */
  suspend fun pairingCode(deviceId: String, scopes: List<String>? = null): PairingCodeResponse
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
  /** [notify] (feature `push-notify`, else null): is this worth a notification on phones where the app is closed? */
  suspend fun publish(channelId: String, payload: JsonElement, replyTo: String? = null, notify: Boolean? = null): MessageDto
  suspend fun members(channelId: String): List<MemberDto>
  /**
   * Which chats have messages after [after] (feature `changes`). With [waitSeconds] > 0
   * (feature `changes-wait`) an empty answer is held until a message lands or time runs out.
   */
  suspend fun changes(after: String?, waitSeconds: Int = 0, readsAfter: String? = null, peersVersion: String? = null, calls: Boolean = false): ChangesResponse
  /** Other devices in my chats with online state, last seen and photo version (feature `presence`). */
  suspend fun peers(): PeersResponse
  /** Sets this device's profile photo (feature `avatars`); [type] is image/jpeg, image/png or image/webp, up to `avatarMaxBytes`. */
  suspend fun setAvatar(bytes: ByteArray, type: String): AvatarResponse
  suspend fun removeAvatar()
  /** A device's photo, or null when it has none. */
  suspend fun avatar(deviceId: String, version: String?): ByteArray?

  // ---- shared files (feature `blobs`); the bytes move through [FileTransfer] ----
  /** Asks for an upload slot for exactly [size] (encrypted) bytes. 403 over quota, 400 too big. */
  suspend fun createBlob(channelId: String, size: Long): BlobCreateResponse
  /** Tells the hub the bytes are uploaded. 409 if they are not there or the wrong size. */
  suspend fun completeBlob(blobId: String): BlobStatusResponse
  /** A short-lived download link. 410 gone, 409 still uploading, 404 unknown. */
  suspend fun blobDownload(blobId: String): BlobDownloadResponse
  /** This device has the file; once every recipient did, the hub deletes it. */
  suspend fun ackBlob(blobId: String): Boolean
  /** Disables this device on the hub (feature `device-sign-out`); its tokens stop working. */
  suspend fun signOutDevice()
}

/** Notifications while the app is closed, with the device token (feature `push`). */
interface PushApi {
  suspend fun pushStatus(): PushStatusDto
  /** Tells the hub this phone's push token. The hub takes the same token away from any other device that had it. */
  suspend fun registerPush(token: String)
  suspend fun removePush()
  /** Sends this phone a test. 400 without a token, 403 while the hub's push is off. */
  suspend fun testPush(): PushTestResponse
  /** No message notifications for a chat; calls still ring. [until]: ISO time in the future, null = until [unmute]. */
  suspend fun mute(channelId: String, until: String? = null)
  suspend fun unmute(channelId: String)
}

/** Voice-call set-up with the device token (feature `calls`). Audio never goes through the hub. */
interface CallApi {
  /** 201 ringing ([video] needs feature `video-calls`). 409 `offline` (nobody there with the app open) or `busy`; 409 also when the chat is not two people. */
  suspend fun startCall(channelId: String, video: Boolean = false): CallDto
  suspend fun call(callId: String): CallDto
  /** Callee only. */
  suspend fun acceptCall(callId: String): CallDto
  /** Decline while ringing, cancel, or hang up before audio flows. */
  suspend fun endCall(callId: String): CallDto
  /** This side hears audio; when both said so the hub forgets the call. */
  suspend fun callConnected(callId: String): CallDto
  suspend fun sendCallSignal(callId: String, type: String, data: String)
  /** The other side's set-up messages after [after]; held up to [waitSeconds]; also returns when the call ends. */
  suspend fun callSignals(callId: String, after: Int, waitSeconds: Int): CallSignalsResponse
}

/** Moves encrypted bytes straight to and from the hub's object storage through signed links (no auth header). */
interface FileTransfer {
  suspend fun upload(url: String, headers: Map<String, String>, bytes: ByteArray)
  /** [onProgress] gets the bytes handed to the network so far; on any thread, often. */
  suspend fun upload(url: String, headers: Map<String, String>, bytes: ByteArray, onProgress: (Long) -> Unit) = upload(url, headers, bytes)
  suspend fun download(url: String): ByteArray
}
