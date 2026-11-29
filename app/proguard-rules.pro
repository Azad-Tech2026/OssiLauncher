# Keep components referenced from the manifest (R8 keeps them automatically).
-keepattributes *Annotation*

# dadb (ADB client) and its dependencies
-keep class dadb.** { *; }
-dontwarn dadb.**
-dontwarn okio.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn kotlin.**
