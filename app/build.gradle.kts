plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.servedesk.wtqrk"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    val configuredAppLinkHost = sequenceOf(
      System.getenv("RESTRO_APP_LINK_HOST"),
      listOf(".env", ".env.example").firstNotNullOfOrNull { name ->
        val f = rootProject.file(name)
        if (!f.exists()) null
        else f.readLines()
          .asSequence()
          .map { it.trim() }
          .firstOrNull { it.startsWith("RESTRO_APP_LINK_HOST=") }
          ?.substringAfter("=")
          ?.trim()
          ?.removeSurrounding("\"")
          ?.removeSurrounding("'")
      }
    ).firstOrNull { !it.isNullOrBlank() && !it.equals("UNCONFIGURED", ignoreCase = true) }
      ?.removePrefix("https://")
      ?.removePrefix("http://")
      ?.substringBefore("/")
      ?: "unconfigured.invalid"
    manifestPlaceholders["restroAppLinkHost"] = configuredAppLinkHost
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)

  // Google Sign-In via Jetpack Credential Manager (direct backend token exchange; no Firebase needed)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.zxing.core)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
}

fun resolveReleaseConfigValue(key: String): String {
  val envVal = System.getenv(key)?.trim().orEmpty()
  if (envVal.isNotEmpty()) return envVal
  val envFile = rootProject.file(".env")
  if (envFile.exists()) {
    val fromFile = envFile.readLines()
      .asSequence()
      .map { it.trim() }
      .firstOrNull { it.startsWith("$key=") }
      ?.substringAfter("=")
      ?.trim()
      ?.removeSurrounding("\"")
      ?.removeSurrounding("'")
      .orEmpty()
    if (fromFile.isNotEmpty()) return fromFile
  }
  return ""
}

tasks.register("validateReleaseConfig") {
  group = "verification"
  description = "Fails release builds unless production runtime origins, Google client ID, and keystore secrets are supplied."
  doLast {
    val apiBase = resolveReleaseConfigValue("RESTRO_API_BASE_URL")
    val googleClientId = resolveReleaseConfigValue("GOOGLE_WEB_CLIENT_ID")
    val customerOrigin = resolveReleaseConfigValue("CUSTOMER_WEB_ORIGIN")
    val appLinkHost = resolveReleaseConfigValue("RESTRO_APP_LINK_HOST")
    val keystorePath = resolveReleaseConfigValue("KEYSTORE_PATH")
    val storePassword = resolveReleaseConfigValue("STORE_PASSWORD")
    val keyPassword = resolveReleaseConfigValue("KEY_PASSWORD")

    val problems = mutableListOf<String>()
    fun requireConfiguredHttps(name: String, value: String) {
      if (value.isBlank() || value.equals("UNCONFIGURED", ignoreCase = true) || value.contains("servedesk.app", ignoreCase = true)) {
        problems += "$name must be configured to a production Restro HTTPS origin (not UNCONFIGURED or legacy servedesk.app)."
      } else if (!value.startsWith("https://", ignoreCase = true)) {
        problems += "$name must start with https://"
      }
    }
    requireConfiguredHttps("RESTRO_API_BASE_URL", apiBase)
    requireConfiguredHttps("CUSTOMER_WEB_ORIGIN", customerOrigin)
    if (googleClientId.isBlank() || googleClientId.equals("UNCONFIGURED", ignoreCase = true)) {
      problems += "GOOGLE_WEB_CLIENT_ID must be configured for production Google Sign-In."
    }
    if (appLinkHost.isBlank() || appLinkHost.equals("UNCONFIGURED", ignoreCase = true) ||
      appLinkHost.equals("unconfigured.invalid", ignoreCase = true) || appLinkHost.contains("servedesk.app", ignoreCase = true)
    ) {
      problems += "RESTRO_APP_LINK_HOST must be set to a valid HTTPS invite host."
    }
    if (keystorePath.isBlank() || !file(keystorePath).exists()) {
      problems += "KEYSTORE_PATH must point to an existing upload keystore file."
    }
    if (storePassword.isBlank()) problems += "STORE_PASSWORD must be provided."
    if (keyPassword.isBlank()) problems += "KEY_PASSWORD must be provided."

    if (problems.isNotEmpty()) {
      throw GradleException("Release build blocked due to incomplete production configuration:\n - " + problems.joinToString("\n - "))
    }
  }
}

tasks.matching {
  it.name in setOf("assembleRelease", "bundleRelease", "packageReleaseBundle", "lintVitalRelease")
}.configureEach {
  dependsOn("validateReleaseConfig")
}
