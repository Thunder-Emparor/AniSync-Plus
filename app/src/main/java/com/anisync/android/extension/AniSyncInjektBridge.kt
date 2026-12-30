package com.anisync.android.extension

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import eu.kanade.tachiyomi.network.AndroidCookieJar
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import kotlinx.serialization.SerialFormat
import kotlinx.serialization.StringFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import nl.adaptivity.xmlutil.XmlDeclMode
import nl.adaptivity.xmlutil.core.XmlVersion
import nl.adaptivity.xmlutil.serialization.XML
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import tachiyomi.core.common.preference.AndroidPreferenceStore
import tachiyomi.core.common.preference.PreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import java.util.concurrent.TimeUnit

class AniSyncNetworkHelper(
    private val context: Context,
    baseClient: OkHttpClient,
    private val androidCookieJar: AndroidCookieJar,
    private val userAgentProvider: () -> String = { ExtensionMediaItem.DEFAULT_USER_AGENT },
) : NetworkHelper() {

    override val cookieJar: AndroidCookieJar get() = androidCookieJar

    override val nonCloudflareClient: OkHttpClient get() = client

    override val client: OkHttpClient = baseClient.newBuilder().apply {
        interceptors().clear()
        networkInterceptors().clear()
        callTimeout(2, TimeUnit.MINUTES)
        cookieJar(androidCookieJar)
        addInterceptor(UncaughtExceptionInterceptor())
        addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))
        addInterceptor(CloudflareInterceptor(context, androidCookieJar, ::defaultUserAgentProvider))
    }.build()

    @Deprecated("The regular client handles Cloudflare by default")
    override val cloudflareClient: OkHttpClient get() = client

    override fun defaultUserAgentProvider(): String = userAgentProvider()
}

/**
 * Registers all global Injekt singletons required by Mihon / Tachiyomi extension APKs
 * (`Application`, `NetworkHelper`, `OkHttpClient`, `AndroidCookieJar`, `PreferenceStore`,
 * `Json`, `XML`, `ProtoBuf`, `JavaScriptEngine`) before any Source class is instantiated.
 */
object AniSyncInjektBridge {

    @Volatile
    private var initialized = false

    val sharedCookieJar: AndroidCookieJar by lazy { AndroidCookieJar() }

    @Synchronized
    fun ensureInitialized(context: Context, baseClient: OkHttpClient) {
        if (initialized) return
        val appContext = context.applicationContext
        val application = appContext as Application
        val networkHelper = AniSyncNetworkHelper(
            context = appContext,
            baseClient = baseClient,
            androidCookieJar = sharedCookieJar,
        )
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val xml = XML.v1 {
            policy {
                ignoreUnknownChildren()
                autoPolymorphic = true
            }
            xmlDeclMode = XmlDeclMode.Charset
            xmlVersion = XmlVersion.XML10
            setIndent(2)
        }
        val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(appContext)
        val preferenceStore = AndroidPreferenceStore(appContext, sharedPreferences)

        Injekt.importModule(object : InjektModule {
            override fun InjektRegistrar.registerInjectables() {
                addSingleton(application)
                addSingletonFactory<Context> { appContext }
                addSingletonFactory<NetworkHelper> { networkHelper }
                addSingletonFactory<OkHttpClient> { networkHelper.client }
                addSingletonFactory<CookieJar> { networkHelper.client.cookieJar }
                addSingletonFactory<AndroidCookieJar> { sharedCookieJar }
                addSingletonFactory<SharedPreferences> { sharedPreferences }
                addSingletonFactory<PreferenceStore> { preferenceStore }
                addSingletonFactory<Json> { json }
                addSingletonFactory<StringFormat> { json }
                addSingletonFactory<SerialFormat> { json }
                addSingletonFactory<XML> { xml }
                addSingletonFactory<ProtoBuf> { ProtoBuf }
                addSingletonFactory<JavaScriptEngine> { JavaScriptEngine(appContext) }
            }
        })
        initialized = true
    }
}
