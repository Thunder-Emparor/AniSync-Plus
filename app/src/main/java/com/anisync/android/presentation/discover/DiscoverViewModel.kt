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
import com.anisync.android.type.MediaFormat
import com.anisync.android.type.MediaType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
    private val appSettings: com.anisync.android.data.AppSettings,
    private val tabReselectBus: com.anisync.android.domain.TabReselectBus
) : ViewModel() {

    val titleLanguage = appSettings.titleLanguage

    private val _uiState = MutableStateFlow(
        appSettings.contentMode.value.let { mode ->
            val type = if (mode == AppContentMode.ANIME) MediaType.ANIME else MediaType.MANGA
            DiscoverUiState(
                mediaType = type,
                contentMode = mode,
                sectionOrder = visibleSections(type),
                hiddenSections = hiddenSections(type)
            )
        }
    )
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    /** What each rail was asked for and when, keyed separately for Anime, Manga and Novel. */
    private val railsByMode = AppContentMode.entries.associateWith { DiscoverRailMemory() }

    /** Each mode's parked rails, kept so switching via Halo inside their lifetime asks for nothing. */
    private val parked = HashMap<AppContentMode, DiscoverFeeds>()

    init {
        com.anisync.android.extension.AppModeSync.onContentModeChanged(_uiState.value.contentMode)
        observeSectionOrder()
        val initialMode = _uiState.value.contentMode
        loadRails(initialMode, railsFor(initialMode).dueOnOpen(_uiState.value.mediaType, _uiState.value.sectionOrder), keepOnError = true)
        observeTabReselect()
        appSettings.contentMode
            .drop(1)
            .onEach { mode -> onContentModeChange(mode) }
            .launchIn(viewModelScope)
        appSettings.discoverMediaType
            .drop(1)
            .onEach { type ->
                val expectedMode = appSettings.contentMode.value
                if (_uiState.value.contentMode != expectedMode) {
                    onContentModeChange(expectedMode)
                } else if (_uiState.value.mediaType != type) {
                    onMediaTypeChange(type)
                }
            }
            .launchIn(viewModelScope)
    }

    private fun railsFor(mode: AppContentMode): DiscoverRailMemory =
        railsByMode.getValue(mode)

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
            type == MediaType.ANIME -> AppContentMode.ANIME
            _uiState.value.contentMode == AppContentMode.NOVEL -> AppContentMode.NOVEL
            else -> AppContentMode.MANGA
        }
        onContentModeChange(targetMode)
    }

    private fun onContentModeChange(mode: AppContentMode) {
        val current = _uiState.value
        if (current.contentMode == mode) return
        val type = if (mode == AppContentMode.ANIME) MediaType.ANIME else MediaType.MANGA
        if (appSettings.contentMode.value != mode) {
            appSettings.setContentMode(mode)
        }
        // The tabs do not share a rail set, so the order changes with the tab. The rails do not
        // start over: the tab being left is parked and the other one comes back as it was.
        parked[current.contentMode] = current.feeds
        _uiState.update {
            it.copy(
                mediaType = type,
                contentMode = mode,
                feeds = parked.remove(mode) ?: DiscoverFeeds(),
                sectionOrder = visibleSections(type),
                hiddenSections = hiddenSections(type)
            )
        }
        loadRails(mode, railsFor(mode).dueOnOpen(type, _uiState.value.sectionOrder), keepOnError = true)
    }

    private fun refresh() {
        val state = _uiState.value
        loadRails(
            state.contentMode,
            railsFor(state.contentMode).dueOnPull(state.mediaType, state.sectionOrder),
            keepOnError = false,
            isRefresh = true
        )
    }

    /** The list reached a rail nobody has asked for yet, or one whose answer is older than its lifetime. */
    private fun railVisible(section: DiscoverSection) {
        val state = _uiState.value
        loadRails(state.contentMode, railsFor(state.contentMode).dueWhenSeen(state.mediaType, listOf(section)), keepOnError = true)
    }

    /**
     * Asks for [sections] and lets each land on its own.
     *
     * The old version awaited all five media requests and, if any one of them failed, replaced the
     * whole screen with a single error. Each rail now writes only its own slice of the state, so a
     * failed request costs that rail and nothing else. Only the rails the viewer can see are asked
     * for, which is what [DiscoverRailMemory] decides: the airing timeline is anime only,
     * Releasing now is manga only, and a hidden rail never costs a request.
     *
     * [keepOnError] is for asks the viewer did not make. A rail that already shows something keeps
     * it when such an ask fails, while a pull or a Retry replaces it with the error.
     */
    private fun loadRails(
        mode: AppContentMode,
        sections: List<DiscoverSection>,
        keepOnError: Boolean,
        isRefresh: Boolean = false
    ) {
        val type = if (mode == AppContentMode.ANIME) MediaType.ANIME else MediaType.MANGA
        val memory = railsFor(mode)
        val begun = sections.filter { memory.begin(type, it) }
        if (isRefresh) _uiState.update { it.copy(isRefreshing = true) }
        if (begun.isNotEmpty()) {
            publish(mode) { feeds -> begun.fold(feeds) { f, section -> f.markLoading(section) } }
        }
        viewModelScope.launch(requestSource("discover.rails")) {
            val startTime = System.currentTimeMillis()
            begun.map { section -> launch { loadRail(mode, section, keepOnError, isRefresh) } }.forEach { it.join() }

            if (isRefresh) {
                // The pull-to-refresh spinner reads as a glitch if it vanishes instantly.
                val elapsed = System.currentTimeMillis() - startTime
                if (elapsed < MIN_REFRESH_SPINNER_MS) delay(MIN_REFRESH_SPINNER_MS - elapsed)
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    /**
     * Writes a change to [mode]'s rails. A tab switch mid-flight must not write the old tab's rail
     * over the new one, so an answer for the tab that is not showing lands in its parked rails.
     */
    private fun publish(mode: AppContentMode, change: (DiscoverFeeds) -> DiscoverFeeds) {
        var showing = false
        _uiState.update { state ->
            showing = state.contentMode == mode
            if (showing) state.copy(feeds = change(state.feeds)) else state
        }
        if (!showing) parked[mode] = change(parked[mode] ?: DiscoverFeeds())
    }

    private suspend fun loadRail(
        mode: AppContentMode,
        section: DiscoverSection,
        keepOnError: Boolean,
        isRefresh: Boolean
    ) {
        val type = if (mode == AppContentMode.ANIME) MediaType.ANIME else MediaType.MANGA
        val format = if (mode == AppContentMode.NOVEL) MediaFormat.NOVEL else null
        when (section) {
            DiscoverSection.TRENDING -> settle(
                mode, type, section, discoverRepository.getTrending(type, format), keepOnError,
                { it.trending }, { f, v -> f.copy(trending = v) }
            )
            DiscoverSection.POPULAR -> settle(
                mode, type, section, discoverRepository.getPopular(type, format), keepOnError,
                { it.popular }, { f, v -> f.copy(popular = v) }
            )
            DiscoverSection.NOT_YET_RELEASED -> settle(
                mode, type, section, discoverRepository.getNotYetReleased(type, format), keepOnError,
                { it.notYetReleased }, { f, v -> f.copy(notYetReleased = v) }
            )
            DiscoverSection.NEWLY_ADDED -> settle(
                mode, type, section, discoverRepository.getNewlyAdded(type, format), keepOnError,
                { it.newlyAdded }, { f, v -> f.copy(newlyAdded = v) }
            )
            DiscoverSection.RELEASING_NOW -> settle(
                mode, type, section, discoverRepository.getReleasing(type, format), keepOnError,
                { it.releasing }, { f, v -> f.copy(releasing = v) }
            )
            DiscoverSection.AIRING_TODAY -> settle(
                mode, type, section, airingToday(isRefresh), keepOnError,
                { it.airingToday }, { f, v -> f.copy(airingToday = v) }
            )
            DiscoverSection.REVIEWS -> settle(
                mode, type, section,
                discoverRepository.getRecentReviews(mediaType = type, page = 1, refresh = isRefresh).map { it.reviews },
                keepOnError,
                { it.reviews }, { f, v -> f.copy(reviews = v) }
            )
        }
    }

    /** Fold one rail's outcome into its own slot and tell the memory it is done. */
    private fun <T> settle(
        mode: AppContentMode,
        type: MediaType,
        section: DiscoverSection,
        result: Result<List<T>>,
        keepOnError: Boolean,
        read: (DiscoverFeeds) -> SectionFeed<T>,
        write: (DiscoverFeeds, SectionFeed<T>) -> DiscoverFeeds
    ) {
        railsFor(mode).end(type, section, succeeded = result is Result.Success)
        publish(mode) { feeds -> write(feeds, read(feeds).settled(result, keepOnError)) }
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
        loadRails(state.contentMode, listOf(section), keepOnError = false)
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
                        sectionOrder = visibleSections(state.mediaType),
                        hiddenSections = hiddenSections(state.mediaType)
                    )
                }
            }
        }
    }

    /** The stored order for [type], hidden rails removed. */
    private fun visibleSections(type: MediaType): List<DiscoverSection> {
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
