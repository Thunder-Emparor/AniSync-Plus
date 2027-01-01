package com.anisync.android.di

import android.content.Context
import android.os.Build
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.Options
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.anisync.android.data.media.MediaHttp
import com.anisync.android.extension.ExtensionIconRequest
import com.anisync.android.extension.ExtensionImageRequest
import com.anisync.android.extension.ExtensionRepository
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okio.Buffer
import javax.inject.Singleton

/**
 * Provides an optimized ImageLoader with:
 * - Disk cache sized to the device, capped at 128MB
 * - 25% memory cache of available app heap
 * - 200ms crossfade animation for smooth loading
 * - Hardware bitmaps, uploaded to the GPU as they decode instead of on the first frame that draws them
 * - GIF decoding (hardware-accelerated on API 28+)
 * - Yugen-style Mihon extension cover fetcher routing through HttpSource.client & headers
 */
@Module
@InstallIn(SingletonComponent::class)
object ImageLoaderModule {

    private const val DISK_CACHE_PERCENT = 0.02            // 2% of device storage, Coil's own default shape
    private const val DISK_CACHE_MIN_BYTES = 32L * 1024 * 1024
    private const val DISK_CACHE_MAX_BYTES = 128L * 1024 * 1024
    // A hardware bitmap takes 4 bytes a pixel, so this holds as many images as 12.5% did at RGB_565.
    private const val MEMORY_CACHE_PERCENT = 0.25
    private const val CROSSFADE_DURATION_MS = 200

