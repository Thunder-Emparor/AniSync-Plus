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
# Extension code is loaded dynamically (DexClassLoader / ChildFirstPathClassLoader
# with the app classloader as parent) and links against host classes by their
# original names. R8 cannot see those references, so every host package an
# extension can plausibly link against must be kept unrenamed and unshrunk.
# Missing kotlin.** here broke signed builds: R8 tree-shook stdlib facade
# classes the app itself does not reference (e.g. kotlin.collections.SetsKt),
# and extension catalogs failed with NoClassDefFoundError. Debug builds do not
# run R8, which is why only the signed release was affected.
-keepattributes Signature,Annotation,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Kotlin stdlib + kotlinx (coroutines, serialization, datetime, io,
# collections-immutable): extension bytecode references these everywhere,
# including facade classes like kotlin.collections.SetsKt / MapsKt.
-keep class kotlin.** { *; }
-keep interface kotlin.** { *; }
-dontwarn kotlin.**
-keep class kotlinx.** { *; }
-keep interface kotlinx.** { *; }
-dontwarn kotlinx.**
-keep class org.jetbrains.annotations.** { *; }
-dontwarn org.jetbrains.annotations.**

# AndroidX pieces named in Mihon/CloudStream API signatures.
-keep class androidx.annotation.** { *; }
-keep class androidx.core.** { *; }
-keep interface androidx.core.** { *; }
-dontwarn androidx.core.**

# Libraries the CloudStream runtime API exposes to plugins.
-keep class com.google.gson.** { *; }
-keep interface com.google.gson.** { *; }
-dontwarn com.google.gson.**
-keep class io.ktor.** { *; }
-keep interface io.ktor.** { *; }
-dontwarn io.ktor.**
-keep class dev.whyoleg.cryptography.** { *; }
-keep interface dev.whyoleg.cryptography.** { *; }
-dontwarn dev.whyoleg.cryptography.**

-keep class eu.kanade.tachiyomi.** { *; }
-keep interface eu.kanade.tachiyomi.** { *; }
# Aniyomi/Tsundoku: keiyoushi annotation stub (eu.kanade.tachiyomi.torrentutils
# and animesource MPVStreamable are covered by the blanket keep above).
-keep class keiyoushi.** { *; }
-keep interface keiyoushi.** { *; }
-dontwarn keiyoushi.**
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
