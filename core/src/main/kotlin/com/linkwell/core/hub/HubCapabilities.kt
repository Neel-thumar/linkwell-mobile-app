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
  /** Changes flow: the open chat is re-read this often only to refresh read ticks (the feed has no read events). */
  val readTicksPollMs: Long = 15_000,
  /** Live delivery over WebSocket (/api/v1/live). The app has no WebSocket client yet. */
  val liveUpdates: Boolean = false,
  /** Days a device token lives (hub max 365). */
  val deviceTokenDays: Int = 365,
  /** Days an invite QR stays valid (hub max 90). */
  val inviteDays: Int = 7,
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

  companion object {
    val CURRENT = HubCapabilities()

    const val F_APP_SESSIONS = "app-sessions"
    const val F_CHANGES = "changes"
    const val F_CHANGES_WAIT = "changes-wait"
    const val F_DEVICE_SIGN_OUT = "device-sign-out"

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
        features = r.features.toSet(),
        fromHub = true,
      )
    }
  }
}
