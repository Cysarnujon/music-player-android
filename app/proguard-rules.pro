# Android-compatible R8 configuration: remove optional desktop-only paths from jaudiotagger.
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**

# Preserve native entry points used by the audio fingerprint library.
-keep class com.lalilu.fpcalc.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep metadata required by reflection-based libraries.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
