# Keep WebView JavaScript bridge interfaces and annotated methods intact.
-keepattributes JavascriptInterface,*Annotation*,Signature,InnerClasses,EnclosingMethod,LineNumberTable
-renamesourcefileattribute SourceFile

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.example.ui.components.RrAndroidBridge { *; }
-keep class com.example.ui.components.TvMediaBridge { *; }

# Keep Media3 / OkHttp cleanly without noisy warnings under R8.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn androidx.media3.**

# Strip verbose/debug logs in release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
