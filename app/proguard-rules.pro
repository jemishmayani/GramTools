# What the shrinker must leave alone. Most libraries bring their own rules (kotlinx.serialization,
# Media3, Compose, DataStore); these are the rest.

# Names stay as they are: a crash note is only useful if it can be read, and the size is in the
# unused code, not in the names.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# The library that removes backgrounds is called from its own machine code, by name.
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**
