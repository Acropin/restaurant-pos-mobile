# Acropin Restro Waiter R8/ProGuard keep rules

# Room database & migrations
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# Jetpack Credential Manager & Google Identity Services
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**

# OkHttp & Coil
-dontwarn okhttp3.**
-dontwarn okio.**
-keepclassmembers class * {
    @androidx.annotation.Keep <methods>;
}
