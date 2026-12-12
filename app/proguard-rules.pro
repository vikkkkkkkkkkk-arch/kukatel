# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class sk.kukatel.tv.** {
    *** Companion;
}
-keepclasseswithmembers class sk.kukatel.tv.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Retrofit
-keepattributes Signature, Exceptions
-dontwarn retrofit2.**

# libVLC JNI
-keep class org.videolan.libvlc.** { *; }
