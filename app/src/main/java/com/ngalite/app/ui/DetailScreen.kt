package com.ngalite.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Size
import com.ngalite.app.NgaApp
import com.ngalite.app.data.BaseConfig
import com.ngalite.app.data.ContentNode
import com.ngalite.app.data.CookieStore
import com.ngalite.app.data.ExportManager
import com.ngalite.app.data.NgaApi
import com.ngalite.app.data.NgaParser
import com.ngalite.app.data.Post
import com.ngalite.app.data.ThreadRecordsStore
import com.ngalite.app.data.UserBrief
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val NGA_THREAD_LINK_REGEX = Regex(
    """^https?://[^/]*(?:nga\.cn|ngabbs\.com|178\.com)/read\.php\?[^#]*\btid=(\d+)""",
    RegexOption.IGNORE_CASE
)

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data class Success(
        val title: String,
        val forumName: String,
        val originalPost: Post?,
        val comments: List<Post>,
        val opUid: String = "",
        val onlyOwner: Boolean = false,
        val currentPage: Int = 1,
        val totalPages: Int = 0,
        val totalReplies: Int = -1,
        val hasMore: Boolean = false,
        val isPageLoading: Boolean = false,
        val isRefreshing: Boolean = false
    ) : DetailUiState

    data class LoginRequired(val message: String) : DetailUiState
    data class Error(val message: String) : DetailUiState
}

private val emojiExistsCache: Map<String, Boolean> by lazy {
    val result = mutableMapOf<String, Boolean>()
    val ctx = NgaApp.instance
    for (folder in listOf("ac", "a2", "ng", "pst", "dt", "pg")) {
        try {
            val files = ctx.assets.list(folder) ?: continue
            files.filter { it.endsWith(".webp") }.forEach { file ->
                result["$folder/${file.removeSuffix(".webp")}"] = true
            }
        } catch (_: Exception) { }
    }
    result
}

class DetailViewModel : ViewModel() {
    private val _state = MutableStateFlow<DetailUiState>(DetailUiState.Loading)
    val state: StateFlow<DetailUiState> = _state

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _exportSuccess = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val exportSuccess: SharedFlow<Unit> = _exportSuccess.asSharedFlow()

    private var currentTid: String = ""
    private var currentForumName: String = ""
    private var currentPage = 1
    private var opUid: String = ""
    private var onlyOwnerMode: Boolean = false
    private var firstPostSignature = ""
    private var loadGeneration = 0L
    private var loadJob: kotlinx.coroutines.Job? = null
    private var nameJob: kotlinx.coroutines.Job? = null
    private val nameSemaphore = Semaphore(4)

    fun load(tid: String, forumName: String = "", initialPage: Int = 1) {
        if (tid == currentTid && _state.value is DetailUiState.Success) return
        currentTid = tid
        currentForumName = forumName
        currentPage = initialPage.coerceAtLeast(1)
        opUid = ""
        onlyOwnerMode = false
        firstPostSignature = ""
        loadPage(currentPage, isRefresh = false)
    }

    fun retry() = loadPage(currentPage, isRefresh = false)

    fun refresh() = loadPage(currentPage, isRefresh = true)

    /** 切换服务端「只看楼主」：使用 NGA 原生 authorid 参数，翻页无需空翻。 */
    fun toggleOnlyOwner() {
        val s = _state.value as? DetailUiState.Success ?: return
        if (s.isPageLoading) return
        if (onlyOwnerMode) {
            onlyOwnerMode = false
            loadPage(1, isRefresh = false, ownerOverride = false)
            return
        }
        if (opUid.isNotBlank()) {
            onlyOwnerMode = true
            loadPage(1, isRefresh = false, ownerOverride = true)
            return
        }
        // 从第 2+ 页直接进入时先补拉第 1 页提取楼主 UID
        viewModelScope.launch {
            _state.value = s.copy(isPageLoading = true)
            val resolvedUid = withContext(Dispatchers.IO) {
                runCatching {
                    val html = NgaApi.fetchThread(currentTid, page = 1, useCache = true)
                    NgaParser.parseDetail(html).posts.firstOrNull()?.uid.orEmpty()
                }.getOrDefault("")
            }
            if (resolvedUid.isBlank()) {
                val latest = _state.value as? DetailUiState.Success ?: return@launch
                _state.value = latest.copy(isPageLoading = false)
                _messages.tryEmit("匿名帖或无法识别楼主，暂不支持只看楼主")
                return@launch
            }
            opUid = resolvedUid
            onlyOwnerMode = true
            loadPage(1, isRefresh = false, ownerOverride = true)
        }
    }

    fun loadNextPage() {
        val s = _state.value as? DetailUiState.Success ?: return
        if (!s.hasMore || s.isPageLoading) return
        loadPage(currentPage + 1, isRefresh = false)
    }

    fun loadPrevPage() {
        val s = _state.value as? DetailUiState.Success ?: return
        if (currentPage <= 1 || s.isPageLoading) return
        loadPage(currentPage - 1, isRefresh = false)
    }

    fun jumpToPage(page: Int) {
        val s = _state.value as? DetailUiState.Success ?: return
        val maxPage = if (s.totalPages > 0) s.totalPages else Int.MAX_VALUE
        val target = page.coerceIn(1, maxPage)
        if (s.isPageLoading || target == currentPage) return
        loadPage(target, isRefresh = false)
    }

