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
  /** 5xx or an unexpected status. */
  class Server(val status: Int, message: String) : HubException(message)
  /** No connection, DNS, timeout (the hosted hub can take up to a minute to wake). */
  class Network(
    cause: Throwable,
    /** False only when no byte of the request can have left the phone (no internet, no connection made). True when in doubt. */
    val requestSent: Boolean = true,
  ) : HubException(cause.message ?: "Network error", cause)
}
