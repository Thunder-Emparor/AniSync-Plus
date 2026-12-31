package com.anisync.android.data

import com.anisync.android.GetActivityFeedQuery
import com.anisync.android.data.account.AccountStore
import com.anisync.android.data.mapper.toDomain
import com.anisync.android.data.util.safeApiCall
import com.anisync.android.domain.FeedFilter
import com.anisync.android.domain.FeedMediaType
import com.anisync.android.domain.FeedPage
import com.anisync.android.domain.FeedRepository
import com.anisync.android.domain.FeedScope
import com.anisync.android.domain.Result
import com.anisync.android.type.ActivityType
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.Optional
import com.apollographql.cache.normalized.FetchPolicy
import com.apollographql.cache.normalized.doNotStore
import com.apollographql.cache.normalized.fetchPolicy
import javax.inject.Inject

class FeedRepositoryImpl @Inject constructor(
    private val apolloClient: ApolloClient,
    private val appSettings: AppSettings,
    private val accountStore: AccountStore,
) : FeedRepository {

    override suspend fun getFeed(
        page: Int,
        perPage: Int,
        filter: FeedFilter,
        scope: FeedScope,
        mediaType: FeedMediaType
    ): Result<FeedPage> = safeApiCall {
        // Media type is a property of list activity alone, so it narrows the List chip and nothing
        // else: All has to mean both types, or it drops half the updates without saying so.
        val listType = when (mediaType) {
            FeedMediaType.ANIME -> ActivityType.ANIME_LIST
            FeedMediaType.MANGA, FeedMediaType.NOVEL -> ActivityType.MANGA_LIST
        }
        val typeIn = when (filter) {
            FeedFilter.ALL -> listOf(
                ActivityType.TEXT,
                ActivityType.ANIME_LIST,
                ActivityType.MANGA_LIST
            )
            FeedFilter.STATUS -> listOf(ActivityType.TEXT)
            FeedFilter.LIST -> listOf(listType)
        }

        val collected = mutableListOf<com.anisync.android.domain.UserActivity>()
        var fetchPage = page
        var lastHasNext = false
        val maxSubRequests = if (filter == FeedFilter.LIST && mediaType == FeedMediaType.NOVEL) 3 else 1

        for (attempt in 0 until maxSubRequests) {
            val response = apolloClient
                .query(
                    GetActivityFeedQuery(
                        page = fetchPage,
                        perPage = perPage,
                        type_in = Optional.present(typeIn),
                        isFollowing = Optional.present(scope == FeedScope.FOLLOWING),
                        hasRepliesOrTypeText = Optional.present(scope == FeedScope.GLOBAL)
                    )
                )
                .fetchPolicy(FetchPolicy.NetworkOnly)
                .doNotStore(true)
                .execute()

            response.exception?.let { throw it }
            if (response.hasErrors()) {
                throw Exception(response.errors?.firstOrNull()?.message ?: "Failed to load feed")
            }
            val pageData = response.data?.Page ?: throw Exception("Failed to load feed")

            val pageItems = pageData.activities
                ?.filterNotNull()
                ?.filterNot { activity ->
                    activity.onListActivity?.user?.isBlocked == true ||
                        activity.onTextActivity?.user?.isBlocked == true ||
                        activity.onMessageActivity?.messenger?.isBlocked == true ||
                        activity.onMessageActivity?.recipient?.isBlocked == true
                }
                ?.mapNotNull { it.activityFields.toDomain() }
                ?.filterAdultActivities(
                    showAdultContent = appSettings.showAdultContent.value,
                    showOthersAdultActivity = appSettings.othersAdultActivity.value,
                    viewerId = accountStore.activeAccount.value?.id,
                )
                ?.filter { activity ->
                    if (filter != FeedFilter.LIST) true
                    else when (mediaType) {
                        FeedMediaType.NOVEL -> activity.mediaFormat == com.anisync.android.type.MediaFormat.NOVEL
                        FeedMediaType.MANGA -> activity.mediaFormat != com.anisync.android.type.MediaFormat.NOVEL
                        FeedMediaType.ANIME -> true
                    }
                }
                .orEmpty()

            collected.addAll(pageItems)
            lastHasNext = pageData.pageInfo?.hasNextPage == true
            if (!lastHasNext || collected.size >= 6) break
            fetchPage++
        }

        FeedPage(
            items = collected.distinctBy { it.id },
            hasNextPage = lastHasNext,
            currentPage = fetchPage
        )
    }
}
