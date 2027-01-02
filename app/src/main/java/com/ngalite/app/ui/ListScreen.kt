package com.ngalite.app.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.ngalite.app.data.CookieStore
import com.ngalite.app.data.DisplayMode
import com.ngalite.app.data.DisplayModeStore
import com.ngalite.app.data.FavoriteStore
import com.ngalite.app.data.Forum
import com.ngalite.app.data.ShortcutHelper
import com.ngalite.app.data.Topic
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForumThreadsScreen(
    fid: String,
    fallbackForumName: String = "",
    onTopicClick: (tid: String, forumName: String) -> Unit,
    onBack: (() -> Unit)? = null,
    onLoginWebClick: (() -> Unit)? = null,
    vm: ListViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsState()
    val currentForum by vm.currentForum.collectAsState()
    val favorites by FavoriteStore.favorites.collectAsState()
    val isLoggedIn by CookieStore.isLoggedIn.collectAsState()
    val isFavorite = currentForum.requestId in favorites

    var showLoginDialog by remember { mutableStateOf(false) }
    var displayMode by rememberSaveable(fid) { mutableStateOf(DisplayModeStore.getMode(fid)) }
    var showFilterBar by rememberSaveable(fid) { mutableStateOf(false) }
    var filterQuery by rememberSaveable(fid) { mutableStateOf("") }
    var lastFavToggleAt by remember { mutableLongStateOf(0L) }

    val listState = rememberLazyListState()
    val gridState = rememberLazyStaggeredGridState()

    val showScrollTop by remember(displayMode) {
        derivedStateOf {
            if (displayMode == DisplayMode.TEXT) {
                listState.firstVisibleItemIndex > 4
            } else {
                gridState.firstVisibleItemIndex > 4
            }
        }
    }

    LaunchedEffect(fid, fallbackForumName) {
        vm.loadForum(fid, fallbackForumName)
    }

    // 从网页快捷登录返回后自动刷新需登录拦截页
    LaunchedEffect(isLoggedIn, state) {
        if (isLoggedIn && state is ListUiState.LoginRequired) {
            vm.refresh()
        }
    }

    var scrolledToTopGen by rememberSaveable { mutableStateOf(-1L) }
    val success = state as? ListUiState.Success
    LaunchedEffect(success?.generation) {
        val gen = success?.generation ?: return@LaunchedEffect
        if (gen != scrolledToTopGen) {
            listState.scrollToItem(0)
            gridState.scrollToItem(0)
            scrolledToTopGen = gen
        }
    }

    BackHandler(enabled = showFilterBar && !showLoginDialog) {
        showFilterBar = false
        filterQuery = ""
    }

    val autoLoad = success != null && success.canAppend && success.loadMoreError == null &&
        success.refreshError == null && filterQuery.isBlank()
    LaunchedEffect(displayMode, autoLoad, success?.topics?.size) {
        if (!autoLoad || success == null) return@LaunchedEffect
        val count = success.topics.size
        snapshotFlow {
            if (displayMode == DisplayMode.TEXT) {
                val info = listState.layoutInfo
                info.totalItemsCount == count &&
                    info.visibleItemsInfo.any { it.index >= info.totalItemsCount - 4 }
            } else {
                val info = gridState.layoutInfo
                info.totalItemsCount == count &&
                    info.visibleItemsInfo.any { it.index >= info.totalItemsCount - 5 }
            }
        }.collect { nearEnd -> if (nearEnd) vm.loadMore() }
    }

    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(
        containerColor = ForumColors.Page,
        contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(ForumColors.Page)
        ) {
            Column(Modifier.fillMaxSize()) {
                ForumListTopBar(
                    forum = currentForum,
                    isFavorite = isFavorite,
                    displayMode = displayMode,
                    showFilter = showFilterBar,
                    onBack = onBack,
                    onToggleFilter = {
                        showFilterBar = !showFilterBar
                        if (!showFilterBar) filterQuery = ""
                    },
                    onToggleMode = {
                        val currentIndex = if (displayMode == DisplayMode.TEXT) {
                            listState.firstVisibleItemIndex
                        } else {
                            gridState.firstVisibleItemIndex
                        }
                        val next = if (displayMode == DisplayMode.TEXT) DisplayMode.WATERFALL else DisplayMode.TEXT
                        displayMode = next
                        DisplayModeStore.setMode(fid, next)
                        scope.launch {
                            if (next == DisplayMode.TEXT) listState.scrollToItem(currentIndex)
                            else gridState.scrollToItem(currentIndex)
                        }
                    },
                    onToggleFavorite = {
                        val now = System.currentTimeMillis()
                        if (now - lastFavToggleAt < 250L) return@ForumListTopBar
                        lastFavToggleAt = now
                        val forum = currentForum
                        if (forum.requestId.isNotBlank()) {
                            scope.launch {
                                val error = FavoriteStore.toggleSynced(forum)
                                if (error != null) {
                                    Toast.makeText(context, "收藏同步失败：$error", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    onRefresh = { vm.refresh() },
                    onPinShortcut = {
                        if (currentForum.requestId.isNotBlank()) {
                            val ok = ShortcutHelper.requestPinShortcut(context, currentForum)
                            if (!ok) Toast.makeText(context, "当前设备不支持桌面快捷方式", Toast.LENGTH_SHORT).show()
                        }
                    }
                )

                // 可折叠本地过滤条
                AnimatedVisibility(
                    visible = showFilterBar,
                    enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(160)) + fadeOut(tween(140))
                ) {
                    ForumFilterStrip(
                        query = filterQuery,
                        onQueryChange = { filterQuery = it }
                    )
                }

                if (success?.refreshError != null) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "刷新失败，已保留原有帖子",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            TextButton(onClick = vm::refresh) { Text("重试") }
                            IconButton(onClick = vm::dismissRefreshError) {
                                Icon(Icons.Default.Clear, "关闭刷新提示")
                            }
                        }
                    }
                }

                // 主内容区域
                Box(modifier = Modifier.weight(1f)) {
                    when (val s = state) {
                        is ListUiState.Loading -> {
                            ThreadListSkeleton(isWaterfall = displayMode == DisplayMode.WATERFALL)
                        }

                        is ListUiState.Error -> {
                            ErrorStateView(
                                title = "板块加载失败",
                                message = s.message,
                                onRetry = { vm.loadForum(fid, fallbackForumName) },
                                secondaryActionLabel = if (onBack != null) "返回社区" else null,
                                onSecondaryAction = onBack
                            )
                        }

                        is ListUiState.LoginRequired -> {
                            EmptyStateView(
                                title = "访问「${s.forumName}」需要登录",
                                subtitle = "登录后即可正常浏览该板块内容",
                                icon = Icons.Outlined.Lock,
                                actionLabel = "账号密码登录",
                                onAction = { showLoginDialog = true },
                                secondaryActionLabel = if (onLoginWebClick != null) "网页快捷登录" else null,
                                onSecondaryAction = onLoginWebClick
                            )
                        }

                        is ListUiState.Success -> {
                            val visibleTopics = remember(s.topics, filterQuery) {
                                if (filterQuery.isBlank()) s.topics
                                else {
                                    val q = filterQuery.trim()
                                    s.topics.filter {
                                        it.title.contains(q, ignoreCase = true) ||
                                            it.author.contains(q, ignoreCase = true) ||
                                            it.uid == q
                                    }
                                }
                            }

                            val showFooter = filterQuery.isBlank() &&
                                (s.isLoadingMore || !s.hasMore || s.loadMoreError != null)
                            PullToRefreshBox(
                                isRefreshing = s.isRefreshing,
                                onRefresh = { vm.refresh() },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (visibleTopics.isEmpty()) {
                                    val filtering = filterQuery.isNotBlank()
                                    EmptyStateView(
                                        title = if (filtering) "没有匹配的帖子" else "该板块暂无帖子",
                                        subtitle = if (filtering) "只在已加载的帖子中查找标题和作者" else null,
                                        icon = if (filtering) Icons.Default.Search else Icons.Outlined.ChatBubbleOutline,
                                        actionLabel = if (filtering) "清除筛选" else "刷新",
                                        onAction = { if (filtering) filterQuery = "" else vm.refresh() }
                                    )
                                } else AnimatedContent(
                                    targetState = displayMode,
                                    transitionSpec = {
                                        fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                                    },
                                    label = "displayModeSwitch"
                                ) { mode ->
                                    if (mode == DisplayMode.TEXT) {
                                        LazyColumn(
                                            state = listState,
                                            modifier = Modifier.fillMaxSize(),
                                            contentPadding = PaddingValues(
                                                start = 12.dp,
                                                end = 12.dp,
                                                top = 10.dp,
                                                bottom = 24.dp + navBarBottomPadding
                                            ),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            items(visibleTopics, key = { it.tid }) { topic ->
                                                ModernTopicCard(
                                                    topic = topic,
                                                    onClick = { onTopicClick(topic.tid, currentForum.name) },
                                                    modifier = Modifier.animateItem()
                                                )
                                            }

                                            if (showFooter) {
                                                item(key = "footer") { TopicFooter(s, vm::loadMore) }
                                            }
                                        }
                                    } else {
                                        LazyVerticalStaggeredGrid(
                                            state = gridState,
                                            columns = StaggeredGridCells.Fixed(2),
                                            modifier = Modifier.fillMaxSize(),
                                            contentPadding = PaddingValues(
                                                start = 12.dp,
                                                end = 12.dp,
                                                top = 10.dp,
                                                bottom = 24.dp + navBarBottomPadding
                                            ),
                                            verticalItemSpacing = 10.dp,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            itemsIndexed(visibleTopics, key = { _, topic -> topic.tid }) { _, topic ->
                                                WaterfallTopicCard(
                                                    topic = topic,
                                                    onClick = { onTopicClick(topic.tid, currentForum.name) },
                                                    onPreviewNeeded = { vm.requestTopicPreview(topic.tid) },
                                                    onPreviewCancel = { vm.cancelTopicPreview(topic.tid) },
                                                    modifier = Modifier.animateItem()
                                                )
                                            }

                                            if (showFooter) {
                                                item(key = "footer", span = StaggeredGridItemSpan.FullLine) {
                                                    TopicFooter(s, vm::loadMore)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 回到顶部悬浮按钮
                    ScrollToTopFab(
                        visible = showScrollTop && state is ListUiState.Success,
                        onClick = {
                            scope.launch {
                                if (displayMode == DisplayMode.TEXT) listState.animateScrollToItem(0)
                                else gridState.animateScrollToItem(0)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 18.dp, bottom = 20.dp)
                    )
                }
            }
        }
    }

    if (showLoginDialog) {
        LoginDialog(onDismiss = {
            showLoginDialog = false
            if (CookieStore.isLogin()) {
                vm.refresh()
            } else if (state is ListUiState.LoginRequired) {
                // 用户取消登录弹窗时留在拦截页，允许改点网页快捷登录或自行返回
            }
        })
    }
}

@Composable
private fun ForumListTopBar(
    forum: Forum,
    isFavorite: Boolean,
    displayMode: DisplayMode,
    showFilter: Boolean,
    onBack: (() -> Unit)?,
    onToggleFilter: () -> Unit,
    onToggleMode: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRefresh: () -> Unit,
    onPinShortcut: () -> Unit
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var showMenu by remember { mutableStateOf(false) }

    Surface(
        color = ForumColors.Surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        top = topInset + 2.dp,
                        bottom = 2.dp,
                        start = if (onBack != null) 4.dp else 14.dp,
                        end = 4.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = ForumColors.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                NgaMasthead(label = "帖子", modifier = Modifier.weight(1f))
                BouncyFavoriteButton(
                    isFavorite = isFavorite,
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(44.dp),
                    iconSize = 21.dp
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (forum.requestId.isNotBlank()) {
                    ForumIcon(forum = forum, size = 32.dp)
                    Spacer(Modifier.width(9.dp))
                }
                Text(
                    text = forum.name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ForumColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onToggleFilter, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.FilterList,
                        contentDescription = "本页筛选",
                        tint = if (showFilter) ForumColors.Accent else ForumColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(onClick = onToggleMode, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = if (displayMode == DisplayMode.TEXT) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                        contentDescription = if (displayMode == DisplayMode.TEXT) "切换瀑布流" else "切换列表",
                        tint = ForumColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box {
                    IconButton(onClick = { showMenu = true }, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "更多操作",
                            tint = ForumColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("刷新列表") },
                            leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onRefresh()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("添加到桌面") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.AddToHomeScreen, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onPinShortcut()
                            }
                        )
                    }
                }
            }
            HorizontalDivider(color = ForumColors.Divider, thickness = 1.dp)
        }
    }
}

@Composable
private fun ForumFilterStrip(
    query: String,
    onQueryChange: (String) -> Unit
) {
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Surface(color = ForumColors.Surface, modifier = Modifier.fillMaxWidth()) {
        Column {
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = ForumColors.TextPrimary),
                cursorBrush = SolidColor(ForumColors.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { manager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .focusRequester(focus)
                    .clip(RoundedCornerShape(16.dp))
                    .background(ForumColors.SurfaceMuted),
                decorationBox = { field ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Search, null, tint = ForumColors.Meta, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text(
                                "筛选已加载的标题或作者",
                                color = ForumColors.Meta,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            field()
                        }
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Default.Clear, "清空筛选", tint = ForumColors.Meta, modifier = Modifier.size(20.dp))
                            }
                        } else Spacer(Modifier.size(48.dp))
                    }
                }
            )
            HorizontalDivider(color = ForumColors.Divider, thickness = 1.dp)
        }
    }
}

@Composable
private fun TopicFooter(state: ListUiState.Success, retry: () -> Unit) {
    when {
        state.isLoadingMore -> ListLoadingMore()
        state.loadMoreError != null -> TextButton(onClick = retry, modifier = Modifier.fillMaxWidth()) {
            Text("加载下一页失败 · 点击重试")
        }
        !state.hasMore -> ListStatusHint("已显示全部帖子")
    }
}

@Composable
private fun ListStatusHint(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 22.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.labelMedium,
        color = ForumColors.Meta
    )
}

@Composable
private fun ListLoadingMore() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = ForumColors.Accent
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "正在加载更多…",
            style = MaterialTheme.typography.labelSmall,
            color = ForumColors.Meta
        )
    }
}

