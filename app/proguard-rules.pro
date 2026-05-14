# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified in the
# Android SDK proguard/proguard-android-optimize.txt file.

# Hilt
-keep class dagger.hilt.** { *; }
-keep @dagger.hilt.android.lifecycle.HiltViewModel class * { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao class *

# Kotlin serialization / coroutines
-keepclassmembers class kotlinx.coroutines.** { *; }

# Keep data classes used by Room and domain models
-keepclassmembers class com.eumeter.app.data.local.entity.** { *; }
-keepclassmembers class com.eumeter.app.domain.model.** { *; }
