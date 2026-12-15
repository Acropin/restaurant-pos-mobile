package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.local.ServeDeskDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.local.StaffSessionStore
import com.example.data.remote.HttpRestroStaffApi
import com.example.data.remote.RestroStaffApi
import com.example.data.sync.LocalHubSyncEngine
import com.example.data.sync.ServeDeskRepository
import com.example.security.CredentialManagerGoogleSignInGateway
import com.example.security.GoogleSignInGateway
import okhttp3.OkHttpClient

class ServeDeskApp : Application(), ImageLoaderFactory {
  lateinit var database: ServeDeskDatabase
    private set
  lateinit var settingsDataStore: SettingsDataStore
    private set
  lateinit var sessionStore: StaffSessionStore
    private set
  lateinit var syncEngine: LocalHubSyncEngine
    private set
  lateinit var restroApi: RestroStaffApi
    internal set
  lateinit var googleSignInGateway: GoogleSignInGateway
    internal set
  lateinit var repository: ServeDeskRepository
    internal set

  val sharedHttpClient: OkHttpClient by lazy { HttpRestroStaffApi.defaultOkHttpClient() }

  internal var testSleeper: (suspend (Long) -> Unit)? = null
  internal var testClockMillis: (() -> Long)? = null
  internal var appLinkHostProvider: () -> String = { BuildConfig.RESTRO_APP_LINK_HOST }

  override fun onCreate() {
    super.onCreate()
    database = ServeDeskDatabase.getInstance(this)
    settingsDataStore = SettingsDataStore(this)
    sessionStore = StaffSessionStore(this)
    syncEngine = LocalHubSyncEngine(this, database.waiterDao())
    restroApi = HttpRestroStaffApi(
      baseUrlProvider = { BuildConfig.RESTRO_API_BASE_URL },
      defaultCustomerOriginProvider = { BuildConfig.CUSTOMER_WEB_ORIGIN },
      client = sharedHttpClient
    )
    googleSignInGateway = CredentialManagerGoogleSignInGateway(
      webClientIdProvider = { BuildConfig.GOOGLE_WEB_CLIENT_ID }
    )
    repository = ServeDeskRepository(database, database.waiterDao(), syncEngine, restroApi, com.example.data.sync.WaiterSignals(sharedHttpClient))
  }

  override fun newImageLoader(): ImageLoader {
    return ImageLoader.Builder(this)
      .okHttpClient(sharedHttpClient)
      .memoryCache {
        MemoryCache.Builder(this)
          .maxSizePercent(0.15)
          .build()
      }
      .diskCache {
        DiskCache.Builder()
          .directory(cacheDir.resolve("coil_dish_thumbs"))
          .maxSizeBytes(30L * 1024L * 1024L)
          .build()
      }
      .respectCacheHeaders(true)
      .build()
  }
}
