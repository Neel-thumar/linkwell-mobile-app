package com.linkwell.core.hub

/**
 * What the hub can do, in one place. The defaults are the oldest hub the app
 * supports (no `/capabilities`, REST only, sleeping free hosting). A hub that
 * answers `GET /capabilities` replaces them through [from]. Code asks the flags
 * below ([appSessions], [changesFeed], [deviceSignOut]) instead of hard-coding
 * which hub it talks to, so production keeps the old flow until it is released.
 */
data class HubCapabilities(
  /** Most messages a channel can keep (hub max for retentionCount). */
  val maxRetention: Int = 1000,
  /** Biggest payload a channel accepts (hub max for maxPayloadBytes). */
  val maxPayloadBytes: Int = 65536,
  /** Messages per page (hub max limit is 100). */
  val pageSize: Int = 100,
  /** Shortest gap between ordinary polls (hub: minPollIntervalSeconds). Old flow: open-chat poll. */
  val openChatPollMs: Long = 5_000,
  /** Old flow only: how often to sync every chat while the app is open. */
  val chatListPollMs: Long = 20_000,
  /** Changes flow: how long a changes request may wait (hub: changesMaxWaitSeconds; 0 = no waiting). */
  val changesWaitSeconds: Int = 0,
  /** Changes flow: full catch-up (changes without `after`) this often, besides app open/resume. */
  val catchUpEveryMs: Long = 5 * 60_000,
  /** Changes flow on hubs WITHOUT `read-events`: the open chat is re-read this often only to refresh read ticks. */
  val readTicksPollMs: Long = 15_000,
  /** The hub accepts WebSocket connections on `/api/v1/live` (hub `liveWebSocket`). */
  val liveWebSocket: Boolean = false,
  /** Days a device token lives (hub max 365). */
  val deviceTokenDays: Int = 365,
  /** Minutes a pairing code works. */
  val pairingCodeMinutes: Int = 10,
  /** Days an invite QR stays valid (hub max 90). */
  val inviteDays: Int = 7,
  /** Profile photo limit (hub `avatarMaxBytes`). */
  val avatarMaxBytes: Int = 512 * 1024,
  /** Biggest shared file, as stored (encrypted) (hub `blobMaxBytes`). */
  val blobMaxBytes: Long = 25L * 1024 * 1024,
  /** Days a shared file waits on the hub for members who have not fetched it. */
  val blobTtlDays: Int = 14,
  /** STUN servers for calls (hub `calls.stunServers`); there is no TURN, a failed connection just fails. */
  val stunServers: List<String> = emptyList(),
  /** How long a call rings, and how long set-up may take (hub `calls`). */
  val callRingSeconds: Int = 30,
  val callSetupSeconds: Int = 90,
  /** How long a call rings when the other phone is woken by push (hub `calls.pushedRingSeconds`); null = no push for calls. */
  val callPushedRingSeconds: Int? = null,
  /** Biggest call set-up message (hub `calls.signalMaxBytes`; 16 KiB before video calls). */
  val callSignalMaxBytes: Int = 16_384,
  /** Whom Google makes its ID token for (hub `google.serverClientId`); null = no Google sign-in. */
  val googleClientId: String? = null,
  /** New people may make an account with Google, without an invitation. */
  val googleSignUp: Boolean = false,
  /** Feature names from `/capabilities` (only ever added to by the hub). Empty = old hub. */
  val features: Set<String> = emptySet(),
  /** True once this came from the hub (or the hub said it has no `/capabilities`). */
  val fromHub: Boolean = false,
) {
  /** `POST /auth/app-login` and bearer app tokens on account routes. */
  val appSessions: Boolean get() = F_APP_SESSIONS in features
  /** Long-polling `GET /devices/me/changes` instead of syncing every chat on a timer. */
  val changesFeed: Boolean get() = F_CHANGES in features && F_CHANGES_WAIT in features && changesWaitSeconds > 0
  /** `POST /devices/me/sign-out` frees this phone's device slot. */
  val deviceSignOut: Boolean get() = F_DEVICE_SIGN_OUT in features

  /** `devices/me/changes?readsAfter=` carries other devices' read positions: no polling for ✓✓. */
  val readEvents: Boolean get() = F_READ_EVENTS in features && changesFeed
  /** `devices/me/peers`: online, last seen, photo versions. */
  val presence: Boolean get() = F_PRESENCE in features
  /** Profile photos (`/devices/me/avatar`, `/devices/{id}/avatar`). */
  val avatars: Boolean get() = F_AVATARS in features
  /** Temporary encrypted file relay (`/channels/{id}/blobs`). */
  val blobs: Boolean get() = F_BLOBS in features
  /** Device tokens with the `channel:manage` scope can leave, remove members and disable channels (no password needed). */
  val channelManage: Boolean get() = F_CHANNEL_MANAGE in features
  /** `PUT /auth/app-sessions/current/device`: switching a device off also ends the account sign-in linked to it. */
  val sessionDevice: Boolean get() = F_SESSION_DEVICE in features
  /** A member may invite new people (`/auth/invites`). The hub leaves it out while its admin has invites or sign-ups off. */
  val userInvites: Boolean get() = F_USER_INVITES in features
  /** Channels carry a public `keyId` label, so members see "key changed" before a message fails to open. */
  val keyId: Boolean get() = F_KEY_ID in features
  /** `POST /devices/me/token/refresh` renews a device token before it expires. */
  val tokenRefresh: Boolean get() = F_TOKEN_REFRESH in features

  /** Peer-to-peer voice calls between two phones (the hub passes only the set-up). */
  val calls: Boolean get() = F_CALLS in features
  /** Video calls (`media: video` when starting a call). */
  val videoCalls: Boolean get() = calls && F_VIDEO_CALLS in features

  /** One WebSocket with messages, reads, presence, calls, typing and chat changes, instead of [changesFeed]. */
  val liveUpdates: Boolean get() = liveWebSocket && F_LIVE_EVENTS in features
  /** `/devices/me/push`, mutes, and pushes while the app is closed. */
  val push: Boolean get() = F_PUSH in features
  /** A call also rings a phone whose app is closed. */
  val pushCalls: Boolean get() = calls && F_PUSH_CALLS in features
  /** Publish takes `notify: true` or `false`: is this JSON message worth a push (R-13). */
  val pushNotify: Boolean get() = F_PUSH_NOTIFY in features

  /** The terminal relay: shells of the user's own computers (`/terminal/...`). */
  val terminal: Boolean get() = F_TERMINAL in features

  /** How long my own call may take to be set up, ringing included: a phone woken by a push rings longer, and the hub ends the ringing. */
  val callSetupMs: Long get() = maxOf(callSetupSeconds, maxOf(callRingSeconds, callPushedRingSeconds ?: 0) + 15) * 1000L

  companion object {
    val CURRENT = HubCapabilities()

    const val F_APP_SESSIONS = "app-sessions"
    const val F_CHANGES = "changes"
    const val F_CHANGES_WAIT = "changes-wait"
    const val F_DEVICE_SIGN_OUT = "device-sign-out"
    const val F_READ_EVENTS = "read-events"
    const val F_PRESENCE = "presence"
    const val F_AVATARS = "avatars"
    const val F_BLOBS = "blobs"
    const val F_CHANNEL_MANAGE = "channel-manage"
    const val F_KEY_ID = "key-id"
    const val F_TOKEN_REFRESH = "token-refresh"
    const val F_SESSION_DEVICE = "session-device"
    const val F_USER_INVITES = "user-invites"
    const val F_GOOGLE = "google-app-login"
    const val F_CALLS = "calls"
    const val F_VIDEO_CALLS = "video-calls"
    const val F_LIVE_EVENTS = "live-events"
    const val F_PUSH = "push"
    const val F_PUSH_CALLS = "push-calls"
    const val F_PUSH_NOTIFY = "push-notify"
    const val F_TERMINAL = "terminal"

    /** Hub limits over the defaults; a missing limit keeps the default. */
    fun from(r: CapabilitiesResponse, base: HubCapabilities = CURRENT): HubCapabilities {
      val l = r.limits
      return base.copy(
        maxRetention = l.retentionMax ?: base.maxRetention,
        maxPayloadBytes = l.jsonPayloadMaxBytes ?: base.maxPayloadBytes,
        pageSize = l.messagePageMax ?: base.pageSize,
        openChatPollMs = l.minPollIntervalSeconds?.let { maxOf(it, 1) * 1000L } ?: base.openChatPollMs,
        changesWaitSeconds = l.changesMaxWaitSeconds ?: 0,
        deviceTokenDays = l.deviceTokenMaxDays ?: base.deviceTokenDays,
        avatarMaxBytes = l.avatarMaxBytes ?: base.avatarMaxBytes,
        blobMaxBytes = l.blobMaxBytes ?: base.blobMaxBytes,
        pairingCodeMinutes = l.pairingCodeMinutes?.takeIf { it > 0 } ?: base.pairingCodeMinutes,
        blobTtlDays = l.blobTtlDays ?: base.blobTtlDays,
        stunServers = r.calls?.stunServers ?: base.stunServers,
        callRingSeconds = r.calls?.ringSeconds ?: base.callRingSeconds,
        callSetupSeconds = r.calls?.setupSeconds ?: base.callSetupSeconds,
        callPushedRingSeconds = r.calls?.pushedRingSeconds,
        googleClientId = r.google?.serverClientId?.takeIf { F_GOOGLE in r.features && it.isNotBlank() },
        googleSignUp = r.google?.signup == true,
        liveWebSocket = r.liveWebSocket,
        callSignalMaxBytes = r.calls?.signalMaxBytes ?: base.callSignalMaxBytes,
        features = r.features.toSet(),
        fromHub = true,
      )
    }
  }
}
