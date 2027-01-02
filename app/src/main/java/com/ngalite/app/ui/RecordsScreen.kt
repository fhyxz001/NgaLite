package com.ngalite.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ngalite.app.data.ThreadRecord
import com.ngalite.app.data.ThreadRecordsStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 阅读记录页：集中查看与管理「收藏帖子」及「浏览足迹」。
 */
@Composable
fun RecordsScreen(
    onBack: () -> Unit,
    onTopicClick: (tid: String, forumName: String, page: Int) -> Unit
) {
    val bookmarks by ThreadRecordsStore.bookmarks.collectAsState()
    val history by ThreadRecordsStore.history.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = 收藏帖子, 1 = 浏览足迹
    var showClearDialog by remember { mutableStateOf(false) }

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val currentList = if (selectedTab == 0) bookmarks else history

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ForumColors.Page)
    ) {
        Surface(
            color = ForumColors.Surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topInset + 4.dp, bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = ForumColors.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    NgaMasthead(
                        label = "阅读记录",
                        modifier = Modifier.weight(1f),
                        trailing = "${currentList.size} 条"
                    )
                    if (currentList.isNotEmpty()) {
                        IconButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = "清空当前列表",
                                tint = ForumColors.TextSecondary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    } else {
                        Spacer(Modifier.width(12.dp))
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RecordSegmentTab(
                        label = "收藏帖子",
                        count = bookmarks.size,
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    RecordSegmentTab(
                        label = "浏览足迹",
                        count = history.size,
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        HorizontalDivider(color = ForumColors.Divider, thickness = 1.dp)

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
            modifier = Modifier.weight(1f),
            label = "recordsTab"
        ) { tab ->
            val records = if (tab == 0) bookmarks else history
            if (records.isEmpty()) {
                EmptyStateView(
                    title = if (tab == 0) "还没有收藏任何帖子" else "暂无浏览足迹",
                    subtitle = if (tab == 0) "在帖子详情右上角点击星标即可收藏" else "阅读过的帖子会自动记录在这里",
                    icon = if (tab == 0) Icons.Outlined.BookmarkBorder else Icons.Outlined.History
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 10.dp,
                        bottom = 20.dp + bottomInset
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(records, key = { "${tab}_${it.tid}" }) { record ->
                        ThreadRecordCard(
                            record = record,
                            onClick = { onTopicClick(record.tid, record.forumName, record.page) },
                            onDelete = {
                                if (tab == 0) ThreadRecordsStore.removeBookmark(record.tid)
                                else ThreadRecordsStore.removeHistory(record.tid)
                            },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        val label = if (selectedTab == 0) "全部收藏帖子" else "全部浏览足迹"
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("清空确认") },
            text = { Text("确定要清空${label}吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    if (selectedTab == 0) ThreadRecordsStore.clearBookmarks()
                    else ThreadRecordsStore.clearHistory()
                    showClearDialog = false
                }) {
                    Text("清空", color = ForumColors.Hot, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun RecordSegmentTab(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (selected) ForumColors.Accent else ForumColors.SurfaceMuted,
        animationSpec = tween(160),
        label = "recordTabBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else ForumColors.TextSecondary,
        animationSpec = tween(160),
        label = "recordTabFg"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 9.dp, horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = fg
            )
            if (count > 0) {
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelSmall,
                    color = fg.copy(alpha = 0.82f)
                )
            }
        }
    }
}

@Composable
private fun ThreadRecordCard(
    record: ThreadRecord,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val formattedTime = remember(record.timestamp) {
        if (record.timestamp <= 0L) ""
        else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(record.timestamp))
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        color = ForumColors.Surface,
        border = BorderStroke(1.dp, ForumColors.Divider),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = record.title.ifBlank { "NGA 帖子 #${record.tid}" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ForumColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "移除记录",
                        tint = ForumColors.Meta,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (record.forumName.isNotBlank()) {
                    BadgePill(
                        text = record.forumName,
                        containerColor = ForumColors.LinkSoft,
                        contentColor = ForumColors.Link
                    )
                }
                if (record.page > 1) {
                    BadgePill(
                        text = "第 ${record.page} 页",
                        containerColor = ForumColors.AccentSoft,
                        contentColor = ForumColors.Accent
                    )
                }
                Text(
                    text = listOf(record.author, formattedTime)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = ForumColors.Meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
