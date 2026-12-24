# Only for the build that "Check on a phone" taps through (-Ptour): the tours are a second app that
# uses these from the first, so they can't be shrunk away. The other libraries are shrunk as usual.
-keep class com.insula.gramtools.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.tracing.** { *; }
-keep class androidx.annotation.** { *; }
-keep class androidx.concurrent.futures.** { *; }
-keep class com.google.common.util.concurrent.ListenableFuture { *; }
-dontwarn **