    @Provides
    @Singleton
    fun provideImageLoader(
        @ApplicationContext context: Context,
        extensionRepository: Lazy<ExtensionRepository>
    ): ImageLoader {
        return ImageLoader.Builder(context)
            // Browser User-Agent + flaky-network timeouts/retry. CDNs that bot-filter the
            // default OkHttp UA (catbox, imgur, …) are the main reason embedded images
            // "sometimes don't load". See [MediaHttp].
            .components {
                add(ExtensionImageKeyer())
                add(ExtensionImageFetcher.Factory(extensionRepository))
                add(ExtensionIconKeyer())
                add(ExtensionIconFetcher.Factory(extensionRepository))
                add(OkHttpNetworkFetcherFactory(callFactory = { MediaHttp.imageClient }))
                if (Build.VERSION.SDK_INT >= 28) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(SvgDecoder.Factory())
            }
            // Smooth crossfade transition when images load
            .crossfade(CROSSFADE_DURATION_MS)
            // Anything that reads pixels or draws into a software canvas asks for allowHardware(false).
            .allowHardware(true)
            // Disk cache for offline image storage. 2% of total device storage, so anything past
            // roughly 6 GB lands on the 128 MB ceiling and the percentage only bites on genuinely
            // small devices. Nothing here expires by age, only the byte ceiling evicts, so the
            // cache settles at whichever bound applies and stays there. That is why the ceiling is
            // the number that matters: it was a flat 256 MB.
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizePercent(DISK_CACHE_PERCENT)
                    .minimumMaxSizeBytes(DISK_CACHE_MIN_BYTES)
                    .maximumMaxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            // Memory cache using percentage of available heap
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, MEMORY_CACHE_PERCENT)
                    .build()
            }
            // Server cache headers are ignored: AniList cover/banner URLs are content-addressed
            // and effectively immutable, but the CDN sends short/again-validate headers that
            // would re-fetch on every view. Coil 3's default CacheStrategy already serves the
            // disk copy whenever one exists, so covers load instantly on revisit and offline.
            .build()
    }

    private class ExtensionImageKeyer : Keyer<ExtensionImageRequest> {
        override fun key(data: ExtensionImageRequest, options: Options): String =
            // Headers/base can change the bytes a CDN returns for the same URL.
            "ext_${data.extensionId}|${data.url}|${data.baseUrl.orEmpty()}|" +
                data.headers.entries.sortedBy { it.key.lowercase() }
                    .joinToString(",") { "${it.key.lowercase()}=${it.value}" }
    }

    private class ExtensionIconKeyer : Keyer<ExtensionIconRequest> {
        override fun key(data: ExtensionIconRequest, options: Options): String =
            "ext_icon_${data.extensionId}|${data.iconUrl.orEmpty()}"
    }

    private suspend fun fetchWithDiskCache(
        cacheKey: String,
        options: Options,
        imageLoader: ImageLoader,
        loadBytes: suspend () -> ByteArray?
    ): FetchResult? {
        if (options.diskCachePolicy.readEnabled) {
            imageLoader.diskCache?.openSnapshot(cacheKey)?.let { snapshot ->
                return SourceFetchResult(
                    source = ImageSource(
                        file = snapshot.data,
                        fileSystem = imageLoader.diskCache!!.fileSystem,
                        diskCacheKey = cacheKey,
                        closeable = snapshot
                    ),
                    mimeType = null,
                    dataSource = DataSource.DISK
                )
            }
        }
        val bytes = loadBytes() ?: return null
        if (options.diskCachePolicy.writeEnabled) {
            val diskCache = imageLoader.diskCache
            val editor = diskCache?.openEditor(cacheKey)
            if (editor != null) {
                val committed = runCatching {
                    diskCache.fileSystem.write(editor.data) { write(bytes) }
                    editor.commitAndOpenSnapshot()
                }.onFailure { runCatching { editor.abort() } }.getOrNull()
                if (committed != null) {
                    return SourceFetchResult(
                        source = ImageSource(
                            file = committed.data,
                            fileSystem = diskCache.fileSystem,
                            diskCacheKey = cacheKey,
                            closeable = committed
                        ),
                        mimeType = null,
                        dataSource = DataSource.NETWORK
                    )
                }
            }
        }
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), options.fileSystem),
            mimeType = null,
            dataSource = DataSource.NETWORK
        )
    }

    private class ExtensionImageFetcher(
        private val data: ExtensionImageRequest,
        private val options: Options,
        private val imageLoader: ImageLoader,
        private val extensionRepository: Lazy<ExtensionRepository>
    ) : Fetcher {
        override suspend fun fetch(): FetchResult? = fetchWithDiskCache(
            cacheKey = ExtensionImageKeyer().key(data, options),
            options = options,
            imageLoader = imageLoader,
            loadBytes = {
                extensionRepository.get()
                    .loadExtensionImageBytes(data.extensionId, data.url, data.headers, data.baseUrl)
            }
        )

        class Factory(
            private val extensionRepository: Lazy<ExtensionRepository>
        ) : Fetcher.Factory<ExtensionImageRequest> {
            override fun create(
                data: ExtensionImageRequest,
                options: Options,
                imageLoader: ImageLoader
            ): Fetcher = ExtensionImageFetcher(data, options, imageLoader, extensionRepository)
        }
    }

    private class ExtensionIconFetcher(
        private val data: ExtensionIconRequest,
        private val options: Options,
        private val imageLoader: ImageLoader,
        private val extensionRepository: Lazy<ExtensionRepository>
    ) : Fetcher {
        override suspend fun fetch(): FetchResult? = fetchWithDiskCache(
            cacheKey = "ext_icon_${data.extensionId}|${data.iconUrl.orEmpty()}",
            options = options,
            imageLoader = imageLoader,
            loadBytes = { extensionRepository.get().loadExtensionIconBytes(data.extensionId, data.iconUrl) }
        )

        class Factory(
            private val extensionRepository: Lazy<ExtensionRepository>
        ) : Fetcher.Factory<ExtensionIconRequest> {
            override fun create(
                data: ExtensionIconRequest,
                options: Options,
                imageLoader: ImageLoader
            ): Fetcher = ExtensionIconFetcher(data, options, imageLoader, extensionRepository)
        }
    }
}