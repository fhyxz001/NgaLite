package com.ngalite.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ngalite.app.data.Forum
import com.ngalite.app.data.ForumCategory
import com.ngalite.app.data.ShortcutHelper

@Composable
fun CommunityScreen(
    onForumClick: (fid: String, name: String) -> Unit,
    onRecordsClick: () -> Unit = {},
    vm: CommunityViewModel = viewModel()
) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    var shortcutForum by remember { mutableStateOf<Forum?>(null) }

    LaunchedEffect(vm) {
        vm.load(context)
        vm.observeFavorites()
    }

    // 收藏同步失败等一次性提示
    LaunchedEffect(vm) {
        vm.messages.collect { message ->
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ForumColors.Page)
    ) {
        when (val current = state) {
            is CommunityUiState.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ForumColors.Accent, strokeWidth = 2.5.dp)
                }
            }

            is CommunityUiState.Error -> {
                ErrorStateView(
                    title = "无法加载社区板块",
                    message = current.message,
                    onRetry = { vm.load(context) }
                )
            }

            is CommunityUiState.Success -> {
                CommunityContent(
                    state = current,
                    onQueryChange = vm::updateQuery,
                    onCategoryClick = vm::selectCategory,
                    onToggleFavorite = { vm.toggleFavorite(it) },
                    onForumClick = { onForumClick(it.requestId, it.name) },
                    onForumLongClick = { shortcutForum = it },
                    onRecordsClick = onRecordsClick,
                    onRefresh = { vm.manualRefresh(context) }
                )
            }
        }
    }

    shortcutForum?.let { forum ->
        AlertDialog(
            onDismissRequest = { shortcutForum = null },
            icon = {
                Icon(
                    Icons.AutoMirrored.Filled.AddToHomeScreen,
                    contentDescription = null,
                    tint = ForumColors.Accent
                )
            },
            title = { Text("添加到桌面") },
            text = { Text("将「${forum.name}」添加到桌面快捷方式，点击后可直接进入该板块。") },
            confirmButton = {
                TextButton(onClick = {
                    val success = ShortcutHelper.requestPinShortcut(context, forum)
                    if (!success) {
                        android.widget.Toast.makeText(
                            context, "当前设备不支持桌面快捷方式", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    shortcutForum = null
                }) { Text("添加", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { shortcutForum = null }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommunityContent(
    state: CommunityUiState.Success,
    onQueryChange: (String) -> Unit,
    onCategoryClick: (ForumCategory) -> Unit,
    onToggleFavorite: (Forum) -> Unit,
    onForumClick: (Forum) -> Unit,
    onForumLongClick: (Forum) -> Unit,
    onRecordsClick: () -> Unit,
    onRefresh: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // 使用 rememberSaveable 并在存在查询词时强制展示搜索栏，避免从板块返回后卡在搜索结果页
    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    val searchBarVisible = showSearchBar || state.query.isNotBlank()

    BackHandler(enabled = searchBarVisible) {
        showSearchBar = false
        onQueryChange("")
        focusManager.clearFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ForumColors.Page)
    ) {
        // 顶部品牌栏与快捷入口
        Surface(
            color = ForumColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topInset + 4.dp, start = 16.dp, end = 6.dp, bottom = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    NgaMasthead(
                        label = "板块",
                        modifier = Modifier.weight(1f),
                        trailing = "${state.favoriteFids.size} 收藏"
                    )
                    IconButton(
                        onClick = onRecordsClick,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Bookmarks,
                            contentDescription = "收藏帖子与足迹",
                            tint = ForumColors.TextSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            if (searchBarVisible) {
                                showSearchBar = false
                                onQueryChange("")
                                focusManager.clearFocus()
                            } else {
                                showSearchBar = true
                            }
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = if (searchBarVisible) Icons.Default.Clear else Icons.Default.Search,
                            contentDescription = if (searchBarVisible) "关闭搜索" else "搜索板块",
                            tint = if (searchBarVisible) ForumColors.Accent else ForumColors.TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // 可折叠搜索栏（展开时自动聚焦键盘）
                AnimatedVisibility(visible = searchBarVisible) {
                    Column {
                        Spacer(Modifier.height(4.dp))
                        CommunitySearchBar(
                            query = state.query,
                            onQueryChange = onQueryChange,
                            onSearchAction = { focusManager.clearFocus() }
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }

        HorizontalDivider(color = ForumColors.Divider, thickness = 1.dp)

        // 搜索态 vs 常规浏览态平滑切换
        AnimatedContent(
            targetState = state.query.isNotBlank(),
            transitionSpec = {
                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
            },
            modifier = Modifier.weight(1f),
            label = "communitySearchSwitch"
        ) { isSearching ->
            if (isSearching) {
                SearchResultsPane(
                    results = state.searchResults,
                    favoriteFids = state.favoriteFids,
                    onToggleFavorite = onToggleFavorite,
                    onForumClick = onForumClick,
                    onForumLongClick = onForumLongClick
                )
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (state.recentForums.isNotEmpty()) {
                        RecentForumsStrip(
                            forums = state.recentForums,
                            onForumClick = onForumClick
                        )
                    }
                    // 双栏板块浏览：左侧分类导航轨 + 右侧可下拉刷新的板块列表
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        CategorySideRail(
                            categories = state.categories,
                            selectedName = state.selectedCategory.name,
                            onCategoryClick = onCategoryClick
                        )

                        PullToRefreshBox(
                            isRefreshing = state.isRefreshing,
                            onRefresh = onRefresh,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            AnimatedContent(
                                targetState = state.selectedCategory,
                                transitionSpec = {
                                    fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                                },
                                modifier = Modifier.fillMaxSize(),
                                label = "categoryForums"
                            ) { category ->
                                CategoryForumPane(
                                    category = category,
                                    favoriteFids = state.favoriteFids,
                                    onToggleFavorite = onToggleFavorite,
                                    onForumClick = onForumClick,
                                    onForumLongClick = onForumLongClick
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommunitySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearchAction: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = ForumColors.SurfaceMuted,
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 10.dp)
            .height(44.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = ForumColors.Meta,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = "搜索板块名称、简介或 FID…",
                        style = MaterialTheme.typography.bodySmall,
                        color = ForumColors.Meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = ForumColors.TextPrimary
                    ),
                    cursorBrush = SolidColor(ForumColors.Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = "清空搜索",
                        tint = ForumColors.Meta,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentForumsStrip(
    forums: List<Forum>,
    onForumClick: (Forum) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ForumColors.Surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "最近常逛",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = ForumColors.Strong
            )
        }
        LazyRow(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(forums, key = { "recent_${it.requestId}" }) { forum ->
                Surface(
                    onClick = { onForumClick(forum) },
                    shape = RoundedCornerShape(10.dp),
                    color = ForumColors.SurfaceMuted,
                    border = BorderStroke(1.dp, ForumColors.Divider)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ForumIcon(forum = forum, size = 20.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = forum.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = ForumColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = ForumColors.Divider, thickness = 1.dp)
    }
}

@Composable
private fun CategorySideRail(
    categories: List<ForumCategory>,
    selectedName: String,
    onCategoryClick: (ForumCategory) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .width(88.dp)
            .fillMaxHeight()
            .background(ForumColors.Page),
        contentPadding = PaddingValues(start = 8.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        items(categories, key = { "rail_${it.name}" }) { category ->
            val selected = category.name == selectedName
            val bgColor by animateColorAsState(
                targetValue = if (selected) ForumColors.Surface else ForumColors.Page,
                animationSpec = tween(180),
                label = "railBg"
            )
            val indicatorHeight by animateDpAsState(
                targetValue = if (selected) 24.dp else 0.dp,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "railInd"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(bgColor)
                    .clickable { onCategoryClick(category) }
                    .padding(vertical = 14.dp, horizontal = 5.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .height(indicatorHeight)
                            .clip(CircleShape)
                            .background(ForumColors.Accent)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = category.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) ForumColors.Accent else ForumColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryForumPane(
    category: ForumCategory,
    favoriteFids: Set<String>,
    onToggleFavorite: (Forum) -> Unit,
    onForumClick: (Forum) -> Unit,
    onForumLongClick: (Forum) -> Unit
) {
    if (category.forums.isEmpty()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(ForumColors.Page),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                EmptyStateView(
                    title = if (category.name == "我的收藏") "还没有收藏任何板块" else "该分类暂无板块",
                    subtitle = if (category.name == "我的收藏") "点击板块右侧星标即可加入收藏\n下拉可同步云端收藏，长按可加桌面" else "下拉可刷新板块列表",
                    icon = Icons.Outlined.StarOutline,
                    modifier = Modifier.fillParentMaxSize()
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ForumColors.Page),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        item(key = "cat_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                Text(
                    text = category.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ForumColors.TextPrimary
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${category.forums.size} 个板块 · 长按可加桌面",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    color = ForumColors.Meta
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = ForumColors.Divider)
            }
        }

        items(category.forums, key = { "forum_${category.name}_${it.requestId}" }) { forum ->
            ForumCardRow(
                forum = forum,
                isFavorite = forum.requestId in favoriteFids,
                onToggleFavorite = { onToggleFavorite(forum) },
                onClick = { onForumClick(forum) },
                onLongClick = { onForumLongClick(forum) },
                modifier = Modifier.animateItem()
            )
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SearchResultsPane(
    results: List<Forum>,
    favoriteFids: Set<String>,
    onToggleFavorite: (Forum) -> Unit,
    onForumClick: (Forum) -> Unit,
    onForumLongClick: (Forum) -> Unit
) {
    if (results.isEmpty()) {
        EmptyStateView(
            title = "没有找到匹配的板块",
            subtitle = "试试更换关键词，或者直接输入板块 FID",
            icon = Icons.Outlined.Forum
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ForumColors.Page),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "search_count") {
            Text(
                text = "找到 ${results.size} 个相关板块",
                style = MaterialTheme.typography.labelMedium,
                color = ForumColors.Meta,
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
            )
        }
        items(results, key = { "search_${it.requestId}" }) { forum ->
            ForumCardRow(
                forum = forum,
                isFavorite = forum.requestId in favoriteFids,
                onToggleFavorite = { onToggleFavorite(forum) },
                onClick = { onForumClick(forum) },
                onLongClick = { onForumLongClick(forum) },
                modifier = Modifier.animateItem()
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ForumCardRow(
    forum: Forum,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(10.dp),
        color = ForumColors.Surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ForumIcon(forum = forum, size = 36.dp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = forum.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ForumColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (forum.description.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = forum.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = ForumColors.Meta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            BouncyFavoriteButton(
                isFavorite = isFavorite,
                onClick = onToggleFavorite,
                iconSize = 20.dp
            )
        }
    }
}