    private fun loadPage(
        requestedPage: Int,
        isRefresh: Boolean,
        ownerOverride: Boolean? = null
    ) {
        val safePage = requestedPage.coerceAtLeast(1)
        val targetOnlyOwner = ownerOverride ?: onlyOwnerMode
        val myGen = ++loadGeneration
        loadJob?.cancel()
        val prevSuccess = _state.value as? DetailUiState.Success
        val prevSignature = firstPostSignature
        val prevPage = currentPage
        val prevOnlyOwner = prevSuccess?.onlyOwner ?: false

        loadJob = viewModelScope.launch {
            _state.value = when {
                prevSuccess != null && isRefresh -> prevSuccess.copy(isRefreshing = true)
                prevSuccess != null -> prevSuccess.copy(isPageLoading = true)
                else -> DetailUiState.Loading
            }
            try {
                val authorFilter = if (targetOnlyOwner && opUid.isNotBlank()) opUid else null
                val useCache = !isRefresh && safePage == 1 && authorFilter == null
                val html = withContext(Dispatchers.IO) {
                    NgaApi.fetchThread(
                        tid = currentTid,
                        page = safePage,
                        authorId = authorFilter,
                        useCache = useCache
                    )
                }
                if (myGen != loadGeneration) return@launch
                val result = withContext(Dispatchers.Default) { NgaParser.parseDetail(html) }
                if (myGen != loadGeneration) return@launch

                if (result.posts.isEmpty()) {
                    val pageError = withContext(Dispatchers.Default) { NgaParser.parsePageError(html) }
                    if (pageError?.requiresLogin == true && !CookieStore.isLogin()) {
                        if (prevSuccess != null) {
                            onlyOwnerMode = prevOnlyOwner
                            _state.value = prevSuccess.copy(isPageLoading = false, isRefreshing = false)
                            _messages.tryEmit(pageError.message)
                        } else {
                            _state.value = DetailUiState.LoginRequired(pageError.message)
                        }
                        return@launch
                    }
                    if (!isRefresh && targetOnlyOwner == prevOnlyOwner && safePage > prevPage && prevSuccess != null) {
                        _state.value = prevSuccess.copy(
                            hasMore = false,
                            isPageLoading = false,
                            isRefreshing = false,
                            totalPages = maxOf(prevSuccess.totalPages, prevPage)
                        )
                        _messages.tryEmit("已是最后一页")
                        return@launch
                    }
                    val errMsg = pageError?.message ?: "未能解析帖子内容，请稍后重试"
                    if (prevSuccess != null) {
                        onlyOwnerMode = prevOnlyOwner
                        _state.value = prevSuccess.copy(isPageLoading = false, isRefreshing = false)
                        _messages.tryEmit(errMsg)
                    } else {
                        _state.value = DetailUiState.Error(errMsg)
                    }
                    return@launch
                }

                // 仅在同过滤模式下向后翻页且签名重复/实际页未前进时判定已到末页
                val actualPage = if (result.actualPage > 0) result.actualPage else safePage
                if (!isRefresh &&
                    targetOnlyOwner == prevOnlyOwner &&
                    safePage > prevPage &&
                    prevSuccess != null &&
                    (signatureOf(result.posts) == prevSignature || (result.actualPage > 0 && result.actualPage <= prevPage))
                ) {
                    _state.value = prevSuccess.copy(
                        hasMore = false,
                        isPageLoading = false,
                        isRefreshing = false,
                        totalPages = maxOf(prevSuccess.totalPages, prevPage)
                    )
                    _messages.tryEmit("已是最后一页")
                    return@launch
                }

                currentPage = actualPage
                onlyOwnerMode = targetOnlyOwner
                firstPostSignature = signatureOf(result.posts)

                val firstPost = result.posts.firstOrNull()
                val isMainPostPresent = actualPage == 1 && firstPost != null &&
                    (firstPost.floor == "#0" || firstPost.floor == "0" || !targetOnlyOwner)
                val originalPost = if (isMainPostPresent) firstPost else null
                if (originalPost != null && originalPost.uid.isNotBlank()) {
                    opUid = originalPost.uid
                }
                val comments = if (isMainPostPresent) result.posts.drop(1) else result.posts
                val totalPages = result.totalPages
                val totalReplies = if (result.totalPosts > 0) {
                    (result.totalPosts - 1).coerceAtLeast(0)
                } else {
                    prevSuccess?.totalReplies ?: -1
                }
                val hasMore = when {
                    totalPages > 0 -> actualPage < totalPages
                    result.hasNextLink -> true
                    else -> result.posts.size >= PAGE_SIZE
                }

                _state.value = DetailUiState.Success(
                    title = result.title,
                    forumName = currentForumName,
                    originalPost = originalPost,
                    comments = comments,
                    opUid = opUid,
                    onlyOwner = targetOnlyOwner,
                    currentPage = actualPage,
                    totalPages = totalPages,
                    totalReplies = totalReplies,
                    hasMore = hasMore,
                    isPageLoading = false,
                    isRefreshing = false
                )

                val firstAuthor = (originalPost ?: result.posts.firstOrNull())?.author.orEmpty()
                ThreadRecordsStore.recordVisit(
                    tid = currentTid,
                    title = result.title,
                    forumName = currentForumName,
                    author = firstAuthor,
                    page = actualPage
                )

                resolveAuthorInfo(myGen)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: NgaApi.HttpStatusException) {
                if (myGen != loadGeneration) return@launch
                val pageError = NgaParser.parsePageError(e.body)
                if ((e.code == 403 || pageError?.requiresLogin == true) && !CookieStore.isLogin() && prevSuccess == null) {
                    _state.value = DetailUiState.LoginRequired(pageError?.message ?: "访问该帖子需要登录 NGA 账号")
                    return@launch
                }
                val msg = pageError?.message ?: "HTTP ${e.code}"
                if (prevSuccess != null) {
                    onlyOwnerMode = prevOnlyOwner
                    _state.value = prevSuccess.copy(isPageLoading = false, isRefreshing = false)
                    _messages.tryEmit(if (isRefresh) "刷新失败：$msg" else "翻页失败：$msg")
                } else {
                    _state.value = DetailUiState.Error(msg)
                }
            } catch (t: Throwable) {
                if (myGen != loadGeneration) return@launch
                val msg = t.message ?: "网络异常"
                if (prevSuccess != null) {
                    // 保留已加载正文，不因翻页或刷新失败清空整页
                    onlyOwnerMode = prevOnlyOwner
                    _state.value = prevSuccess.copy(isPageLoading = false, isRefreshing = false)
                    _messages.tryEmit(if (isRefresh) "刷新失败：$msg" else "翻页失败：$msg")
                } else {
                    _state.value = DetailUiState.Error(msg)
                }
            }
        }
    }

