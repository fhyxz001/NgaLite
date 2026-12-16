package com.ngalite.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ngalite.app.NgaApp
import com.ngalite.app.data.CookieStore
import com.ngalite.app.data.Forum
import com.ngalite.app.data.ForumRepository
import com.ngalite.app.data.NgaApi
import com.ngalite.app.data.NgaParser
import com.ngalite.app.data.ThreadRecordsStore
import com.ngalite.app.data.Topic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val LOGIN_REQUIRED_FIDS = setOf("-7", "-7955747")

// 合集与主版面共用 fid，无法据此判断权限，交给服务端返回未登录页处理
private fun Forum.requiresLogin(): Boolean = !isSubforum && fid in LOGIN_REQUIRED_FIDS

class ListViewModel : ViewModel() {
    private val _state = MutableStateFlow<ListUiState>(ListUiState.Loading)
    val state: StateFlow<ListUiState> = _state
    private val _currentForum = MutableStateFlow(Forum("", "加载中"))
    val currentForum: StateFlow<Forum> = _currentForum
    private var lastAccessibleForum: Forum? = null
    private var requestedFid: String? = null
    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null
    private val previewSemaphore = Semaphore(4)
    private val previewJobs = mutableMapOf<String, Job>()
    private val previewCache = LinkedHashMap<String, List<String>>()
    private var generation = 0L
    private var forumGeneration = 0L

    fun loadForum(targetId: String) {
        if (targetId == requestedFid && _state.value !is ListUiState.Error) return
        requestedFid = targetId
        _currentForum.value = Forum("", "加载中")
        loadFirstPage(resolveForum = true)
    }

    fun revertFromLoginRequired() {
        val fallback = lastAccessibleForum ?: return
        loadForum(fallback.requestId)
    }

    fun refresh() {
        val id = requestedFid ?: return
        when (val current = _state.value) {
            ListUiState.Loading -> return
            is ListUiState.Error -> loadForum(id)
            is ListUiState.Success -> if (!current.isRefreshing) loadFirstPage(previous = current)
            is ListUiState.LoginRequired -> loadFirstPage()
        }
    }

    private fun loadFirstPage(resolveForum: Boolean = false, previous: ListUiState.Success? = null) {
        generation++
        loadJob?.cancel()
        loadMoreJob?.cancel()
        // 同板块刷新时保留预览任务，未离开屏幕的卡片不会重新触发加载。
        if (previous == null) {
            forumGeneration++
            previewJobs.values.forEach { it.cancel() }
            previewJobs.clear()
        }
        _state.value = previous?.refreshing() ?: ListUiState.Loading
        loadJob = viewModelScope.launch {
            try {
                if (resolveForum) {
                    val forum = withContext(Dispatchers.IO) {
                        ForumRepository.ensureLoadedAsync(NgaApp.instance)
                        ForumRepository.findForum(requestedFid.orEmpty())
                    } ?: error("板块不存在")
                    if (!forum.requiresLogin()) lastAccessibleForum = forum
                    _currentForum.value = forum
                    ThreadRecordsStore.recordForumVisit(forum.requestId)
                }
                val forum = _currentForum.value
                if (forum.requiresLogin() && !CookieStore.isLogin()) {
                    _state.value = ListUiState.LoginRequired(forum.name)
                    return@launch
                }
                val topics = fetchPage(1)
                _state.value = ListUiState.Success(topics, hasMore = topics.isNotEmpty(), generation = generation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                val current = _state.value as? ListUiState.Success
                _state.value = current?.copy(isRefreshing = false, refreshError = e.message ?: "刷新失败")
                    ?: ListUiState.Error(e.message ?: "加载失败")
            }
        }
    }

    private suspend fun fetchPage(page: Int): List<Topic> {
        val forum = _currentForum.value
        val parsed = withContext(Dispatchers.IO) {
            NgaParser.parseTopicList(NgaApi.fetchThreadList(forum.fid, page, forum.stid))
                .distinctBy { it.tid }
        }
        return parsed.map { topic ->
            previewCache[topic.tid]?.let { topic.copy(previewImages = it) } ?: topic
        }
    }

    fun dismissRefreshError() {
        val current = _state.value as? ListUiState.Success ?: return
        _state.value = current.copy(refreshError = null)
    }

    fun loadMore() {
        val current = _state.value as? ListUiState.Success ?: return
        if (!current.canAppend) return
        _state.value = current.copy(isLoadingMore = true, loadMoreError = null)
        loadMoreJob = viewModelScope.launch {
            try {
                val incoming = fetchPage(current.page + 1)
                // 请求期间预览图可能已经更新，合并到最新状态而非请求前的快照。
                val latest = _state.value as? ListUiState.Success ?: return@launch
                _state.value = latest.append(incoming)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                val latest = _state.value as? ListUiState.Success ?: return@launch
                _state.value = latest.copy(isLoadingMore = false, loadMoreError = e.message ?: "加载更多失败")
            }
        }
    }

    fun requestTopicPreview(tid: String) {
        if (previewCache.containsKey(tid)) {
            updateTopicPreview(tid, previewCache.getValue(tid))
            return
        }
        if (previewJobs.containsKey(tid)) return

        val myGeneration = forumGeneration
        previewJobs[tid] = viewModelScope.launch {
            try {
                val images = withContext(Dispatchers.IO) {
                    previewSemaphore.withPermit {
                        NgaParser.parseMainPostImages(NgaApi.fetchThread(tid))
                    }
                }
                if (myGeneration != forumGeneration) return@launch
                previewCache[tid] = images
                while (previewCache.size > 200) {
                    previewCache.remove(previewCache.keys.first())
                }
                updateTopicPreview(tid, images)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 预览失败不应中断帖子浏览。
            } finally {
                if (myGeneration == forumGeneration) previewJobs.remove(tid)
            }
        }
    }

    private fun updateTopicPreview(tid: String, images: List<String>) {
        val current = _state.value as? ListUiState.Success ?: return
        val index = current.topics.indexOfFirst { it.tid == tid }
        if (index < 0 || current.topics[index].previewImages == images) return
        val topics = current.topics.toMutableList()
        topics[index] = topics[index].copy(previewImages = images)
        _state.value = current.copy(topics = topics)
    }
}
