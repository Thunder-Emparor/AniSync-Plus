package com.anisync.android.presentation.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anisync.android.data.network.requestSource
import com.anisync.android.domain.AiringEpisode
import com.anisync.android.domain.CalendarRepository
import com.anisync.android.domain.DiscoverRepository
import com.anisync.android.domain.DetailsRepository
import com.anisync.android.domain.DiscoverSection
import com.anisync.android.domain.LibraryEntry
import com.anisync.android.domain.LibraryStatus
import com.anisync.android.domain.Result
import com.anisync.android.domain.map
import com.anisync.android.extension.AppContentMode
import com.anisync.android.extension.AppModeSync
import com.anisync.android.extension.TrackerProvider
import com.anisync.android.simkl.SimklRepository
import com.anisync.android.type.MediaFormat
import com.anisync.android.type.MediaType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject
import com.anisync.android.domain.MainTab
import com.anisync.android.domain.observeTab

@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val discoverRepository: DiscoverRepository,
    private val calendarRepository: CalendarRepository,
    private val detailsRepository: DetailsRepository,
    private val simklRepository: SimklRepository,
    private val trackerHubRepository: com.anisync.android.tracker.TrackerHubRepository,
    private val appSettings: com.anisync.android.data.AppSettings,
    private val tabReselectBus: com.anisync.android.domain.TabReselectBus
) : ViewModel() {

    val titleLanguage = appSettings.titleLanguage

    private val _uiState = MutableStateFlow(
        run {
            val mode = appSettings.contentMode.value
            AppModeSync.onContentModeChanged(mode)
            val tracker = AppModeSync.activeTracker.value
            val type = if (mode == AppContentMode.ANIME || mode == AppContentMode.TV_MOVIE) MediaType.ANIME else MediaType.MANGA
            DiscoverUiState(
                mediaType = type,
                contentMode = mode,
                activeTracker = tracker,
                sectionOrder = visibleSections(type, mode, tracker),
                hiddenSections = hiddenSections(type)
            )
        }
    )
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private data class DiscoverCacheKey(val mode: AppContentMode, val tracker: TrackerProvider)

    /** What each rail was asked for and when, keyed separately per content mode & active tracker. */
    private val railsByMode = mutableMapOf<DiscoverCacheKey, DiscoverRailMemory>()

    /** Each mode+tracker's parked rails, kept so switching via Halo inside their lifetime asks for nothing. */
    private val parked = HashMap<DiscoverCacheKey, DiscoverFeeds>()

    init {
        AppModeSync.onContentModeChanged(_uiState.value.contentMode)
        observeSectionOrder()
        val initialKey = DiscoverCacheKey(_uiState.value.contentMode, _uiState.value.activeTracker)
        loadRails(initialKey, railsFor(initialKey).dueOnOpen(_uiState.value.mediaType, _uiState.value.sectionOrder), keepOnError = true)
        observeTabReselect()
        combine(
            appSettings.contentMode,
            AppModeSync.activeContentMode,
            AppModeSync.activeTracker
        ) { settingsMode, syncedMode, tracker ->
            val effectiveMode = if (tracker.supports(syncedMode)) syncedMode else settingsMode
            effectiveMode to tracker
        }
            .distinctUntilChanged()
            .drop(1)
            .onEach { (mode, tracker) -> onModeOrTrackerChange(mode, tracker) }
            .launchIn(viewModelScope)
        appSettings.discoverMediaType
            .drop(1)
            .onEach { type ->
                val expectedMode = appSettings.contentMode.value
                val expectedTracker = AppModeSync.activeTracker.value
                if (_uiState.value.contentMode != expectedMode || _uiState.value.activeTracker != expectedTracker) {
                    onModeOrTrackerChange(expectedMode, expectedTracker)
                } else if (_uiState.value.mediaType != type) {
                    onMediaTypeChange(type)
                }
            }
            .launchIn(viewModelScope)
    }

    private fun railsFor(key: DiscoverCacheKey): DiscoverRailMemory =
        railsByMode.getOrPut(key) { DiscoverRailMemory() }

    /** The bottom bar's reselect gestures: scroll back to the top, or open the search overlay. */
    private fun observeTabReselect() {
        tabReselectBus.observeTab(
            tab = MainTab.DISCOVER,
            scope = viewModelScope,
            onScrollToTop = { _uiState.update { s -> s.copy(scrollToTopRequest = s.scrollToTopRequest + 1) } },
            onSearch = { _uiState.update { s -> s.copy(searchOverlayRequest = s.searchOverlayRequest + 1) } }
        )
    }

    fun onAction(action: DiscoverAction) {
        when (action) {
            is DiscoverAction.OnMediaTypeChange -> onMediaTypeChange(action.type)
            is DiscoverAction.OnContentModeChange -> onContentModeChange(action.mode)
            is DiscoverAction.Refresh -> refresh()
            is DiscoverAction.ReorderSections -> reorderSections(action.order)
            is DiscoverAction.SetSectionVisible -> setSectionVisible(action.section, action.visible)
            is DiscoverAction.ResetSectionOrder -> resetSectionOrder()
            is DiscoverAction.AddToPlanning -> addToPlanning(action.media)
            is DiscoverAction.RetrySection -> retrySection(action.section)
            is DiscoverAction.RailVisible -> railVisible(action.section)
        }
    }

    private fun onMediaTypeChange(type: MediaType) {
        val targetMode = when {
            type == MediaType.ANIME && _uiState.value.contentMode == AppContentMode.TV_MOVIE -> AppContentMode.TV_MOVIE
            type == MediaType.ANIME -> AppContentMode.ANIME
            _uiState.value.contentMode == AppContentMode.NOVEL -> AppContentMode.NOVEL
            else -> AppContentMode.MANGA
        }
        onModeOrTrackerChange(targetMode, AppModeSync.activeTracker.value)
    }

    private fun onContentModeChange(mode: AppContentMode) {
        onModeOrTrackerChange(mode, AppModeSync.activeTracker.value)
    }

    private fun onModeOrTrackerChange(mode: AppContentMode, tracker: TrackerProvider) {
        val current = _uiState.value
        if (current.contentMode == mode && current.activeTracker == tracker) return
        val type = if (mode == AppContentMode.ANIME || mode == AppContentMode.TV_MOVIE) MediaType.ANIME else MediaType.MANGA
        if (appSettings.contentMode.value != mode) {
            appSettings.setContentMode(mode)
        }
        val oldKey = DiscoverCacheKey(current.contentMode, current.activeTracker)
        val newKey = DiscoverCacheKey(mode, tracker)
        parked[oldKey] = current.feeds
        val newOrder = visibleSections(type, mode, tracker)
        _uiState.update {
            it.copy(
                mediaType = type,
                contentMode = mode,
                activeTracker = tracker,
                feeds = parked.remove(newKey) ?: DiscoverFeeds(),
                sectionOrder = newOrder,
                hiddenSections = hiddenSections(type)
            )
        }
        loadRails(newKey, railsFor(newKey).dueOnOpen(type, newOrder), keepOnError = true)
    }

    private fun refresh() {
        val state = _uiState.value
        val key = DiscoverCacheKey(state.contentMode, state.activeTracker)
        loadRails(
            key,
            railsFor(key).dueOnPull(state.mediaType, state.sectionOrder),
            keepOnError = false,
            isRefresh = true
        )
    }

    /** The list reached a rail nobody has asked for yet, or one whose answer is older than its lifetime. */
    private fun railVisible(section: DiscoverSection) {
        val state = _uiState.value
        val key = DiscoverCacheKey(state.contentMode, state.activeTracker)
        loadRails(key, railsFor(key).dueWhenSeen(state.mediaType, listOf(section)), keepOnError = true)
    }

    private fun loadRails(
        key: DiscoverCacheKey,
        sections: List<DiscoverSection>,
        keepOnError: Boolean,
        isRefresh: Boolean = false
    ) {
        val type = if (key.mode == AppContentMode.ANIME || key.mode == AppContentMode.TV_MOVIE) MediaType.ANIME else MediaType.MANGA
        val memory = railsFor(key)
        val begun = sections.filter { memory.begin(type, it) }
        if (isRefresh) _uiState.update { it.copy(isRefreshing = true) }
        if (begun.isNotEmpty()) {
            publish(key) { feeds -> begun.fold(feeds) { f, section -> f.markLoading(section) } }
        }
        viewModelScope.launch(requestSource("discover.rails")) {
            val startTime = System.currentTimeMillis()
            begun.map { section -> launch { loadRail(key, section, keepOnError, isRefresh) } }.forEach { it.join() }

            if (isRefresh) {
                val elapsed = System.currentTimeMillis() - startTime
                if (elapsed < MIN_REFRESH_SPINNER_MS) delay(MIN_REFRESH_SPINNER_MS - elapsed)
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    private fun publish(key: DiscoverCacheKey, change: (DiscoverFeeds) -> DiscoverFeeds) {
        var showing = false
        _uiState.update { state ->
            showing = state.contentMode == key.mode && state.activeTracker == key.tracker
            if (showing) state.copy(feeds = change(state.feeds)) else state
        }
        if (!showing) parked[key] = change(parked[key] ?: DiscoverFeeds())
    }

    private suspend fun loadRail(
        key: DiscoverCacheKey,
        section: DiscoverSection,
        keepOnError: Boolean,
        isRefresh: Boolean
    ) {
        val mode = key.mode
        val tracker = key.tracker
        val type = if (mode == AppContentMode.ANIME || mode == AppContentMode.TV_MOVIE) MediaType.ANIME else MediaType.MANGA
        if (mode == AppContentMode.TV_MOVIE || tracker == TrackerProvider.SIMKL) {
            val simklRes: Result<List<LibraryEntry>> = when (section) {
                DiscoverSection.TRENDING -> loadSimklTrending(mode)
                DiscoverSection.POPULAR -> loadSimklPopular(mode)
                DiscoverSection.NEWLY_ADDED -> loadSimklRegional(mode)
                else -> Result.Success(emptyList())
            }
            when (section) {
                DiscoverSection.TRENDING -> settle(key, type, section, simklRes, keepOnError, { it.trending }, { f, v -> f.copy(trending = v) })
                DiscoverSection.POPULAR -> settle(key, type, section, simklRes, keepOnError, { it.popular }, { f, v -> f.copy(popular = v) })
                DiscoverSection.NEWLY_ADDED -> settle(key, type, section, simklRes, keepOnError, { it.newlyAdded }, { f, v -> f.copy(newlyAdded = v) })
                else -> Unit
            }
            return
        }

        if (tracker != TrackerProvider.ANILIST) {
            val extRes: Result<List<LibraryEntry>> = trackerHubRepository.fetchCatalog(tracker, section, mode)
            when (section) {
                DiscoverSection.TRENDING -> settle(key, type, section, extRes, keepOnError, { it.trending }, { f, v -> f.copy(trending = v) })
                DiscoverSection.POPULAR -> settle(key, type, section, extRes, keepOnError, { it.popular }, { f, v -> f.copy(popular = v) })
                DiscoverSection.NEWLY_ADDED -> settle(key, type, section, extRes, keepOnError, { it.newlyAdded }, { f, v -> f.copy(newlyAdded = v) })
                else -> Unit
            }
            return
        }

        val format = if (mode == AppContentMode.NOVEL) MediaFormat.NOVEL else null
        when (section) {
            DiscoverSection.TRENDING -> settle(
                key, type, section, discoverRepository.getTrending(type, format), keepOnError,
                { it.trending }, { f, v -> f.copy(trending = v) }
            )
            DiscoverSection.POPULAR -> settle(
                key, type, section, discoverRepository.getPopular(type, format), keepOnError,
                { it.popular }, { f, v -> f.copy(popular = v) }
            )
            DiscoverSection.NOT_YET_RELEASED -> settle(
                key, type, section, discoverRepository.getNotYetReleased(type, format), keepOnError,
                { it.notYetReleased }, { f, v -> f.copy(notYetReleased = v) }
            )
            DiscoverSection.NEWLY_ADDED -> settle(
                key, type, section, discoverRepository.getNewlyAdded(type, format), keepOnError,
                { it.newlyAdded }, { f, v -> f.copy(newlyAdded = v) }
            )
            DiscoverSection.RELEASING_NOW -> settle(
                key, type, section, discoverRepository.getReleasing(type, format), keepOnError,
                { it.releasing }, { f, v -> f.copy(releasing = v) }
            )
            DiscoverSection.AIRING_TODAY -> settle(
                key, type, section, airingToday(isRefresh), keepOnError,
                { it.airingToday }, { f, v -> f.copy(airingToday = v) }
            )
            DiscoverSection.REVIEWS -> settle(
                key, type, section,
                discoverRepository.getRecentReviews(mediaType = type, page = 1, refresh = isRefresh).map { it.reviews },
                keepOnError,
                { it.reviews }, { f, v -> f.copy(reviews = v) }
            )
        }
    }

    private suspend fun loadSimklTrending(mode: AppContentMode): Result<List<LibraryEntry>> = coroutineScope {
        if (mode == AppContentMode.TV_MOVIE) {
            val mv = async { simklRepository.fetchTrendingMovies() }
            val tv = async { simklRepository.fetchTrendingShows() }
            val rMv = mv.await()
            val rTv = tv.await()
            if (rMv is Result.Error && rTv is Result.Error) return@coroutineScope rMv
            val merged = buildList {
                val a = (rMv as? Result.Success)?.data.orEmpty()
                val b = (rTv as? Result.Success)?.data.orEmpty()
                val maxLen = maxOf(a.size, b.size)
                for (i in 0 until maxLen) {
                    if (i < a.size) add(a[i].toLibraryEntry())
                    if (i < b.size) add(b[i].toLibraryEntry())
                }
            }
            Result.Success(merged)
        } else {
            simklRepository.fetchTrendingAnime().map { items -> items.map { it.toLibraryEntry() } }
        }
    }

    private suspend fun loadSimklPopular(mode: AppContentMode): Result<List<LibraryEntry>> = coroutineScope {
        if (mode == AppContentMode.TV_MOVIE) {
            val usShows = async { simklRepository.fetchPopularByCountry(isMovie = false, country = "us") }
            val usMovies = async { simklRepository.fetchPopularByCountry(isMovie = true, country = "us") }
            val a = usShows.await()
            val b = usMovies.await()
            if (a is Result.Error && b is Result.Error) return@coroutineScope a
            val list = ((a as? Result.Success)?.data.orEmpty() + (b as? Result.Success)?.data.orEmpty())
                .map { it.toLibraryEntry() }
            Result.Success(list)
        } else {
            simklRepository.fetchPopularByCountry(isMovie = false, country = "jp")
                .map { items -> items.map { it.toLibraryEntry() } }
        }
    }

    private suspend fun loadSimklRegional(mode: AppContentMode): Result<List<LibraryEntry>> = coroutineScope {
        if (mode == AppContentMode.TV_MOVIE) {
            val kr = async { simklRepository.fetchPopularByCountry(isMovie = false, country = "kr") }
            val uk = async { simklRepository.fetchPopularByCountry(isMovie = false, country = "gb") }
            val a = kr.await()
            val b = uk.await()
            if (a is Result.Error && b is Result.Error) return@coroutineScope a
            val list = ((a as? Result.Success)?.data.orEmpty() + (b as? Result.Success)?.data.orEmpty())
                .map { it.toLibraryEntry() }
            Result.Success(list)
        } else {
            Result.Success(emptyList())
        }
    }

    /** Fold one rail's outcome into its own slot and tell the memory it is done. */
    private fun <T> settle(
        key: DiscoverCacheKey,
        type: MediaType,
        section: DiscoverSection,
        result: Result<List<T>>,
        keepOnError: Boolean,
        read: (DiscoverFeeds) -> SectionFeed<T>,
        write: (DiscoverFeeds, SectionFeed<T>) -> DiscoverFeeds
    ) {
        railsFor(key).end(type, section, succeeded = result is Result.Success)
        publish(key) { feeds -> write(feeds, read(feeds).settled(result, keepOnError)) }
    }

    /**
     * Today's airing schedule, in the device's own day. `airingSchedules` is sorted by TIME, so the
     * list arrives in the order the timeline draws it. Manga has no counterpart, which is why this
     * only runs on the Anime tab. A window shown within the last hour comes from memory unless the
     * viewer pulled.
     */
    private suspend fun airingToday(isRefresh: Boolean): Result<List<AiringEpisode>> {
        val dayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis / 1000
        return calendarRepository.getWeekSchedule(dayStart, dayStart + DAY_SECONDS, refresh = isRefresh)
    }

    /**
     * Add the spotlight title to Planning.
     *
     * No result handling beyond the request itself: the mutation writes through to Room, and the
     * card's own list indicator is fed by [com.anisync.android.presentation.util.LocalLibraryStatuses],
     * so a success shows up as the status chip replacing the button. The card gives the new row its
     * title half, so the save needs no details fetch.
     */
    private fun addToPlanning(media: LibraryEntry) {
        viewModelScope.launch(requestSource("discover.planning")) {
            detailsRepository.updateMediaListEntry(media.mediaId, LibraryStatus.PLANNING, card = media)
        }
    }

    /**
     * Re-run one rail's request.
     *
     * Reloading the whole screen to recover a single failed section would throw away six
     * responses that already arrived, and spend six requests against the rate limit to do it.
     */
    private fun retrySection(section: DiscoverSection) {
        val state = _uiState.value
        if (!section.supports(state.mediaType)) return
        val key = DiscoverCacheKey(state.contentMode, state.activeTracker)
        loadRails(key, listOf(section), keepOnError = false)
    }

    /** Mirror the persisted rail order and hidden set into the state for the active tab. */
    private fun observeSectionOrder() {
        viewModelScope.launch {
            combine(
                appSettings.discoverAnimeSectionOrder,
                appSettings.discoverMangaSectionOrder,
                appSettings.hiddenDiscoverAnimeSections,
                appSettings.hiddenDiscoverMangaSections
            ) { _, _, _, _ -> Unit }.collect {
                _uiState.update { state ->
                    state.copy(
                        sectionOrder = visibleSections(state.mediaType, state.contentMode, state.activeTracker),
                        hiddenSections = hiddenSections(state.mediaType)
                    )
                }
            }
        }
    }

    /** The stored order for [type], hidden rails removed. */
    private fun visibleSections(
        type: MediaType,
        mode: AppContentMode = AppContentMode.ANIME,
        tracker: TrackerProvider = TrackerProvider.ANILIST,
    ): List<DiscoverSection> {
        if (mode == AppContentMode.TV_MOVIE || tracker != TrackerProvider.ANILIST) {
            return listOf(
                DiscoverSection.TRENDING,
                DiscoverSection.POPULAR,
                DiscoverSection.NEWLY_ADDED,
            )
        }
        val hidden = hiddenSections(type)
        return orderedSections(type).filterNot { it in hidden }
    }

    /** The stored order for [type], hidden rails included, which is what the reorder sheet lists. */
    private fun orderedSections(type: MediaType): List<DiscoverSection> = DiscoverSection.resolveOrder(
        type,
        if (type == MediaType.ANIME) appSettings.discoverAnimeSectionOrder.value
        else appSettings.discoverMangaSectionOrder.value
    )

    private fun hiddenSections(type: MediaType): Set<DiscoverSection> =
        (
            if (type == MediaType.ANIME) appSettings.hiddenDiscoverAnimeSections.value
            else appSettings.hiddenDiscoverMangaSections.value
            )
            .mapNotNull(DiscoverSection::fromId)
            .toSet()

    /** Full order for the reorder sheet, hidden rails still in place. */
    fun sectionsForReorder(): List<DiscoverSection> = orderedSections(_uiState.value.mediaType)

    private fun reorderSections(order: List<DiscoverSection>) {
        appSettings.setDiscoverSectionOrder(_uiState.value.mediaType, order.map { it.id })
    }

    private fun setSectionVisible(section: DiscoverSection, visible: Boolean) {
        val type = _uiState.value.mediaType
        val hidden = hiddenSections(type)
        val next = if (visible) hidden - section else hidden + section
        appSettings.setHiddenDiscoverSections(type, next.map { it.id }.toSet())
    }

    private fun resetSectionOrder() {
        val type = _uiState.value.mediaType
        appSettings.setDiscoverSectionOrder(type, emptyList())
        appSettings.setHiddenDiscoverSections(type, emptySet())
    }
}

/** How long the refresh spinner stays up even when the network beats it. */
private const val MIN_REFRESH_SPINNER_MS = 800L

private const val DAY_SECONDS = 24L * 60 * 60