    private fun resolveAuthorInfo(generation: Long) {
        val snapshot = _state.value as? DetailUiState.Success ?: return
        val uids = (listOfNotNull(snapshot.originalPost) + snapshot.comments)
            .filter { it.uid.isNotBlank() && (it.author.isBlank() || it.avatarUrl.isBlank()) }
            .map { it.uid }
            .distinct()
        if (uids.isEmpty()) return

        nameJob?.cancel()
        nameJob = viewModelScope.launch {
            val resolved: Map<String, UserBrief> = withContext(Dispatchers.IO) {
                uids.map { uid ->
                    async {
                        nameSemaphore.withPermit {
                            uid to runCatching { NgaApi.fetchUserBrief(uid) }.getOrNull()
                        }
                    }
                }.awaitAll()
                    .mapNotNull { (uid, brief) -> brief?.let { uid to it } }
                    .toMap()
            }
            if (resolved.isEmpty() || generation != loadGeneration) return@launch
            val current = _state.value as? DetailUiState.Success ?: return@launch
            fun withInfo(post: Post): Post {
                val brief = resolved[post.uid] ?: return post
                var updated = post
                if (updated.author.isBlank() && brief.name.isNotBlank()) {
                    updated = updated.copy(author = brief.name)
                }
                if (updated.avatarUrl.isBlank() && brief.avatar.isNotBlank()) {
                    val url = NgaParser.avatarUrl(brief.avatar, post.uid)
                    if (url.isNotBlank()) updated = updated.copy(avatarUrl = url)
                }
                return updated
            }
            val updatedOp = current.originalPost?.let { withInfo(it) }
            _state.value = current.copy(
                originalPost = updatedOp,
                comments = current.comments.map { withInfo(it) }
            )
            if (updatedOp != null && updatedOp.author.isNotBlank()) {
                ThreadRecordsStore.recordVisit(
                    tid = currentTid,
                    title = current.title,
                    forumName = current.forumName,
                    author = updatedOp.author,
                    page = current.currentPage
                )
            }
        }
    }

    private fun signatureOf(posts: List<Post>): String {
        val p = posts.firstOrNull() ?: return ""
        return "${p.floor}|${p.author}|${p.date}"
    }

    companion object {
        private const val PAGE_SIZE = 20
        private const val IMAGE_MAX_COMMENTS = 10
    }

    private fun postUrl(): String =
        if (currentTid.isBlank()) "" else "${BaseConfig.baseUrl}/read.php?tid=$currentTid"

    private fun exportContent(maxComments: Int = Int.MAX_VALUE): ExportManager.ExportContent? =
        (state.value as? DetailUiState.Success)?.let { success ->
            ExportManager.ExportContent(
                title = success.title,
                originalPost = success.originalPost,
                replies = success.comments.take(maxComments),
                url = postUrl(),
                page = success.currentPage,
                totalReplies = if (success.totalReplies >= 0) success.totalReplies else success.comments.size,
            )
        }

