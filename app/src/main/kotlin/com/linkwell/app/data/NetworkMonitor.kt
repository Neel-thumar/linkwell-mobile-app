package com.linkwell.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Whether the phone has a network, while the app is on screen (listening costs nothing then, and nothing
 * at all in the background). Says nothing about whether the hub answers. When in doubt: online.
 */
class NetworkMonitor(context: Context) {
  private val manager = context.getSystemService(ConnectivityManager::class.java)

  private val _online = MutableStateFlow(true)
  val online: StateFlow<Boolean> = _online.asStateFlow()

  private val _changes = MutableStateFlow(0)
  /** Goes up when the phone moves to another network: old connections are dead and it is worth trying at once. */
  val changes: StateFlow<Int> = _changes.asStateFlow()

  @Volatile private var current: Network? = null
  private var listening = false

  private val callback = object : ConnectivityManager.NetworkCallback() {
    override fun onAvailable(network: Network) {
      _online.value = true
      if (network != current) { current = network; _changes.update { it + 1 } }
    }
    override fun onLost(network: Network) {
      if (network == current || current == null) { current = null; _online.value = false }
    }
  }

  @Synchronized
  fun start() {
    if (listening) return
    // Without a network the callback stays silent, so look once first.
    runCatching { current = manager.activeNetwork; _online.value = current != null }
    listening = runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
    if (!listening) _online.value = true
  }

  @Synchronized
  fun stop() {
    if (listening) runCatching { manager.unregisterNetworkCallback(callback) }
    listening = false
    _online.value = true
  }
}
