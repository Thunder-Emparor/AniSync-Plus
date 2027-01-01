package com.anisync.android.extension

import android.content.Context
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.AnimeSourceFactory
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.animesource.preferenceKey
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Aniyomi (anime APK) extension engine.
 *
 * APK mechanics — repo-index parsing (store `index.json` twin / legacy
 * `index.min.json`), sandbox install under `filesDir/extensions/aniyomi`,
 * signing-key verification, installed scan, classloading, icon extraction,
 * preference rendering — are delegated to a [MihonExtensionEngine] configured
 * with [ApkExtensionConfig.ANIYOMI] (`tachiyomi.animeextension` feature /
 * metadata namespace, `an_` ids). This class adds the anime source logic:
 * catalog/search/latest with [AnimeFilterList], detail + episodes, and the
 * episode -> hosters -> videos -> [ExtensionStreamLink] playback mapping.
 *
 * Lib-16 catalogue (Yuzono) is the baseline: suspend `get*` calls bridge to
 * the legacy Rx `fetch*` overrides through the host stubs, and
 * `loadStreamLinks` falls back from the hoster flow to
 * `getVideoList(episode)` for sources that never adopted hosters.
 * Multi-source APKs surface their first source only (v1 parity with Mihon).
 * Torrent extensions are filtered from repo catalogs and magnet/torrent
 * stream URLs fail with a clear error (no torrent client in the app).
 */