    fun exportPlainText(context: Context): String? {
        val content = exportContent() ?: return null
        val text = ExportManager.convertToPlainText(content)
        val clipboard = context.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("NGA帖子", text))
        return text
    }

    /** 使用 applicationContext 执行导出，避免配置变更/退出页面泄漏 Activity */
    fun exportImage(context: Context) {
        if (_isExporting.value) return
        val content = exportContent(maxComments = IMAGE_MAX_COMMENTS)
        if (content == null) {
            _messages.tryEmit("内容未加载完成")
            return
        }
        val appContext = context.applicationContext
        _isExporting.value = true
        viewModelScope.launch {
            try {
                val cookie = CookieStore.get()
                val html = withContext(Dispatchers.IO) {
                    ExportManager.buildExportHtml(appContext, content, forImage = true)
                }
                val inlined = ExportManager.inlineImagesInHtml(html, cookie)
                val bitmap = ExportManager.renderHtmlToBitmap(appContext, inlined)
                try {
                    val name = ExportManager.buildFileName(content.title, "jpg")
                    val location = withContext(Dispatchers.IO) {
                        ExportManager.saveBitmapToGallery(appContext, name, bitmap)
                    }
                    _messages.tryEmit("图片已保存到相册 $location")
                    _exportSuccess.tryEmit(Unit)
                } finally {
                    bitmap.recycle()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _messages.tryEmit("图片导出失败: ${e.message}")
            } finally {
                _isExporting.value = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    tid: String,
    forumName: String,
    initialPage: Int = 1,
    onBack: () -> Unit,
    onOpenThread: (tid: String) -> Unit = {},
    onLoginWebClick: (() -> Unit)? = null,
    vm: DetailViewModel = viewModel()
) {
    LaunchedEffect(tid, forumName, initialPage) { vm.load(tid, forumName, initialPage) }
    val state by vm.state.collectAsState()
    val isExporting by vm.isExporting.collectAsState()
    val bookmarks by ThreadRecordsStore.bookmarks.collectAsState()
    val isLoggedIn by CookieStore.isLoggedIn.collectAsState()
    val isBookmarked = remember(bookmarks, tid) { bookmarks.any { it.tid == tid } }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val successState = state as? DetailUiState.Success

    // 仅在页码或「只看楼主」真正切换时滚回顶部，旋转屏幕/深浅色重建时保留阅读位置
    var lastScrolledKey by rememberSaveable(tid) { mutableStateOf("") }
    val scrollKey = successState?.let { "${it.currentPage}_${it.onlyOwner}" }.orEmpty()
    LaunchedEffect(scrollKey) {
        if (scrollKey.isNotEmpty() && scrollKey != lastScrolledKey) {
            if (lastScrolledKey.isNotEmpty()) {
                listState.scrollToItem(0)
            }
            lastScrolledKey = scrollKey
        }
    }

    LaunchedEffect(isLoggedIn, state) {
        if (isLoggedIn && state is DetailUiState.LoginRequired) {
            vm.retry()
        }
    }

    LaunchedEffect(vm) {
        vm.messages.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    var showExportSheet by remember { mutableStateOf(false) }
    var fullScreenState by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showLoginDialog by remember { mutableStateOf(false) }
    var pendingExportImage by remember { mutableStateOf(false) }

    LaunchedEffect(vm) {
        vm.exportSuccess.collect {
            showExportSheet = false
        }
    }

    val isScrolledPastHeader by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 140
        }
    }

    val writeStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val shouldContinue = pendingExportImage
        pendingExportImage = false
        if (granted) {
            if (shouldContinue) vm.exportImage(context)
        } else {
            Toast.makeText(context, "需要存储权限才能导出", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestExportImage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vm.exportImage(context)
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.exportImage(context)
        } else {
            pendingExportImage = true
            writeStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    fun handleLinkClick(url: String) {
        val threadTid = NGA_THREAD_LINK_REGEX.find(url)?.groupValues?.get(1)
        if (!threadTid.isNullOrBlank()) {
            onOpenThread(threadTid)
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show()
        }
    }

    fun copyFloorText(post: Post) {
        val text = ExportManager.postToPlainText(post)
        if (text.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("NGA回复", text))
        Toast.makeText(context, "已复制该楼内容", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        containerColor = ForumColors.Page,
        contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        topBar = {
            DetailStickyTopBar(
                forumName = successState?.forumName?.ifBlank { forumName } ?: forumName,
                threadTitle = successState?.title.orEmpty(),
                showThreadTitle = isScrolledPastHeader && successState != null,
                onlyOwner = successState?.onlyOwner ?: false,
                showActions = successState != null,
                isBookmarked = isBookmarked,
                onBack = onBack,
                onToggleOnlyOwner = vm::toggleOnlyOwner,
                onToggleBookmark = {
                    val s = successState ?: return@DetailStickyTopBar
                    val saved = ThreadRecordsStore.toggleBookmark(
                        tid = tid,
                        title = s.title,
                        forumName = s.forumName,
                        author = s.originalPost?.author.orEmpty(),
                        page = s.currentPage
                    )
                    Toast.makeText(context, if (saved) "已收藏帖子" else "已取消收藏", Toast.LENGTH_SHORT).show()
                },
                onShare = { showExportSheet = true }
            )
        },
        bottomBar = {
            if (successState != null) {
                DetailBottomReadingBar(
                    currentPage = successState.currentPage,
                    totalPages = successState.totalPages,
                    hasPrev = successState.currentPage > 1,
                    hasNext = successState.hasMore,
                    isLoading = successState.isPageLoading,
                    showScrollTop = isScrolledPastHeader,
                    onPrev = vm::loadPrevPage,
                    onNext = vm::loadNextPage,
                    onJumpPage = { showJumpDialog = true },
                    onScrollTopOrRefresh = {
                        if (isScrolledPastHeader) {
                            scope.launch { listState.animateScrollToItem(0) }
                        } else {
                            vm.refresh()
                        }
                    }
                )
            }
        }
    ) { padding ->
        when (val s = state) {
            is DetailUiState.Loading -> {
                ThreadDetailSkeleton(modifier = Modifier.padding(padding))
            }

            is DetailUiState.LoginRequired -> {
                EmptyStateView(
                    title = "查看该帖子需要登录",
                    subtitle = s.message,
                    icon = Icons.Outlined.Lock,
                    actionLabel = "账号密码登录",
                    onAction = { showLoginDialog = true },
                    secondaryActionLabel = if (onLoginWebClick != null) "网页快捷登录" else null,
                    onSecondaryAction = onLoginWebClick,
                    modifier = Modifier.padding(padding)
                )
            }

            is DetailUiState.Error -> {
                ErrorStateView(
                    title = "帖子加载失败",
                    message = s.message,
                    onRetry = { vm.retry() },
                    modifier = Modifier.padding(padding)
                )
            }

            is DetailUiState.Success -> {
                PullToRefreshBox(
                    isRefreshing = s.isRefreshing,
                    onRefresh = vm::refresh,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "thread_${s.currentPage}_${s.onlyOwner}") {
                            ThreadPaper(
                                tid = tid,
                                title = s.title,
                                forumName = s.forumName,
                                originalPost = s.originalPost,
                                commentsCount = if (s.totalReplies >= 0) s.totalReplies else s.comments.size,
                                currentPage = s.currentPage,
                                totalPages = s.totalPages,
                                onlyOwner = s.onlyOwner,
                                onImageClick = { images, index -> fullScreenState = images to index },
                                onLinkClick = { handleLinkClick(it) }
                            )
                        }

                        // 回复区标题
                        if (s.comments.isNotEmpty() || s.onlyOwner) {
                            item(key = "replies_section") {
                                SectionBar(
                                    text = when {
                                        s.onlyOwner -> "只看楼主回复"
                                        s.currentPage == 1 -> "全部回复"
                                        else -> "第 ${s.currentPage} 页回复"
                                    },
                                    trailing = "${s.comments.size} 条"
                                )
                            }
                        }

                        if (s.onlyOwner && s.comments.isEmpty()) {
                            item(key = "only_owner_empty") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = ForumColors.Surface,
                                    border = BorderStroke(1.dp, ForumColors.Divider),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "楼主暂无其他回复，可关闭「只看楼主」查看全部楼层",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ForumColors.Meta,
                                        modifier = Modifier.padding(20.dp)
                                    )
                                }
                            }
                        }

                        itemsIndexed(
                            items = s.comments,
                            key = { index, post -> "${s.currentPage}-${s.onlyOwner}-$index-${post.floor}" }
                        ) { _, post ->
                            val isOwnerReply = s.opUid.isNotBlank() && post.uid == s.opUid
                            FloorCard(
                                post = post,
                                isOwner = isOwnerReply,
                                onImageClick = { images, index -> fullScreenState = images to index },
                                onLinkClick = { handleLinkClick(it) },
                                onCopyFloor = { copyFloorText(post) },
                                modifier = Modifier.animateItem()
                            )
                        }

                        if (!s.hasMore && s.comments.isNotEmpty() && !s.isPageLoading) {
                            item(key = "end_marker") { EndMarker() }
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        ExportBottomSheet(
            onDismiss = { if (!isExporting) showExportSheet = false },
            isExporting = isExporting,
            onCopyText = {
                if (vm.exportPlainText(context) != null) {
                    Toast.makeText(context, "纯文本已复制到剪贴板", Toast.LENGTH_SHORT).show()
                    showExportSheet = false
                }
            },
            onExportImage = { requestExportImage() }
        )
    }

    if (showJumpDialog && successState != null) {
        JumpPageDialog(
            currentPage = successState.currentPage,
            totalPages = successState.totalPages,
            onDismiss = { showJumpDialog = false },
            onConfirm = { page ->
                showJumpDialog = false
                vm.jumpToPage(page)
            }
        )
    }

    if (showLoginDialog) {
        LoginDialog(onDismiss = {
            showLoginDialog = false
            if (CookieStore.isLogin()) vm.retry()
        })
    }

    fullScreenState?.let { (images, index) ->
        FullScreenImageViewer(
            images = images,
            initialIndex = index,
            onDismiss = { fullScreenState = null }
        )
    }
}

@Composable
private fun DetailStickyTopBar(
    forumName: String,
    threadTitle: String,
    showThreadTitle: Boolean,
    onlyOwner: Boolean,
    showActions: Boolean,
    isBookmarked: Boolean,
    onBack: () -> Unit,
    onToggleOnlyOwner: () -> Unit,
    onToggleBookmark: () -> Unit,
    onShare: () -> Unit
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Surface(
        color = ForumColors.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topInset + 4.dp, bottom = 4.dp, start = 4.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = ForumColors.TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                AnimatedContent(
                    targetState = showThreadTitle,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    modifier = Modifier.weight(1f),
                    label = "stickyTitle"
                ) { showTitle ->
                    if (showTitle && threadTitle.isNotBlank()) {
                        Text(
                            text = threadTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = ForumColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (forumName.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BadgePill(
                                text = forumName,
                                containerColor = ForumColors.LinkSoft,
                                contentColor = ForumColors.Link
                            )
                        }
                    } else {
                        Text(
                            text = "帖子详情",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ForumColors.TextPrimary
                        )
                    }
                }

                if (showActions) {
                    val ownerBg by animateColorAsState(
                        targetValue = if (onlyOwner) ForumColors.Accent else ForumColors.SurfaceMuted,
                        label = "ownerFilterBg"
                    )
                    val ownerFg by animateColorAsState(
                        targetValue = if (onlyOwner) ForumColors.Surface else ForumColors.TextSecondary,
                        label = "ownerFilterFg"
                    )
                    Surface(
                        onClick = onToggleOnlyOwner,
                        shape = RoundedCornerShape(10.dp),
                        color = ownerBg,
                        modifier = Modifier.padding(end = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.PersonSearch,
                                contentDescription = "只看楼主",
                                tint = ownerFg,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "楼主",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ownerFg
                            )
                        }
                    }

                    BouncyFavoriteButton(
                        isFavorite = isBookmarked,
                        onClick = onToggleBookmark,
                        modifier = Modifier.size(48.dp),
                        iconSize = 20.dp
                    )

                    IconButton(onClick = onShare, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "分享导出",
                            tint = ForumColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            HorizontalDivider(color = ForumColors.Divider, thickness = 1.dp)
        }
    }
}

@Composable
private fun ThreadPaper(
    tid: String,
    title: String,
    forumName: String,
    originalPost: Post?,
    commentsCount: Int,
    currentPage: Int,
    totalPages: Int,
    onlyOwner: Boolean,
    onImageClick: (List<String>, Int) -> Unit,
    onLinkClick: (String) -> Unit
) {
    val threadId = if (tid.isBlank()) "" else "#$tid"
    val pageText = if (totalPages > 0) "第 $currentPage/$totalPages 页" else "第 $currentPage 页"
    val summary = buildList {
        if (forumName.isNotBlank()) add(forumName)
        add(pageText)
        add("$commentsCount 回复")
        originalPost?.views?.toIntOrNull()?.takeIf { it > 0 }?.let { add("$it 浏览") }
        if (onlyOwner) add("只看楼主")
    }.joinToString("  ·  ")

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ForumColors.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            if (originalPost != null) {
                NgaMasthead("主楼", trailing = threadId)
            } else {
                NgaMasthead("回复", trailing = threadId)
            }
            Spacer(Modifier.height(12.dp))
            SelectionContainer {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ForumColors.TextPrimary
                )
            }
            Spacer(Modifier.height(10.dp))
            if (originalPost != null) {
                val imageCount = originalPost.contentNodes.count { it is ContentNode.Image }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FloorAvatar(originalPost.avatarUrl, displayAuthor(originalPost), 28.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = displayAuthor(originalPost),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = ForumColors.Link
                        )
                        if (originalPost.date.isNotBlank()) {
                            Text(originalPost.date, style = MaterialTheme.typography.labelSmall, color = ForumColors.Meta)
                        }
                    }
                    if (imageCount > 0) {
                        Text(
                            text = "$imageCount 张配图",
                            modifier = Modifier.padding(start = 8.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = ForumColors.Link
                        )
                    }
                }
                HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 8.dp), color = ForumColors.Divider)
                SelectionContainer {
                    Column {
                        PostContent(originalPost.contentNodes, onImageClick, onLinkClick)
                    }
                }
                PostLikes(originalPost)
                Spacer(Modifier.height(12.dp))
            }
            Text(summary, style = MaterialTheme.typography.labelSmall, color = ForumColors.Meta)
        }
    }
}

