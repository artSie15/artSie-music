# artSong R8 / ProGuard optimization & keep rules

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Entry points & foreground media service
-keep class com.example.MainActivity { *; }
-keep class com.example.playback.PlaybackService { *; }

# Keep kotlinx.serialization companions and generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.Annotations.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.data.model.**$$serializer { *; }
-keepclassmembers class com.example.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.AppRoute**$$serializer { *; }
-keepclassmembers class com.example.AppRoute** {
    *** Companion;
}

# Room & Media3 & Rhino safety
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.mozilla.**
-keep class org.mozilla.javascript.** { *; }
