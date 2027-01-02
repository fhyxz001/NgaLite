package com.ngalite.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ngalite.app.data.FavoriteStore
import com.ngalite.app.data.Forum
import com.ngalite.app.data.ForumCategory
import com.ngalite.app.data.ForumRepository
import com.ngalite.app.data.ThreadRecordsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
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
        val searchResults: List<Forum> = emptyList(),
        val isRefreshing: Boolean = false
    ) : CommunityUiState {
        val selectedCategory: ForumCategory
            get() = categories.firstOrNull { it.name == selectedCategoryName } ?: categories.first()
    }

    data class Error(val message: String) : CommunityUiState
}

class CommunityViewModel : ViewModel() {

    private val _state = MutableStateFlow<CommunityUiState>(CommunityUiState.Loading)
    val state: StateFlow<CommunityUiState> = _state

    /** 一次性提示：带缓冲区避免切换页面时 emit 挂起丢失或延后弹出 */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val selectedCategoryName = MutableStateFlow("我的收藏")
    private val searchQuery = MutableStateFlow("")
    private val isRefreshing = MutableStateFlow(false)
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

    /** 下拉手动强制刷新：同时同步最新板块分类与云端收藏列表 */
    fun manualRefresh(context: Context) {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            try {
                val appContext = context.applicationContext
                withContext(Dispatchers.IO) {
                    ForumRepository.refresh(appContext, force = true)
                }
                FavoriteStore.refresh(force = true)?.let { error ->
                    _messages.tryEmit("收藏同步失败：$error")
                }
            } finally {
                isRefreshing.value = false
            }
        }
    }

    /** 后台按间隔静默刷新板块列表，失败时保留本地数据。 */
    private fun refreshRemote(context: Context) {
        val appContext = context.applicationContext
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ForumRepository.refresh(appContext)
            }
        }
    }

    private fun observeState() {
        viewModelScope.launch {
            val favoriteState = combine(FavoriteStore.favorites, FavoriteStore.favoriteForums) { ids, forums ->
                ids to forums
            }
            val filterAndRefresh = combine(selectedCategoryName, searchQuery, isRefreshing) { selected, query, refreshing ->
                Triple(selected, query, refreshing)
            }
            combine(
                ForumRepository.categoriesFlow,
                favoriteState,
                ThreadRecordsStore.recentForumFids,
                filterAndRefresh
            ) { categories, favorites, recentIds, (selectedName, query, refreshing) ->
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
                    // 同时检索分类板块与用户收藏中的分类外板块
                    (categories.flatMap { it.forums } + favForums)
                        .distinctBy { it.requestId }
                        .filter {
                            it.name.contains(q, ignoreCase = true) ||
                                it.description.contains(q, ignoreCase = true) ||
                                it.requestId == q ||
                                it.fid == q
                        }
                }
                CommunityUiState.Success(
                    categories = displayCategories,
                    selectedCategoryName = validSelectedName,
                    favoriteFids = favFids,
                    recentForums = recent,
                    query = query,
                    searchResults = results,
                    isRefreshing = refreshing
                )
            }.collect { newState ->
                _state.value = newState
            }
        }
    }

    /** 登录会话变化或进入社区页时按间隔同步云端收藏，避免频繁切页重复请求。 */
    suspend fun observeFavorites() {
        FavoriteStore.session.collectLatest {
            FavoriteStore.refresh(force = false)?.let { error ->
                _messages.tryEmit("收藏同步失败：$error")
            }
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
            if (error != null) _messages.tryEmit("收藏同步失败：$error")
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
        val byId = categories.asSequence().flatMap { it.forums.asSequence() }.associateBy { it.requestId }
        val ordered = LinkedHashMap<String, Forum>()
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