@Composable
private fun SectionBar(text: String, trailing: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.5.dp)
                .height(14.dp)
                .clip(CircleShape)
                .background(ForumColors.Accent)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = ForumColors.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelSmall,
                color = ForumColors.Meta
            )
        }
    }
}

private fun displayAuthor(post: Post): String = post.author.ifBlank {
    if (post.uid.isNotBlank()) "UID:${post.uid}" else "匿名用户"
}

private fun formatFloorLabel(rawFloor: String): String {
    val clean = rawFloor.removePrefix("#").trim()
    return when (clean) {
        "0" -> "主楼"
        "1" -> "沙发 #1"
        "2" -> "板凳 #2"
        "3" -> "地板 #3"
        "" -> ""
        else -> "#$clean"
    }
}

@Composable
private fun FloorCard(
    post: Post,
    isOwner: Boolean,
    onImageClick: (List<String>, Int) -> Unit,
    onLinkClick: (String) -> Unit,
    onCopyFloor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val authorName = displayAuthor(post)
    val floorLabel = formatFloorLabel(post.floor)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = ForumColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 15.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FloorAvatar(
                    url = post.avatarUrl,
                    name = authorName,
                    size = 34.dp
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = authorName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isOwner) ForumColors.Accent else ForumColors.Link,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isOwner) {
                            Spacer(Modifier.width(6.dp))
                            BadgePill(
                                text = "楼主",
                                containerColor = ForumColors.OwnerBg,
                                contentColor = ForumColors.OwnerText
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = post.date,
                            style = MaterialTheme.typography.labelSmall,
                            color = ForumColors.Meta,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val viewCount = post.views.toIntOrNull() ?: 0
                        if (viewCount > 0) {
                            Text(
                                text = " · $viewCount 浏览",
                                style = MaterialTheme.typography.labelSmall,
                                color = ForumColors.Floor
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onCopyFloor,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "复制本楼",
                        tint = ForumColors.Floor,
                        modifier = Modifier.size(15.dp)
                    )
                }

                if (floorLabel.isNotBlank()) {
                    BadgePill(
                        text = floorLabel,
                        containerColor = ForumColors.SurfaceMuted,
                        contentColor = ForumColors.Meta,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            HorizontalDivider(
                color = ForumColors.Divider,
                thickness = 1.dp,
                modifier = Modifier.padding(top = 11.dp, bottom = 6.dp)
            )

            SelectionContainer {
                Column {
                    PostContent(post.contentNodes, onImageClick, onLinkClick)
                }
            }

            PostLikes(post)
        }
    }
}

@Composable
private fun PostLikes(post: Post) {
    val likes = post.likes.toIntOrNull()?.takeIf { it > 0 } ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.ThumbUp, contentDescription = "推荐", tint = ForumColors.OwnerText, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(likes.toString(), style = MaterialTheme.typography.labelMedium, color = ForumColors.OwnerText)
    }
}

