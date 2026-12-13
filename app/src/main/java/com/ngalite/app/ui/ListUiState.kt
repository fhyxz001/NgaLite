package com.ngalite.app.ui

import com.ngalite.app.data.Topic

sealed interface ListUiState {
    data object Loading : ListUiState
    data class Success(
        val topics: List<Topic>,
        val page: Int = 1,
        val refreshError: String? = null,
        val isRefreshing: Boolean = false,
        val isLoadingMore: Boolean = false,
        val hasMore: Boolean = true,
        val loadMoreError: String? = null,
        val generation: Long = 0L
    ) : ListUiState {
        val canAppend get() = hasMore && !isRefreshing && !isLoadingMore

        fun refreshing() = copy(isRefreshing = true, isLoadingMore = false, refreshError = null, loadMoreError = null)

        fun append(incoming: List<Topic>): Success {
            val ids = topics.mapTo(mutableSetOf()) { it.tid }
            val added = incoming.filter { ids.add(it.tid) }
            return copy(topics = topics + added, page = page + 1, hasMore = added.isNotEmpty(),
                isLoadingMore = false, loadMoreError = null)
        }
    }

    data class Error(val message: String) : ListUiState
    data class LoginRequired(val forumName: String) : ListUiState
}
