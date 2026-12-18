# Focus: keep the whole app untouched (activities, services, receivers, web server, reflection).
-keep class com.focus.app.** { *; }
-keepclassmembers class com.focus.app.** { *; }

# Local web server / WebSocket (NanoHTTPD)
-keep class fi.iki.elonen.** { *; }
-dontwarn fi.iki.elonen.**

# Keep useful info for crash reports
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Optional annotations referenced by libraries
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn kotlin.**