@Composable
private fun FloorAvatar(url: String, name: String, size: Dp) {
    val shape = CircleShape
    if (url.isNotBlank()) {
        AsyncImage(
            model = url,
            contentDescription = name,
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(ForumColors.SurfaceMuted)
                .border(1.dp, ForumColors.Divider, shape),
            contentScale = ContentScale.Crop,
            error = ColorPainter(ForumColors.SurfaceMuted)
        )
        return
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(ForumColors.OwnerBg),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.take(1).ifBlank { "?" },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = ForumColors.OwnerText
        )
    }
}

@Composable
private fun DetailBottomReadingBar(
    currentPage: Int,
    totalPages: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    isLoading: Boolean,
    showScrollTop: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onJumpPage: () -> Unit,
    onScrollTopOrRefresh: () -> Unit
) {
    Surface(
        color = ForumColors.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            HorizontalDivider(color = ForumColors.Divider, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    onClick = onPrev,
                    enabled = hasPrev && !isLoading,
                    shape = RoundedCornerShape(10.dp),
                    color = if (hasPrev && !isLoading) ForumColors.SurfaceMuted else Color.Transparent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "上一页",
                            tint = if (hasPrev && !isLoading) ForumColors.TextPrimary else ForumColors.Floor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = "上一页",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (hasPrev && !isLoading) ForumColors.TextPrimary else ForumColors.Floor
                        )
                    }
                }

                // 中央可点击页码胶囊（展示当前页 / 总页数）
                Surface(
                    onClick = onJumpPage,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(10.dp),
                    color = ForumColors.AccentSoft
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = ForumColors.Accent
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "加载中",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ForumColors.Accent
                            )
                        } else {
                            Text(
                                text = if (totalPages > 0) "第 $currentPage/$totalPages 页" else "第 $currentPage 页",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = ForumColors.Accent
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = onNext,
                        enabled = hasNext && !isLoading,
                        shape = RoundedCornerShape(10.dp),
                        color = if (hasNext && !isLoading) ForumColors.SurfaceMuted else Color.Transparent
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "下一页",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasNext && !isLoading) ForumColors.TextPrimary else ForumColors.Floor
                            )
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "下一页",
                                tint = if (hasNext && !isLoading) ForumColors.TextPrimary else ForumColors.Floor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(Modifier.width(4.dp))

                    IconButton(onClick = onScrollTopOrRefresh, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = if (showScrollTop) Icons.Default.ArrowUpward else Icons.Default.Refresh,
                            contentDescription = if (showScrollTop) "回到顶部" else "刷新当前页",
                            tint = ForumColors.TextSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JumpPageDialog(
    currentPage: Int,
    totalPages: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var pageInput by remember { mutableStateOf(currentPage.toString()) }

    fun submit() {
        val raw = pageInput.toIntOrNull() ?: currentPage
        val clamped = if (totalPages > 0) raw.coerceIn(1, totalPages) else raw.coerceAtLeast(1)
        onConfirm(clamped)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳转页码") },
        text = {
            OutlinedTextField(
                value = pageInput,
                onValueChange = { input -> pageInput = input.filter { it.isDigit() }.take(5) },
                label = { Text(if (totalPages > 0) "输入页码（1 - ${totalPages}）" else "输入目标页码") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { submit() }),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
                Text("跳转", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun EndMarker() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(modifier = Modifier.width(36.dp), color = ForumColors.Divider)
        Spacer(Modifier.width(10.dp))
        Text(
            text = "已到最后一页",
            style = MaterialTheme.typography.labelSmall,
            color = ForumColors.Floor
        )
        Spacer(Modifier.width(10.dp))
        HorizontalDivider(modifier = Modifier.width(36.dp), color = ForumColors.Divider)
    }
}

@Composable
private fun PostContent(
    nodes: List<ContentNode>,
    onImageClick: (List<String>, Int) -> Unit,
    onLinkClick: (String) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val screenDensity = density.density
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val screenWidthPx = remember(screenDensity, screenWidthDp) {
        (screenWidthDp * screenDensity).toInt()
    }

    val allImages = remember(nodes) {
        nodes.filterIsInstance<ContentNode.Image>().map { it.url }
    }
    val groupedNodes = remember(nodes) { groupContentNodes(nodes) }

    var imgIdx = 0
    groupedNodes.forEachIndexed { index, group ->
        key(index, group::class) {
            when (group) {
                is NodeGroup.Inline -> InlineRichText(group.nodes, onLinkClick)

                is NodeGroup.Image -> {
                    val currentImageIndex = imgIdx
                    imgIdx++
                    var retryNonce by remember(group.url) { mutableIntStateOf(0) }
                    val request = remember(group.url, screenWidthPx, retryNonce) {
                        ImageRequest.Builder(context)
                            .data(group.url)
                            .setParameter("retry", retryNonce)
                            .apply {
                                if (retryNonce > 0) {
                                    diskCachePolicy(coil.request.CachePolicy.WRITE_ONLY)
                                    memoryCachePolicy(coil.request.CachePolicy.WRITE_ONLY)
                                }
                            }
                            .size(Size(Dimension.Pixels(screenWidthPx), Dimension.Undefined))
                            .build()
                    }
                    SubcomposeAsyncImage(
                        model = request,
                        contentDescription = "图片",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ForumColors.SurfaceMuted)
                            .clickable { onImageClick(allImages, currentImageIndex) },
                        contentScale = ContentScale.FillWidth,
                        loading = {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                    color = ForumColors.Accent
                                )
                            }
                        },
                        error = {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(84.dp)
                                    .clickable { retryNonce++ }
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BrokenImage,
                                    contentDescription = null,
                                    tint = ForumColors.Meta,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "图片加载失败，点击重试",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ForumColors.Meta
                                )
                            }
                        }
                    )
                }

                is NodeGroup.Quote -> {
                    QuoteBlock(content = group.content)
                }

                is NodeGroup.Collapse -> {
                    CollapseBlock(title = group.title, content = group.content)
                }
            }
        }
    }
}

