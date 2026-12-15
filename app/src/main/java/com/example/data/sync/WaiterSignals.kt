package com.example.data.sync

import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import okhttp3.*
import org.json.JSONObject

class WaiterSignals(client: OkHttpClient) : WaiterRealtimeSignalPort {
  private val http = client.newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .pingInterval(60, java.util.concurrent.TimeUnit.SECONDS)
    .build()
  private var current: WebSocket? = null
  override val events = MutableSharedFlow<WaiterRealtimeEvent>(extraBufferCapacity = 1,
    onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)

  @Synchronized override fun disconnect() {
    val prior = current
    current = null
    prior?.cancel()
  }

  @Synchronized override fun connect(sessionToken: String, restaurantId: String) {
    disconnect()
    val origin = BuildConfig.RESTRO_API_BASE_URL.trim().trimEnd('/')
    if (!origin.startsWith("https://") || !restaurantId.matches(Regex("[a-z0-9_-]+"))) return
    val request = Request.Builder().url("$origin/ws?business=$restaurantId&feed=waiter")
      .header("Authorization", "Bearer $sessionToken").build()
    current = http.newWebSocket(request, object : WebSocketListener() {
      private fun signal(ws: WebSocket, type: String, done: Boolean = false) {
        synchronized(this@WaiterSignals) {
          if (ws !== current) return
          if (done) current = null
          events.tryEmit(WaiterRealtimeEvent(restaurantId, type, System.currentTimeMillis()))
        }
      }
      override fun onMessage(webSocket: WebSocket, text: String) {
        if (text.length > 512) return
        when (val type = runCatching { JSONObject(text).getString("type") }.getOrNull()) {
          "orders:changed", "ws:connected" -> signal(webSocket, type)
          "access:revoked" -> {
            signal(webSocket, "access:revoked", true)
            webSocket.cancel()
          }
        }
      }
      override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        signal(webSocket, if (code == 4003) "revalidate" else "retry", true)
        webSocket.close(code, null)
      }
      override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        signal(webSocket, if (response?.code in listOf(401,403)) "revalidate" else "retry", true)
      }
    })
  }
}
