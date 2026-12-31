# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.

# Keep Google Tink classes used by EncryptedSharedPreferences
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi
-dontwarn com.google.errorprone.annotations.InlineMe
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.concurrent.GuardedBy

# Jsoup optional re2j regex support (not included as a dependency)
-dontwarn com.google.re2j.Matcher
-dontwarn com.google.re2j.Pattern

# ---- Mihon & CloudStream runtime extension host keep rules ----
-keepattributes Signature,Annotation,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

-keep class eu.kanade.tachiyomi.** { *; }
-keep interface eu.kanade.tachiyomi.** { *; }
-keep class tachiyomi.core.common.** { *; }
-keep interface tachiyomi.core.common.** { *; }
-keep class uy.kohesive.injekt.** { *; }
-keep interface uy.kohesive.injekt.** { *; }
-keep class * extends uy.kohesive.injekt.api.TypeReference { *; }

-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }
-keep interface okio.** { *; }
-keep class com.squareup.zstd.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

-keep class rx.** { *; }
-keep interface rx.** { *; }
-dontwarn rx.**
-keep class app.cash.quickjs.** { *; }
-keep class com.hippo.unifile.** { *; }
-keep interface com.hippo.unifile.** { *; }
-dontwarn com.hippo.unifile.**
-keep class org.jsoup.** { *; }
-keep class nl.adaptivity.xmlutil.** { *; }
-keep interface nl.adaptivity.xmlutil.** { *; }
-dontwarn nl.adaptivity.xmlutil.**
-keep class androidx.preference.** { *; }
-keep interface androidx.preference.** { *; }

-keep class com.lagradost.cloudstream3.** { *; }
-keep interface com.lagradost.cloudstream3.** { *; }
-keep class com.lagradost.api.** { *; }
-keep interface com.lagradost.api.** { *; }
-keep class com.lagradost.nicehttp.** { *; }
-keep interface com.lagradost.nicehttp.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep interface com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-keep class me.xdrop.fuzzywuzzy.** { *; }
-keep class me.xdrop.diffutils.** { *; }
-dontwarn me.xdrop.**
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-keep class com.fleeksoft.ksoup.** { *; }

# ---- Gopeed Go Mobile AAR & JNI runtime ----
-keep class com.gopeed.** { *; }
-keep interface com.gopeed.** { *; }
-keep class go.** { *; }
-dontwarn go.**

# ---- WebView JavascriptInterface bridges (LNReader / Cloudflare) ----
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# ---- Kotlinx Serialization models for Trackers, Extensions & Navigation ----
-keepattributes *Annotation*,InnerClasses,Signature,EnclosingMethod
-keep class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.anisync.android.extension.** { *; }
-keep,includedescriptorclasses class com.anisync.android.simkl.** { *; }
-keep,includedescriptorclasses class com.anisync.android.tracker.** { *; }
-keep,includedescriptorclasses class com.anisync.android.presentation.navigation.** { *; }
-keep,includedescriptorclasses class **$$serializer { *; }
-keepclassmembers class * {
    *** Companion;
}
