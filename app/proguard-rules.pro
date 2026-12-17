# R8 Source Code Protection, Obfuscation & Shrinking Rules

# Repackage obfuscated classes into a single flat package to hide app architecture
-repackageclasses 'p'
-allowaccessmodification
-overloadaggressively

# Strip source file names and line numbers from stack traces
-renamesourcefileattribute ''

# Strip debug/info/verbose logging calls from release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Preserve @Keep annotations and Firestore data models for serialization
-keep class androidx.annotation.Keep
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @com.google.firebase.firestore.DocumentId <fields>;
    @com.google.firebase.firestore.ServerTimestamp <fields>;
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
}
-keep class com.example.data.model.** { *; }

# Keep Google Mobile Ads / AdMob & Install Referrer entry points
-keep class com.google.android.gms.ads.** { *; }
-keep class com.android.installreferrer.** { *; }
-dontwarn com.google.android.gms.**

# Keep Credential Manager / Google Identity Services
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