@Composable
private fun CollapseBlock(title: String, content: String) {
    var expanded by remember(title, content) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ForumColors.SurfaceMuted,
        border = BorderStroke(1.dp, ForumColors.Divider),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 4.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = ForumColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = title.ifBlank { "折叠内容" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = ForumColors.Accent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelSmall,
                    color = ForumColors.Meta
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(140))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = ForumColors.Divider)
                    Text(
                        text = content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ForumColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuoteBlock(content: String) {
    val isLongQuote = remember(content) { content.length > 180 || content.count { it == '\n' } >= 5 }
    var expanded by remember(content) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ForumColors.QuoteBg,
        border = BorderStroke(1.dp, ForumColors.Divider),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 4.dp)
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Max)) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(ForumColors.QuoteBar)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.FormatQuote,
                        contentDescription = null,
                        tint = ForumColors.Meta,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "引用回复",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ForumColors.Meta
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodySmall,
                    color = ForumColors.TextSecondary,
                    maxLines = if (isLongQuote && !expanded) 5 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis
                )
                if (isLongQuote) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (expanded) "收起引用" else "展开全部引用",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ForumColors.Link,
                        modifier = Modifier.clickable { expanded = !expanded }
                    )
                }
            }
        }
    }
}

private sealed class NodeGroup {
    class Inline(val nodes: List<ContentNode>) : NodeGroup()
    data class Image(val url: String) : NodeGroup()
    data class Quote(val content: String) : NodeGroup()
    data class Collapse(val title: String, val content: String) : NodeGroup()
}

