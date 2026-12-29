# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class app.chan24.android.**$$serializer { *; }
-keepclassmembers class app.chan24.android.** { *** Companion; }
-keepclasseswithmembers class app.chan24.android.** { kotlinx.serialization.KSerializer serializer(...); }
# OkHttp / Okio warnings
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