class AniyomiExtensionEngine(
    context: Context,
    httpClient: OkHttpClient,
    json: Json,
) {
    private val apk = MihonExtensionEngine(context, httpClient, json, ApkExtensionConfig.ANIYOMI)

    private class LoadedAnimeExtension(
        val apkPath: String,
        val primarySource: AnimeCatalogueSource,
    )

    private val loadedSources = ConcurrentHashMap<String, LoadedAnimeExtension>()
    private val animeMemoCache = ConcurrentHashMap<String, SAnime>()
    private val episodeMemoCache = ConcurrentHashMap<String, SEpisode>()
    private val animeFilterCache = ConcurrentHashMap<String, AnimeFilterList>()

    // ---- APK mechanics (delegated) ----

    suspend fun fetchRepository(repoUrl: String): Result<List<ExtensionItem>> =
        apk.fetchRepository(repoUrl)

    fun getInstalledExtensions(forceRescanSystem: Boolean = false): List<ExtensionItem> =
        apk.getInstalledExtensions(forceRescanSystem)

    suspend fun installExtension(item: ExtensionItem, sandboxMode: Boolean): Result<ExtensionItem> =
        apk.installExtension(item, sandboxMode).also {
            loadedSources.remove(apk.packageNameFor(item))
        }

    fun uninstallExtension(item: ExtensionItem): Boolean {
        loadedSources.remove(apk.packageNameFor(item))
        return apk.uninstallExtension(item)
    }

    fun evictUninstalled(installedPkgNames: Set<String>) {
        loadedSources.keys.toList().forEach { pkg ->
            if (pkg !in installedPkgNames) loadedSources.remove(pkg)
        }
        apk.evictUninstalled(installedPkgNames)
    }

    suspend fun loadExtensionIconBytes(item: ExtensionItem): ByteArray? =
        apk.loadExtensionIconBytes(item)

    // ---- Source loading ----

    fun loadSource(item: ExtensionItem): AnimeCatalogueSource {
        val pkg = apk.packageNameFor(item)
        val apkPath = apk.apkPathFor(item)
        loadedSources[pkg]?.takeIf { it.apkPath == apkPath }?.let { return it.primarySource }
        val instance = apk.instantiateExtension(item)
        val resolved = when (instance) {
            is AnimeSourceFactory -> instance.createSources().firstOrNull() as? AnimeCatalogueSource
                ?: error("${item.name} AnimeSourceFactory produced no AnimeCatalogueSource")
            is AnimeCatalogueSource -> instance
            is AnimeSource -> error("${item.name} is not a catalogue anime source")
            else -> error("${instance.javaClass.name} does not implement AnimeCatalogueSource")
        }
        loadedSources[pkg] = LoadedAnimeExtension(apkPath, resolved)
        return resolved
    }

    fun getBaseUrl(item: ExtensionItem): String? =
        runCatching { (loadSource(item) as? AnimeHttpSource)?.baseUrl }.getOrNull()

    // ---- Filters ----
    // Native accessor is getFilterList(): AnimeFilterList. For the existing
    // manga FilterList browse UI, getFilterListAsMangaFilters adapts the
    // near-identical hierarchies and syncAdaptedFilters copies edited states
    // back into the cached AnimeFilterList before a catalog call, so the UI
    // agent can either reuse the manga filter sheet or bind AnimeFilterList
    // directly.

    fun getFilterList(item: ExtensionItem): AnimeFilterList {
        val filters = runCatching { loadSource(item).getFilterList() }
            .getOrElse { AnimeFilterList(emptyList()) }
        animeFilterCache[item.id] = filters
        return filters
    }

    fun getFilterListAsMangaFilters(item: ExtensionItem): FilterList =
        FilterList(getFilterList(item).list.map { it.toMangaFilter() })

    fun syncAdaptedFilters(item: ExtensionItem, adapted: FilterList): AnimeFilterList {
        val animeFilters = animeFilterCache[item.id] ?: getFilterList(item)
        animeFilters.list.zip(adapted.list).forEach { (anime, manga) ->
            syncFilterState(anime, manga)
        }
        return animeFilters
    }

    private fun AnimeFilter<*>.toMangaFilter(): Filter<*> = when (this) {
        is AnimeFilter.Header -> Filter.Header(name)
        is AnimeFilter.Separator -> Filter.Separator(name)
        is AnimeFilter.Select<*> -> object : Filter.Select<String>(
            name,
            values.map { it.toString() }.toTypedArray(),
            state,
        ) {}
        is AnimeFilter.Text -> object : Filter.Text(name, state) {}
        is AnimeFilter.CheckBox -> object : Filter.CheckBox(name, state) {}
        is AnimeFilter.TriState -> object : Filter.TriState(name, state) {}
        is AnimeFilter.Group<*> -> object : Filter.Group<Filter<*>>(
            name,
            state.mapNotNull { (it as? AnimeFilter<*>)?.toMangaFilter() },
        ) {}
        is AnimeFilter.Sort -> object : Filter.Sort(
            name,
            values,
            state?.let { Filter.Sort.Selection(it.index, it.ascending) },
        ) {}
    }

    private fun syncFilterState(anime: AnimeFilter<*>, manga: Filter<*>) {
        when {
            anime is AnimeFilter.Select<*> && manga is Filter.Select<*> ->
                anime.state = manga.state
            anime is AnimeFilter.Text && manga is Filter.Text ->
                anime.state = manga.state
            anime is AnimeFilter.CheckBox && manga is Filter.CheckBox ->
                anime.state = manga.state
            anime is AnimeFilter.TriState && manga is Filter.TriState ->
                anime.state = manga.state
            anime is AnimeFilter.Sort && manga is Filter.Sort ->
                anime.state = manga.state?.let { AnimeFilter.Sort.Selection(it.index, it.ascending) }
            anime is AnimeFilter.Group<*> && manga is Filter.Group<*> ->
                anime.state.zip(manga.state).forEach { (a, m) ->
                    if (a is AnimeFilter<*> && m is Filter<*>) syncFilterState(a, m)
                }
        }
    }

    // ---- Catalog ----

    suspend fun getCatalog(
        item: ExtensionItem,
        filterMode: ExtensionFilterMode,
        query: String,
        animeFilters: AnimeFilterList? = null,
        page: Int = 1,
    ): Result<List<ExtensionCatalogCard>> = withContext(Dispatchers.IO) {
        runCatching {
            val source = loadSource(item)
            val httpSrc = source as? AnimeHttpSource
            val effectiveFilters = animeFilters ?: source.getFilterList()
            val animesPage = when {
                query.isNotBlank() || animeFilters != null ->
                    source.getSearchAnime(page, query, effectiveFilters)
                filterMode == ExtensionFilterMode.LATEST && source.supportsLatest ->
                    source.getLatestUpdates(page)
                else -> source.getPopularAnime(page)
            }
            animesPage.animes.mapIndexed { idx, anime ->
                val rawUrl = runCatching { anime.url }.getOrDefault("")
                if (rawUrl.isNotBlank()) {
                    animeMemoCache["${item.id}|$rawUrl"] = anime
                }
                val thumb = resolveExtensionUrl(
                    httpSrc?.baseUrl,
                    runCatching { anime.thumbnail_url }.getOrNull(),
                )
                if (!thumb.isNullOrBlank()) anime.thumbnail_url = thumb
                ExtensionCatalogCard(
                    id = "${item.id}_${idx}_${rawUrl.hashCode()}",
                    url = rawUrl,
                    title = runCatching { anime.title }.getOrDefault(""),
                    subtitle = source.name,
                    coverUrl = thumb,
                    coverBaseUrl = httpSrc?.baseUrl,
                )
            }
        }
    }

    // ---- Detail + episodes ----

    suspend fun getDetailsAndEpisodes(
        item: ExtensionItem,
        animeUrl: String,
        fallbackTitle: String,
        fallbackCover: String?,
    ): Result<ExtensionFallbackDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val source = loadSource(item)
            val httpSrc = source as? AnimeHttpSource
            val sanime = buildSourceAnime(item.id, animeUrl, fallbackTitle, fallbackCover)
            val update = runCatching {
                source.getAnimeEpisodeUpdate(sanime, emptyList(), fetchDetails = true, fetchEpisodes = true)
            }.getOrNull()
            val details = update?.anime ?: runCatching {
                source.getAnimeDetails(sanime)
            }.getOrDefault(sanime)
            val detailsUrl = runCatching { details.url }.getOrDefault("").ifBlank { animeUrl }
            details.url = detailsUrl
            animeMemoCache["${item.id}|$detailsUrl"] = details

            val rawEpisodes: List<Pair<SEpisode, Int?>> = update?.episodes
                ?.map { it to seasonOf(details) }
                ?: fetchEpisodesWithSeasonFallback(source, details)
            val items = normalizeAndCacheEpisodes(item.id, rawEpisodes, details, source, httpSrc)

            val detailsThumb = resolveExtensionUrl(
                httpSrc?.baseUrl,
                runCatching { details.thumbnail_url }.getOrNull(),
            )?.takeUnless { it == detailsUrl || it == animeUrl }
                ?: resolveExtensionUrl(httpSrc?.baseUrl, runCatching { sanime.thumbnail_url }.getOrNull())
                ?: resolveExtensionUrl(httpSrc?.baseUrl, fallbackCover)

            val statusLabel = when (runCatching { details.status }.getOrDefault(SAnime.UNKNOWN)) {
                SAnime.ONGOING -> "Airing"
                SAnime.COMPLETED, SAnime.PUBLISHING_FINISHED -> "Finished"
                SAnime.ON_HIATUS -> "Hiatus"
                SAnime.CANCELLED -> "Cancelled"
                SAnime.LICENSED -> "Licensed"
                else -> "Anime"
            }
            val resolvedTitle = runCatching { details.title }.getOrDefault("")
                .takeIf { it.isNotBlank() } ?: fallbackTitle
            ExtensionFallbackDetail(
                title = resolvedTitle,
                coverUrl = detailsThumb,
                coverBaseUrl = httpSrc?.baseUrl,
                description = runCatching { details.description }.getOrNull().orEmpty(),
                genres = runCatching { details.getGenres() }.getOrNull().orEmpty(),
                status = statusLabel,
                items = items,
            )
        }
    }

    suspend fun getEpisodes(
        item: ExtensionItem,
        showUrl: String,
    ): Result<List<ExtensionMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val source = loadSource(item)
            val httpSrc = source as? AnimeHttpSource
            val sanime = buildSourceAnime(item.id, showUrl, "", null)
            val rawEpisodes = fetchEpisodesWithSeasonFallback(source, sanime)
            normalizeAndCacheEpisodes(item.id, rawEpisodes, sanime, source, httpSrc)
        }
    }

    /**
     * Episode list, flattening seasons when the direct list is empty:
     * season-shaped sources (`fetch_type = Seasons`) return seasons from
     * `getSeasonList` and episodes per season. Full season UI is out of
     * scope for v1; episodes carry their season number.
     */
    private suspend fun fetchEpisodesWithSeasonFallback(
        source: AnimeCatalogueSource,
        anime: SAnime,
    ): List<Pair<SEpisode, Int?>> {
        val direct = runCatching { source.getEpisodeList(anime) }.getOrNull().orEmpty()
        if (direct.isNotEmpty()) return direct.map { it to seasonOf(anime) }
        val seasons = runCatching { source.getSeasonList(anime) }.getOrNull().orEmpty()
        val realSeasons = seasons.filter { runCatching { it.url }.getOrDefault("") != anime.url }
        if (realSeasons.isEmpty()) return emptyList()
        return realSeasons.flatMap { season ->
            runCatching { source.getEpisodeList(season) }.getOrNull().orEmpty()
                .map { it to seasonOf(season) }
        }
    }

    private fun seasonOf(anime: SAnime): Int? =
        runCatching { anime.season_number }.getOrDefault(-1.0)
            .takeIf { it >= 1.0 }?.toInt()

    private fun buildSourceAnime(
        extensionId: String,
        animeUrl: String,
        fallbackTitle: String,
        fallbackCover: String?,
    ): SAnime {
        val cached = animeMemoCache["$extensionId|$animeUrl"]
        val target = cached?.let { runCatching { it.copy() }.getOrNull() } ?: SAnime.create()
        return target.apply {
            url = animeUrl
            if (runCatching { title }.getOrDefault("").isBlank() && fallbackTitle.isNotBlank()) {
                title = fallbackTitle
            }
            if (thumbnail_url.isNullOrBlank() && !fallbackCover.isNullOrBlank()) {
                thumbnail_url = fallbackCover
            }
        }
    }

    private fun normalizeAndCacheEpisodes(
        extensionId: String,
        rawEpisodes: List<Pair<SEpisode, Int?>>,
        sanime: SAnime,
        source: AnimeCatalogueSource,
        httpSrc: AnimeHttpSource?,
    ): List<ExtensionMediaItem> {
        val unique = rawEpisodes.distinctBy { (episode, _) ->
            runCatching { episode.url }.getOrDefault("")
        }
        if (httpSrc != null) {
            unique.forEach { (episode, _) ->
                runCatching { httpSrc.prepareNewEpisode(episode, sanime) }
            }
        }
        // Aniyomi sources return newest-first; reverse once into chronological
        // order, matching the Mihon chapter handling.
        val ordered = unique.asReversed()
        return ordered.mapIndexed { idx, (episode, season) ->
            val url = runCatching { episode.url }.getOrDefault("")
            if (url.isNotBlank()) episodeMemoCache["$extensionId|$url"] = episode
            episode.toMediaItem(idx + 1, source.name, httpSrc?.baseUrl, season)
        }
    }

    private fun SEpisode.toMediaItem(
        fallbackNum: Int,
        sourceName: String,
        baseUrl: String?,
        season: Int?,
    ): ExtensionMediaItem {
        val numberFloat = runCatching { episode_number }.getOrDefault(-1f)
        val num = if (numberFloat >= 0f) numberFloat.toInt() else fallbackNum
        val dateText = if (date_upload > 0L) {
            val ms = if (date_upload < 10_000_000_000L) date_upload * 1000L else date_upload
            java.text.SimpleDateFormat("dd-MM-yyyy", java.util.Locale.US).format(java.util.Date(ms))
        } else {
            null
        }
        return ExtensionMediaItem(
            number = num,
            title = runCatching { name }.getOrDefault("").ifBlank { "Episode $num" },
            subtitle = scanlator?.takeIf { it.isNotBlank() } ?: sourceName,
            url = runCatching { url }.getOrDefault(""),
            thumbnailUrl = resolveExtensionUrl(baseUrl, preview_url),
            description = summary.orEmpty(),
            airDate = dateText,
            season = season,
        )
    }

    // ---- Stream links ----

    suspend fun loadStreamLinks(
        item: ExtensionItem,
        episodeUrl: String,
    ): Result<List<ExtensionStreamLink>> = withContext(Dispatchers.IO) {
        runCatching {
            val source = loadSource(item)
            val httpSrc = source as? AnimeHttpSource
            val episode = buildSourceEpisode(item.id, episodeUrl)

            // Hosters first (lib-16 two-step flow); sources that never adopted
            // hosters return empty/throw here and fall back to the direct
            // getVideoList(episode) legacy path.
            var hosterFailure: Throwable? = null
            val hosters = runCatching { source.getHosterList(episode) }
                .onFailure { hosterFailure = it }
                .getOrNull()
                .orEmpty()
            val sortedHosters = if (httpSrc != null && hosters.isNotEmpty()) {
                runCatching { with(httpSrc) { hosters.sortHosters() } }.getOrDefault(hosters)
            } else {
                hosters
            }

            val collected = mutableListOf<Pair<String, Video>>()
            for (hoster in sortedHosters) {
                val videos = hoster.videoList
                    ?: runCatching { source.getVideoList(hoster) }.getOrNull()
                    ?: emptyList()
                val hosterName = hoster.hosterName
                    .takeUnless { it.isBlank() || it == Hoster.NO_HOSTER_LIST }
                    .orEmpty()
                videos.forEach { collected += hosterName to it }
            }

            if (collected.isEmpty()) {
                val direct = runCatching { source.getVideoList(episode) }
                direct.getOrNull()?.forEach { collected += "" to it }
                if (collected.isEmpty()) {
                    val failure = direct.exceptionOrNull() ?: hosterFailure
                    throw ExtensionActionException(
                        failure?.let {
                            friendlyExtensionError(it, "load streams from ${item.name}")
                        } ?: "${item.name} returned no streams for this episode. Tap Retry to try again.",
                        retryable = true,
                        cause = failure,
                    )
                }
            }

            // Resolve lazy videos (blank/"null" URL or not initialized).
            val resolved = collected.map { (hosterName, video) ->
                hosterName to resolveVideoIfNeeded(httpSrc, video)
            }

            var sawTorrent = false
            val links = resolved.mapNotNull { (hosterName, video) ->
                val url = video.videoUrl.trim()
                if (url.isBlank() || url.equals("null", ignoreCase = true)) {
                    return@mapNotNull null
                }
                if (isTorrentUrl(url) || isTorrentUrl(video.internalData)) {
                    sawTorrent = true
                    return@mapNotNull null
                }
                video.toStreamLink(hosterName, source.name, httpSrc)
            }.distinctBy { it.url to it.name }

            if (links.isEmpty()) {
                throw ExtensionActionException(
                    if (sawTorrent) {
                        "${item.name} only returned torrent/magnet streams, which AniSync Plus " +
                            "can't play (no torrent client)."
                    } else {
                        "${item.name} returned no playable streams for this episode. Tap Retry to try again."
                    },
                    retryable = !sawTorrent,
                )
            }

            // Preferred first, then highest resolution; stable for equal keys
            // so hoster/source ordering survives within a quality tier. The
            // source's own sortVideos ordering is already reflected in
            // `preferred`/list order from getVideoList implementations.
            val preferredUrls = resolved
                .filter { (_, video) -> video.preferred }
                .map { (_, video) -> video.videoUrl.trim() }
                .toSet()
            links.sortedWith(
                compareByDescending<ExtensionStreamLink> { it.url in preferredUrls }
                    .thenByDescending { parseResolution(it.quality) ?: 0 },
            )
        }
    }

    private fun buildSourceEpisode(extensionId: String, episodeUrl: String): SEpisode {
        val cached = episodeMemoCache["$extensionId|$episodeUrl"]
        return SEpisode.create().apply {
            url = episodeUrl
            name = ""
            if (cached != null) {
                runCatching { copyFrom(cached) }
                url = episodeUrl
            }
        }
    }

    private suspend fun resolveVideoIfNeeded(httpSrc: AnimeHttpSource?, video: Video): Video {
        val needsResolve = !video.initialized ||
            video.videoUrl.isBlank() ||
            video.videoUrl.equals("null", ignoreCase = true)
        if (!needsResolve || httpSrc == null) return video
        val resolved = runCatching { httpSrc.resolveVideo(video) }.getOrNull()
        if (resolved != null && resolved.videoUrl.isNotBlank() &&
            !resolved.videoUrl.equals("null", ignoreCase = true)
        ) {
            return resolved
        }
        // Legacy lib-16 flow: Video(pageUrl, quality, videoUrl = null) is
        // resolved through getVideoUrl(video) / videoUrlParse.
        val pageUrl = runCatching { video.url }.getOrDefault("")
        if (pageUrl.isNotBlank()) {
            val directUrl = runCatching { httpSrc.getVideoUrl(video) }.getOrNull()
            if (!directUrl.isNullOrBlank() && !directUrl.equals("null", ignoreCase = true)) {
                return video.copy(videoUrl = directUrl)
            }
        }
        return resolved ?: video
    }

    private fun isTorrentUrl(value: String): Boolean {
        val clean = value.trim().lowercase()
        return clean.startsWith("magnet:") ||
            clean.substringBefore('?').endsWith(".torrent")
    }

    private fun parseResolution(text: String): Int? =
        Regex("""(\d{3,4})\s*p""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()

    private fun Video.toStreamLink(
        hosterName: String,
        sourceName: String,
        httpSrc: AnimeHttpSource?,
    ): ExtensionStreamLink {
        val baseUrl = httpSrc?.baseUrl
        val headerMap = LinkedHashMap<String, String>()
        headers?.toList()?.forEach { (name, value) ->
            if (name.isNotBlank() && value.isNotBlank()) headerMap[name] = value
        }
        if (headerMap.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            val sourceUa = httpSrc?.headers?.get("User-Agent")
            headerMap["User-Agent"] = sourceUa?.takeIf { it.isNotBlank() }
                ?: ExtensionMediaItem.DEFAULT_USER_AGENT
        }
        val referer = headerMap.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }
            ?.value
            ?: baseUrl?.takeIf { it.isNotBlank() }?.let { it.trimEnd('/') + "/" }
            ?: ""
        val origin = headerMap.entries.firstOrNull { it.key.equals("Origin", ignoreCase = true) }
            ?.value.orEmpty()
        val userAgent = headerMap.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value ?: ExtensionMediaItem.DEFAULT_USER_AGENT
        val resolutionValue = resolution ?: parseResolution(videoTitle)
        val quality = when {
            resolutionValue != null && resolutionValue > 0 -> "${resolutionValue}p"
            videoTitle.isNotBlank() -> videoTitle
            else -> "Auto"
        }
        val name = hosterName.ifBlank { videoTitle.ifBlank { sourceName } }
        val subtitles = subtitleTracks.mapNotNull { track ->
            val subUrl = resolveExtensionUrl(baseUrl, track.url) ?: return@mapNotNull null
            ExtensionSubtitleTrack(
                url = subUrl,
                label = track.lang.ifBlank { "Subtitle" },
                language = track.lang,
            )
        }
        val audio = audioTracks.mapNotNull { track ->
            val audioUrl = resolveExtensionUrl(baseUrl, track.url) ?: return@mapNotNull null
            ExtensionAudioTrack(
                url = audioUrl,
                label = track.lang.ifBlank { "Audio" },
                headers = headerMap,
            )
        }
        val lowerPath = videoUrl.substringBefore('?').lowercase()
        val kind = when {
            lowerPath.endsWith(".m3u8") || videoUrl.contains(".m3u8", ignoreCase = true) ->
                StreamMediaKind.HLS
            lowerPath.endsWith(".mpd") -> StreamMediaKind.DASH
            lowerPath.endsWith(".mp4") || lowerPath.endsWith(".mkv") ||
                lowerPath.endsWith(".webm") -> StreamMediaKind.PROGRESSIVE
            else -> StreamMediaKind.AUTO
        }
        return ExtensionStreamLink(
            url = videoUrl.trim(),
            name = name,
            quality = quality,
            referer = referer,
            origin = origin,
            userAgent = userAgent,
            headers = headerMap,
            subtitleUrl = subtitles.firstOrNull()?.url,
            subtitles = subtitles,
            audioTracks = audio,
            subtitleCount = subtitles.size,
            streamKind = kind,
        )
    }

    // ---- Covers / preferences / clear data ----

    /** Cover bytes through the source client (cookies/Cloudflare/Referer), like Mihon. */
    suspend fun loadCoverBytes(item: ExtensionItem, coverUrl: String): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val httpSrc = loadSource(item) as? AnimeHttpSource ?: return@runCatching null
                val fullUrl = resolveExtensionUrl(httpSrc.baseUrl, coverUrl)
                    ?: return@runCatching null
                val req = Request.Builder()
                    .url(fullUrl)
                    .headers(httpSrc.headers)
                    .build()
                httpSrc.client.newCall(req).awaitSuccess().use { resp ->
                    resp.body.bytes()
                }
            }.getOrNull()
        }

    suspend fun readPreferences(item: ExtensionItem): List<ExtensionPreferenceItem> {
        val source = runCatching { loadSource(item) }.getOrNull() as? ConfigurableAnimeSource
            ?: return emptyList()
        return apk.readPreferencesFor(
            prefKey = source.preferenceKey(),
            prefs = source.getSourcePreferences(),
            setup = { screen -> source.setupPreferenceScreen(screen) },
        )
    }

    suspend fun updatePreference(item: ExtensionItem, prefKey: String, newValue: Any) {
        val source = runCatching { loadSource(item) }.getOrNull() as? ConfigurableAnimeSource
            ?: return
        apk.updatePreferenceFor(
            prefKey = source.preferenceKey(),
            prefs = source.getSourcePreferences(),
            setup = { screen -> source.setupPreferenceScreen(screen) },
            key = prefKey,
            newValue = newValue,
        )
    }

    fun clearSourceCookiesAndPrefs(item: ExtensionItem, clearPrefs: Boolean = false) {
        apk.clearCookiesForBaseUrl(getBaseUrl(item))
        if (clearPrefs) {
            val source = runCatching { loadSource(item) }.getOrNull() as? ConfigurableAnimeSource
            source?.getSourcePreferences()?.edit()?.clear()?.apply()
        }
    }
}
