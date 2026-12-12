# Android-compatible R8 configuration: remove optional desktop-only paths from jaudiotagger.
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**

-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep metadata required by reflection-based libraries.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
