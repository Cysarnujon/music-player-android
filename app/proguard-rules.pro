# jaudiotagger performs format and tag discovery at runtime.
-keep class org.jaudiotagger.** { *; }

# fpcalc includes native bindings used by the music-recognition feature.
-keep class com.lalilu.fpcalc.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep annotations and generic signatures used by reflection-based libraries.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
