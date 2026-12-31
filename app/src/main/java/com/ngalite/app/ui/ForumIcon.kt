package com.ngalite.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ngalite.app.NgaApp
import com.ngalite.app.data.Forum

/**
 * 全局缓存 assets/icons/ 目录下的文件名集合，避免每个图标项都扫描目录。
 */
private val forumIconCache: Set<String> by lazy {
    try {
        NgaApp.instance.assets.list("icons")?.toSet() ?: emptySet()
    } catch (_: Exception) {
        emptySet()
    }
}

fun forumIconExists(fid: String): Boolean = forumIconCache.contains("f${fid}.webp")

/** 板块印章：优先展示内置图标，否则在同一底框中显示首字。 */
@Composable
fun ForumIcon(
    forum: Forum,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(size * 0.20f)
    // 合集与主版面共用 fid，图标改用 stid 区分，避免张冠李戴
    val iconId = if (forum.isSubforum) forum.requestId else forum.fid
    val hasIcon = remember(iconId) { forumIconExists(iconId) }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (hasIcon) ForumColors.SurfaceMuted else ForumColors.OwnerBg)
            .border(1.dp, ForumColors.Divider, shape),
        contentAlignment = Alignment.Center
    ) {
        if (hasIcon) {
            coil.compose.AsyncImage(
                model = "file:///android_asset/icons/f$iconId.webp",
                contentDescription = forum.name,
                modifier = Modifier.size(size * 0.78f),
                contentScale = ContentScale.Fit
            )
        } else {
            Text(
                text = forum.name.trimStart().take(1).ifEmpty { "?" },
                fontSize = (size.value * 0.45f).sp,
                fontWeight = FontWeight.Bold,
                color = ForumColors.OwnerText,
                maxLines = 1
            )
        }
    }
}
