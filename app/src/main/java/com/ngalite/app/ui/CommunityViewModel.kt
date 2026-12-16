package com.ngalite.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ngalite.app.data.CookieStore
import com.ngalite.app.data.FavoriteStore
import com.ngalite.app.data.Forum
import com.ngalite.app.data.ForumCategory
import com.ngalite.app.data.ForumRepository
import com.ngalite.app.data.NgaApi
import com.ngalite.app.data.ThreadRecordsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface CommunityUiState {
    data object Loading : CommunityUiState
    data class Success(
        val categories: List<ForumCategory>,
        val selectedCategoryName: String,
        val favoriteFids: Set<String>,
        val recentForums: List<Forum>,
        val query: String = "",
        val searchResults: List<Forum> = emptyList()
    ) : CommunityUiState {
        val selectedCategory: ForumCategory
            get() = categories.firstOrNull { it.name == selectedCategoryName } ?: categories.first()
    }

    data class Error(val message: String) : CommunityUiState
}

class CommunityViewModel : ViewModel() {

    private val _state = MutableStateFlow<CommunityUiState>(CommunityUiState.Loading)
    val state: StateFlow<CommunityUiState> = _state

    /** 一次性提示：收藏同步失败等 */
    private val _messages = MutableSharedFlow<String>()
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val selectedCategoryName = MutableStateFlow("我的收藏")
    private val searchQuery = MutableStateFlow("")
    private var isInitialized = false

    /** 防抖时间戳，避免快速连续点击收藏。 */
    private var lastToggleTime = 0L
    private val toggleDebounceMs = 250L

    fun load(context: Context) {
        if (isInitialized && _state.value is CommunityUiState.Success) {
            refreshRemote(context)
            return
        }
        viewModelScope.launch {
            _state.value = CommunityUiState.Loading
            try {
                withContext(Dispatchers.IO) {
                    ForumRepository.ensureLoadedAsync(context)
                }
                if (!ForumRepository.isLoaded) {
                    _state.value = CommunityUiState.Error("板块数据加载失败")
                    return@launch
                }
                if (!isInitialized) {
                    isInitialized = true
                    observeState()
                }
                refreshRemote(context)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _state.value = CommunityUiState.Error(t.message ?: "加载失败")
            }
        }
    }

    /** 后台刷新板块列表与账号收藏，失败时保留本地数据。 */
    private fun refreshRemote(context: Context) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ForumRepository.refresh(context)
            }
        }
        syncRemoteFavorites()
    }

    private fun observeState() {
        viewModelScope.launch {
            val favoriteState = combine(FavoriteStore.favorites, FavoriteStore.favoriteForums) { ids, forums ->
                ids to forums
            }
            combine(
                ForumRepository.categoriesFlow,
                favoriteState,
                ThreadRecordsStore.recentForumFids,
                selectedCategoryName,
                searchQuery
            ) { categories, favorites, recentIds, selectedName, query ->
                val (favFids, favForums) = favorites
                val displayCategories = buildDisplayCategories(categories, favFids, favForums)
                val validSelectedName = if (displayCategories.any { it.name == selectedName }) {
                    selectedName
                } else {
                    displayCategories.first().name
                }
                val recent = recentIds.mapNotNull { ForumRepository.findForum(it) }
                val results = if (query.isBlank()) {
                    emptyList()
                } else {
                    val q = query.trim()
                    ForumRepository.allForums.filter {
                        it.name.contains(q, ignoreCase = true) ||
                            it.description.contains(q, ignoreCase = true) ||
                            it.requestId == q ||
                            it.fid == q
                    }.distinctBy { it.requestId }
                }
                CommunityUiState.Success(
                    categories = displayCategories,
                    selectedCategoryName = validSelectedName,
                    favoriteFids = favFids,
                    recentForums = recent,
                    query = query,
                    searchResults = results
                )
            }.collect { newState ->
                _state.value = newState
            }
        }
    }

    /** 登录时用 NGA 收藏覆盖本地集合。 */
    private fun syncRemoteFavorites() {
        if (!CookieStore.isLogin()) return
        viewModelScope.launch {
            val favorites = withContext(Dispatchers.IO) {
                runCatching { NgaApi.fetchFavoriteForums() }.getOrNull()
            } ?: return@launch
            FavoriteStore.setAllForums(favorites)
        }
    }

    fun selectCategory(category: ForumCategory) {
        selectedCategoryName.value = category.name
    }

    fun updateQuery(query: String) {
        searchQuery.value = query
    }

    /** 切换收藏：本地立即生效，登录状态下同步到 NGA，失败时回滚并提示。 */
    fun toggleFavorite(forum: Forum) {
        val now = System.currentTimeMillis()
        if (now - lastToggleTime < toggleDebounceMs) return
        lastToggleTime = now
        viewModelScope.launch {
            val error = FavoriteStore.toggleSynced(forum)
            if (error != null) _messages.emit("收藏同步失败：$error")
        }
    }

    /** 构建展示用分类列表：第一项为「我的收藏」，其后为 NGA 分类。 */
    private fun buildDisplayCategories(
        categories: List<ForumCategory>,
        favoriteFids: Set<String>,
        favoriteMeta: List<Forum>
    ): List<ForumCategory> {
        if (favoriteFids.isEmpty()) {
            return listOf(ForumCategory("我的收藏", emptyList())) + categories
        }
        val byId = ForumRepository.allForums.associateBy { it.requestId }
        val ordered = LinkedHashMap<String, Forum>()
        // 按 NGA 收藏顺序，优先使用分类里最新的板块信息，分类里没有的用收藏元数据兜底
        favoriteMeta.forEach { forum ->
            if (forum.requestId in favoriteFids) {
                ordered[forum.requestId] = byId[forum.requestId] ?: forum
            }
        }
        favoriteFids.forEach { id ->
            if (id !in ordered) byId[id]?.let { ordered[id] = it }
        }
        return listOf(ForumCategory("我的收藏", ordered.values.toList())) + categories
    }
}
