package com.example.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.data.local.WaiterDao
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SyncStatus(
  val isNetworkAvailable: Boolean = true,
  val isOfflineMode: Boolean = false,
  val pendingSyncCount: Int = 0,
  val lastSyncedAtMillis: Long? = null,
  val lastSyncMessage: String = "Ready"
)

/**
 * Monitors device connectivity using ConnectivityManager callbacks with debounced
 * foreground-only restoration triggers, proper unregister cleanup, and last server sync status.
 */
class LocalHubSyncEngine(
  private val context: Context,
  @Suppress("UNUSED_PARAMETER") private val dao: WaiterDao,
  private val debounceMillis: Long = DEFAULT_RECONNECT_DEBOUNCE_MILLIS,
  dispatcher: CoroutineDispatcher = Dispatchers.Default
) {
  companion object {
    const val DEFAULT_RECONNECT_DEBOUNCE_MILLIS = 1_500L
  }

  private val _syncStatus = MutableStateFlow(
    SyncStatus(
      isNetworkAvailable = checkNetworkConnected(),
      isOfflineMode = !checkNetworkConnected(),
      lastSyncMessage = if (checkNetworkConnected()) "Online" else "Offline — showing cached data"
    )
  )
  val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

  private var monitorScope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher)
  private var reconnectDebounceJob: Job? = null
  private var registeredCallback: ConnectivityManager.NetworkCallback? = null
  private var onNetworkRestoredCallback: (() -> Unit)? = null
  private var isForegroundCheck: () -> Boolean = { true }

  fun startConnectivityMonitor(
    isForegroundProvider: () -> Boolean = { true },
    onRestored: () -> Unit
  ) {
    isForegroundCheck = isForegroundProvider
    onNetworkRestoredCallback = onRestored
    refreshNetworkState()
    if (registeredCallback != null) return
    if (!monitorScope.let { it.coroutineContext[Job]?.isActive == true }) {
      monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
    val callback = object : ConnectivityManager.NetworkCallback() {
      override fun onAvailable(network: Network) {
        handleNetworkAvailable()
      }

      override fun onLost(network: Network) {
        val online = checkNetworkConnected()
        if (!online) {
          reconnectDebounceJob?.cancel()
        }
        _syncStatus.update {
          it.copy(
            isNetworkAvailable = online,
            isOfflineMode = !online,
            lastSyncMessage = if (online) "Online" else "Offline — showing cached tables"
          )
        }
      }
    }
    runCatching {
      cm.registerDefaultNetworkCallback(callback)
      registeredCallback = callback
    }
  }

  fun stopConnectivityMonitor() {
    reconnectDebounceJob?.cancel()
    reconnectDebounceJob = null
    onNetworkRestoredCallback = null
    val cb = registeredCallback
    registeredCallback = null
    if (cb != null) {
      val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
      runCatching { cm?.unregisterNetworkCallback(cb) }
    }
    monitorScope.cancel()
  }

  internal fun handleNetworkAvailable(bypassForegroundCheck: Boolean = false) {
    val wasOffline = _syncStatus.value.isOfflineMode
    _syncStatus.update {
      it.copy(
        isNetworkAvailable = true,
        isOfflineMode = false,
        lastSyncMessage = "Back online"
      )
    }
    if (!wasOffline) return
    if (!bypassForegroundCheck && !isForegroundCheck()) return
    reconnectDebounceJob?.cancel()
    reconnectDebounceJob = monitorScope.launch {
      if (debounceMillis > 0L) {
        delay(debounceMillis)
      }
      if (isForegroundCheck() || bypassForegroundCheck) {
        onNetworkRestoredCallback?.invoke()
      }
    }
  }

  internal fun markOfflineForTest() {
    reconnectDebounceJob?.cancel()
    _syncStatus.update {
      it.copy(
        isNetworkAvailable = false,
        isOfflineMode = true,
        lastSyncMessage = "Offline — showing cached tables"
      )
    }
  }

  fun refreshNetworkState() {
    val online = checkNetworkConnected()
    _syncStatus.update {
      it.copy(
        isNetworkAvailable = online,
        isOfflineMode = !online,
        lastSyncMessage = if (online) "Connected" else "Offline — showing cached tables"
      )
    }
  }

  fun markSyncedNow(summary: String = "Synced with Restro server") {
    _syncStatus.update {
      it.copy(
        isNetworkAvailable = true,
        isOfflineMode = false,
        pendingSyncCount = 0,
        lastSyncedAtMillis = System.currentTimeMillis(),
        lastSyncMessage = summary
      )
    }
  }

  fun markTransientFailure(message: String) {
    _syncStatus.update {
      it.copy(
        lastSyncMessage = message
      )
    }
  }

  private fun checkNetworkConnected(): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
  }
}
