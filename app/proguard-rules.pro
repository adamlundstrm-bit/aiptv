# AIP TV – regler för den optimerade versionen.

# VLC-spelaren anropas från inbyggd kod (JNI) – får inte döpas om eller tas bort.
-keep class org.videolan.** { *; }
-dontwarn org.videolan.**

# Appens datamodeller sparas som JSON (kotlinx.serialization) – behåll dem som de är.
-keep class se.aiptv.tv.data.** { *; }
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, Exceptions
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class * { kotlinx.serialization.KSerializer serializer(...); }

# Mottagare och aktiviteter som systemet startar.
-keep class se.aiptv.tv.App { *; }
-keep class se.aiptv.tv.MainActivity { *; }

# Valfria beroenden som OkHttp och andra bibliotek nämner men inte behöver.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
