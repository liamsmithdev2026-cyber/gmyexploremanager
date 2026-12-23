# ============================================================
# GMY Explorer Manager – ProGuard / R8 Rules
# ============================================================

# ---------- General Android / Kotlin boilerplate ----------

# Keep line numbers for crash stacks
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlin metadata (required for reflection, coroutines, serialization)
-keepattributes *Annotation*, Signature, Exceptions, InnerClasses, EnclosingMethod

# Keep all public constructors used by reflection
-keepclassmembers class * {
    public <init>(...);
}

# Enums – preserve values() and valueOf()
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Parcelable
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Serializable
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# BuildConfig
-keep class **.BuildConfig { *; }

# ---------- Gson / JSON serialization ----------

-keepattributes Signature
-keepattributes *Annotation*
-keep class sun.misc.Unsafe { *; }
-keep class com.google.gson.** { *; }
-keep class com.google.gson.stream.** { *; }

# Keep all data-model classes in the localsend package used for Gson (de)serialization
-keep class com.gmy.exploremanager.feature.localsend.** { *; }
-keepclassmembers class com.gmy.exploremanager.feature.localsend.** {
    <fields>;
    <init>(...);
}

# Keep all data classes in the whole app package for Gson safety
-keep class com.gmy.exploremanager.** implements java.io.Serializable { *; }

# ---------- NanoHTTPD ----------

-keep class fi.iki.elonen.** { *; }
-keepclassmembers class fi.iki.elonen.** { *; }
-dontwarn fi.iki.elonen.**

# ---------- BouncyCastle (TLS / crypto) ----------

-keep class org.bouncycastle.** { *; }
-keepclassmembers class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.bouncycastle.ocsp.**
-dontwarn org.bouncycastle.jce.provider.**

# ---------- Kotlin Coroutines ----------

-keep class kotlinx.coroutines.** { *; }
-keepclassmembers class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Coroutine debug agent – not needed in release
-assumenosideeffects class kotlinx.coroutines.debug.** { *; }

# ---------- OkHttp + Okio ----------

-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keepclassmembers class okhttp3.** { *; }
-dontwarn okhttp3.**

-keep class okio.** { *; }
-keepclassmembers class okio.** { *; }
-dontwarn okio.**

# ---------- AndroidX Media3 / ExoPlayer ----------

-keep class androidx.media3.** { *; }
-keepclassmembers class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ---------- ZoomImage (panpf) ----------

-keep class com.github.panpf.** { *; }
-keepclassmembers class com.github.panpf.** { *; }
-dontwarn com.github.panpf.**

-keep class io.github.panpf.** { *; }
-keepclassmembers class io.github.panpf.** { *; }
-dontwarn io.github.panpf.**

# ---------- Coil3 ----------

-keep class coil3.** { *; }
-keepclassmembers class coil3.** { *; }
-dontwarn coil3.**

# ---------- Apache Commons Compress ----------

-keep class org.apache.commons.compress.** { *; }
-keepclassmembers class org.apache.commons.compress.** { *; }
-dontwarn org.apache.commons.compress.**

# ---------- Shizuku / AIDL / IPC ----------

-keep class rikka.** { *; }
-keepclassmembers class rikka.** { *; }
-dontwarn rikka.**

-keep class moe.shizuku.** { *; }
-keepclassmembers class moe.shizuku.** { *; }
-dontwarn moe.shizuku.**

# ---------- Jetpack Compose (R8 handles most, but guard annotations) ----------

-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# ---------- OpenDocument.core (libodr_jni.so JNI bindings) ----------

-keep class app.opendocument.core.** { *; }
-keep public class * extends java.lang.Exception

# ---------- Miscellaneous suppression ----------

-dontwarn javax.annotation.**
-dontwarn javax.inject.**
-dontwarn sun.misc.**
-dontwarn java.lang.instrument.**
