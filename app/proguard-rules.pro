# Keep Data models, Biometric, Services, and Receivers for Play Console AAB release builds
-keep class com.stealthlock.compose.data.** { *; }
-keep class androidx.biometric.** { *; }
-keepclassmembers class * extends android.app.Service { *; }
-keepclassmembers class * extends android.content.BroadcastReceiver { *; }
-dontwarn androidx.biometric.**
