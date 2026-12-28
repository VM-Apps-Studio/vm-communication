# VM Communication Release ProGuard / R8 Rules

# Keep Firestore & Realtime Database data models
-keep class com.vmapps.communication.data.** { *; }
-keepclassmembers class com.vmapps.communication.data.** { *; }
-keep class com.vmapps.communication.call.** { *; }

# Keep Firebase & Google Play Services
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.google.firebase.**
-keep class com.google.firebase.** { *; }

# Keep WebRTC native JNI bindings
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
-keep class io.getstream.** { *; }
-dontwarn io.getstream.**

# Keep ZXing QR generator
-dontwarn com.google.zxing.**

# Keep OkHttp / Coil / Coroutines
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn coil.**
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