private fun isInlineNode(node: ContentNode): Boolean =
    node is ContentNode.Text || node is ContentNode.Emoji || node is ContentNode.Link

private fun groupContentNodes(nodes: List<ContentNode>): List<NodeGroup> {
    if (nodes.isEmpty()) return emptyList()
    val groups = mutableListOf<NodeGroup>()
    var i = 0
    while (i < nodes.size) {
        val node = nodes[i]
        when {
            isInlineNode(node) -> {
                val group = mutableListOf<ContentNode>()
                while (i < nodes.size && isInlineNode(nodes[i])) {
                    group.add(nodes[i])
                    i++
                }
                groups.add(NodeGroup.Inline(group))
            }
            node is ContentNode.Image -> {
                groups.add(NodeGroup.Image(node.url))
                i++
            }
            node is ContentNode.Quote -> {
                groups.add(NodeGroup.Quote(node.content))
                i++
            }
            node is ContentNode.Collapse -> {
                groups.add(NodeGroup.Collapse(node.title, node.content))
                i++
            }
            else -> i++
        }
    }
    return groups
}

@OptIn(ExperimentalTextApi::class)
@Composable
private fun InlineRichText(
    nodes: List<ContentNode>,
    onLinkClick: (String) -> Unit
) {
    val emojiExists = emojiExistsCache
    val emojiSize = 34.sp
    val hasEmoji = nodes.any { it is ContentNode.Emoji }
    val baseStyle = MaterialTheme.typography.bodyLarge
    val textStyle = if (hasEmoji) baseStyle.copy(lineHeight = emojiSize) else baseStyle
    val linkColor = ForumColors.Link

    val hasContent = nodes.any { node ->
        when (node) {
            is ContentNode.Text -> node.text.isNotBlank()
            is ContentNode.Emoji -> true
            is ContentNode.Link -> node.label.isNotBlank()
            else -> false
        }
    }
    if (!hasContent) return

    val inlineContent = remember(nodes) {
        buildMap<String, InlineTextContent> {
            nodes.forEachIndexed { index, node ->
                if (node is ContentNode.Emoji) {
                    val key = "${node.folder}/${node.name}"
                    if (key in emojiExists) {
                        put(
                            "emoji-$index",
                            InlineTextContent(
                                Placeholder(
                                    width = emojiSize,
                                    height = emojiSize,
                                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                                )
                            ) {
                                AsyncImage(
                                    model = "file:///android_asset/$key.webp",
                                    contentDescription = node.name,
                                    modifier = Modifier.fillMaxSize(),
                                    placeholder = ColorPainter(ForumColors.SurfaceMuted)
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    val linkStyles = remember(linkColor) {
        TextLinkStyles(
            style = SpanStyle(
                color = linkColor,
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium
            )
        )
    }

    val annotatedText = remember(nodes, linkStyles, onLinkClick) {
        buildAnnotatedString {
            nodes.forEachIndexed { index, node ->
                when (node) {
                    is ContentNode.Text -> if (node.text.isNotEmpty()) append(node.text)
                    is ContentNode.Link -> {
                        val link = LinkAnnotation.Clickable(
                            tag = "link_$index",
                            styles = linkStyles,
                            linkInteractionListener = { onLinkClick(node.url) }
                        )
                        withLink(link) {
                            append(node.label)
                        }
                    }
                    is ContentNode.Emoji -> {
                        val key = "${node.folder}/${node.name}"
                        if (key in emojiExists) {
                            appendInlineContent("emoji-$index", "[${node.name}]")
                        } else {
                            append("[s:${node.folder}:${node.name}]")
                        }
                    }
                    else -> {}
                }
            }
        }
    }

    Text(
        text = annotatedText,
        style = textStyle,
        color = ForumColors.TextSecondary,
        inlineContent = inlineContent,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportBottomSheet(
    onDismiss: () -> Unit,
    isExporting: Boolean,
    onCopyText: () -> Unit,
    onExportImage: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ForumColors.Surface,
        contentColor = ForumColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "导出",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ForumColors.TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "选择需要将当前帖子导出的形式",
                style = MaterialTheme.typography.bodySmall,
                color = ForumColors.Meta
            )
            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExportGridTile(
                    icon = Icons.Default.Image,
                    title = "生成长图",
                    subtitle = "保存图片到相册",
                    tint = ForumColors.Accent,
                    enabled = !isExporting,
                    onClick = onExportImage,
                    modifier = Modifier.weight(1f)
                )
                ExportGridTile(
                    icon = Icons.Default.ContentCopy,
                    title = "复制文本",
                    subtitle = "纯文本到剪贴板",
                    tint = ForumColors.Link,
                    enabled = !isExporting,
                    onClick = onCopyText,
                    modifier = Modifier.weight(1f)
                )
            }

            AnimatedVisibility(visible = isExporting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = ForumColors.Accent
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "正在处理导出内容…",
                        style = MaterialTheme.typography.bodySmall,
                        color = ForumColors.Meta
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportGridTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ForumColors.SurfaceMuted,
        border = BorderStroke(1.dp, ForumColors.Divider)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = ForumColors.TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = ForumColors.Meta
                )
            }
        }
    }
}