private fun displayTopicAuthor(topic: Topic): String =
    topic.author.ifBlank { if (topic.uid.isNotBlank()) "UID:${topic.uid}" else "" }

/** 标题优先，热度与回复数合并在署名行末。 */
@Composable
private fun ModernTopicCard(
    topic: Topic,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val replyCount = topic.replies.toIntOrNull() ?: 0
    val isHot = replyCount >= 100
    val activity = when {
        isHot -> "热帖 · "
        replyCount >= 30 -> "热议 · "
        else -> ""
    }
    val authorText = displayTopicAuthor(topic)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(11.dp),
        color = ForumColors.Surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = topic.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ForumColors.TextPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = ForumColors.Divider)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = listOf(authorText, topic.replyTime).filter { it.isNotBlank() }.joinToString("  ·  "),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = ForumColors.Meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$activity${topic.replies.ifBlank { "0" }} 回复",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        isHot -> ForumColors.Hot
                        replyCount >= 30 -> ForumColors.OwnerText
                        else -> ForumColors.Link
                    },
                    maxLines = 1
                )
            }
        }
    }
}

/** 图文与纯文字沿用同一纸卡，滚出屏幕时自动取消未完成的预览任务。 */
@Composable
private fun WaterfallTopicCard(
    topic: Topic,
    onClick: () -> Unit,
    onPreviewNeeded: () -> Unit,
    onPreviewCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    DisposableEffect(topic.tid) {
        onPreviewNeeded()
        onDispose { onPreviewCancel() }
    }

    val imageUrl = topic.previewImages.firstOrNull()
    val replyCount = topic.replies.toIntOrNull() ?: 0
    val isHot = replyCount >= 100

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(11.dp),
        color = ForumColors.Surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            if (imageUrl != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(ForumColors.SurfaceMuted)
                ) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = topic.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter
                    )
                    if (topic.previewImages.size > 1) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = 0.58f))
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhotoLibrary,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "${topic.previewImages.size}",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                color = Color.White
                            )
                        }
                    }
                }
                Spacer(Modifier.height(9.dp))
            }
            Text(
                text = topic.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = ForumColors.TextPrimary,
                maxLines = if (imageUrl == null) 5 else 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(9.dp))
            HorizontalDivider(color = ForumColors.Divider)
            Spacer(Modifier.height(7.dp))
            WaterfallMetaRow(topic = topic, replyCount = replyCount, isHot = isHot)
        }
    }
}

@Composable
private fun WaterfallMetaRow(
    topic: Topic,
    replyCount: Int,
    isHot: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = displayTopicAuthor(topic).ifBlank { topic.replyTime },
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            color = ForumColors.Meta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (replyCount > 0) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = "$replyCount 回复",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isHot) ForumColors.Hot else ForumColors.Strong
            )
        }
    }
}
