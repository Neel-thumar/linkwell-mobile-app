package com.linkwell.core.hub

/**
 * What the hub can do, in one place. Today these are the limits of the current
 * hub (REST only, sleeping free hosting). When the hub grows (WebSocket, longer
 * history, bigger messages, push), change the values here, or later read them
 * from the server, instead of hunting for numbers in the code.
 */
data class HubCapabilities(
  /** Most messages a channel can keep (hub max for retentionCount). */
  val maxRetention: Int = 1000,
  /** Biggest payload a channel accepts (hub max for maxPayloadBytes). */
  val maxPayloadBytes: Int = 65536,
  /** Messages per page (hub max limit is 100). */
  val pageSize: Int = 100,
  /** How often to check the open chat. The hub asks for 5 s or slower. */
  val openChatPollMs: Long = 5_000,
  /** How often to check all chats while the app is open. */
  val chatListPollMs: Long = 20_000,
  /** Live delivery over WebSocket (/api/v1/live). Off on the hosted hub today. */
  val liveUpdates: Boolean = false,
  /** Days a device token lives (hub max 365). */
  val deviceTokenDays: Int = 365,
  /** Days an invite QR stays valid (hub max 90). */
  val inviteDays: Int = 7,
) {
  companion object {
    val CURRENT = HubCapabilities()
  }
}
