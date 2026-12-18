# kotlinx.serialization: keep generated serializers of the app's model classes.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.serigalan.kompendium.** {
    *** Companion;
}
-keepclasseswithmembers class com.serigalan.kompendium.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Optional dependencies that are never used at runtime.
-dontwarn com.google.re2j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
