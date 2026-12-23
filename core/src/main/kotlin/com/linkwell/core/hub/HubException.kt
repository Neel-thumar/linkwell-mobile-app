package com.linkwell.core.hub

/** Any failure talking to the hub. Callers branch on the subtype, never on message text. */
sealed class HubException(message: String, cause: Throwable? = null) : Exception(message, cause) {
  /** 401: token or session is dead. For the device token this means "signed out". */
  class Unauthorized(message: String) : HubException(message)
  /** 403: missing scope, CSRF, read-only, or a limit (message says which). */
  class Forbidden(message: String) : HubException(message)
  /** 404: missing, disabled or unassigned (the hub makes these indistinguishable). */
  class NotFound(message: String) : HubException(message)
  /** 409: still uploading, or the uploaded bytes are missing or the wrong size. */
  class Conflict(message: String) : HubException(message)
  /** 410: a shared file is gone (everyone fetched it, or it expired). */
  class Gone(message: String) : HubException(message)
  /** 400: the hub rejected the input. */
  class BadRequest(message: String) : HubException(message)
  /** 429: wait [retryAfterSeconds] before trying again. */
  class RateLimited(val retryAfterSeconds: Long) : HubException("Rate limited, retry in ${retryAfterSeconds}s")
  /**
   * 5xx or an unexpected status. [fromHub] false: something in front of the hub answered (its hosting while
   * the hub is down or deploying), so the status says nothing about chats, tokens or features.
   */
  class Server(val status: Int, message: String, val fromHub: Boolean = true) : HubException(message)
  /** No connection, DNS, timeout (the hosted hub can take up to a minute to wake). */
  class Network(
    cause: Throwable,
    /** False only when no byte of the request can have left the phone (no internet, no connection made). True when in doubt. */
    val requestSent: Boolean = true,
  ) : HubException(cause.message ?: "Network error", cause)
}

/**
 * The failure an error answer stands for. The hub always sends `{"error":{"code",...}}`; a 4xx without it
 * comes from a proxy and must not be read as "signed out", "no access" or "old hub".
 */
internal fun hubError(status: Int, body: String, retryAfter: String?): HubException {
  val error = runCatching { HubJson.decodeFromString<ErrorBody>(body).error }.getOrNull()
  val message = error?.message?.takeIf { it.isNotBlank() } ?: "HTTP $status"
  return when {
    status == 429 -> HubException.RateLimited(retryAfter?.toLongOrNull() ?: 5)
    error == null && status < 500 -> HubException.Server(status, message, fromHub = false)
    status == 400 -> HubException.BadRequest(message)
    status == 401 -> HubException.Unauthorized(message)
    status == 403 -> HubException.Forbidden(message)
    status == 404 -> HubException.NotFound(message)
    status == 409 -> HubException.Conflict(message)
    status == 410 -> HubException.Gone(message)
    else -> HubException.Server(status, message, fromHub = error != null)
  }
}
