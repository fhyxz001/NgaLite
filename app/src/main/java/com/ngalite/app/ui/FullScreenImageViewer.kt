package com.ngalite.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.ngalite.app.data.ExportManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * 全屏图片查看器：
 * - 支持左右滑动切换（1x 缩放或放大拖到左右边缘时无缝衔接 HorizontalPager）
 * - 支持按双指中心跟手捏合缩放、双击围绕点击位置放大/还原、放大后拖拽
 * - 支持加载/失败重试，保存原图直接写入原始字节（保留 GIF 动图与 PNG 透明通道）
 */
@Composable
fun FullScreenImageViewer(
    images: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit
) {
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, images.lastIndex)
    ) { images.size }
    var isSaving by remember { mutableStateOf(false) }
    var pendingSaveUrl by remember { mutableStateOf<String?>(null) }
    var hudVisible by remember { mutableStateOf(true) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val url = pendingSaveUrl
        pendingSaveUrl = null
        if (granted && url != null) {
            scope.launch { saveOriginalImageToGallery(context, url) { isSaving = it } }
        } else {
            toast(context, "需要存储权限才能保存图片")
        }
    }

    fun requestSave(url: String) {
        if (isSaving) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            scope.launch { saveOriginalImageToGallery(context, url) { isSaving = it } }
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                scope.launch { saveOriginalImageToGallery(context, url) { isSaving = it } }
            } else {
                pendingSaveUrl = url
                permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                ZoomableImagePage(
                    imageUrl = images[page],
                    contentDescription = "图片 ${page + 1}/${images.size}",
                    onSingleTapUnzoomed = onDismiss,
                    onToggleHud = { hudVisible = !hudVisible }
                )
            }

            // 顶部透明 HUD：关闭按钮 + 页码胶囊
            AnimatedVisibility(
                visible = hudVisible,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.68f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (images.size > 1) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.Black.copy(alpha = 0.68f))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${pagerState.currentPage + 1} / ${images.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    } else {
                        Spacer(Modifier.size(48.dp))
                    }

                    Spacer(Modifier.size(48.dp))
                }
            }

            // 底部保存原图胶囊（黑色画布固定深棕与浅金）
            val saveInk = Color(0xFFFFE29E)
            AnimatedVisibility(
                visible = hudVisible || isSaving,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp)
            ) {
                Surface(
                    onClick = { requestSave(images[pagerState.currentPage]) },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF553922),
                    contentColor = saveInk
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                color = saveInk,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "正在保存…",
                                style = MaterialTheme.typography.labelMedium,
                                color = saveInk
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.FileDownload,
                                contentDescription = "保存图片",
                                tint = saveInk,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "保存原图",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = saveInk
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImagePage(
    imageUrl: String,
    contentDescription: String,
    onSingleTapUnzoomed: () -> Unit,
    onToggleHud: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scaleAnim = remember(imageUrl) { Animatable(1f) }
    val offsetAnim = remember(imageUrl) { Animatable(Offset.Zero, Offset.VectorConverter) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var retryNonce by remember(imageUrl) { mutableIntStateOf(0) }

    fun maxOffsetFor(targetScale: Float): Offset {
        if (targetScale <= 1f || containerSize.width == 0 || containerSize.height == 0) {
            return Offset.Zero
        }
        return Offset(
            x = containerSize.width * (targetScale - 1f) / 2f,
            y = containerSize.height * (targetScale - 1f) / 2f
        )
    }

    fun clampOffset(target: Offset, targetScale: Float): Offset {
        val max = maxOffsetFor(targetScale)
        return Offset(
            x = target.x.coerceIn(-max.x, max.x),
            y = target.y.coerceIn(-max.y, max.y)
        )
    }

    val request = remember(imageUrl, retryNonce) {
        ImageRequest.Builder(context)
            .data(imageUrl)
            .setParameter("retry", retryNonce)
            .apply {
                if (retryNonce > 0) {
                    diskCachePolicy(coil.request.CachePolicy.WRITE_ONLY)
                    memoryCachePolicy(coil.request.CachePolicy.WRITE_ONLY)
                }
            }
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(imageUrl) {
                detectTapGestures(
                    onTap = {
                        if (scaleAnim.value > 1.05f) {
                            onToggleHud()
                        } else {
                            onSingleTapUnzoomed()
                        }
                    },
                    onDoubleTap = { tapPos ->
                        scope.launch {
                            if (scaleAnim.value > 1.2f) {
                                launch { scaleAnim.animateTo(1f, tween(220)) }
                                launch { offsetAnim.animateTo(Offset.Zero, tween(220)) }
                            } else {
                                val targetScale = 2.5f
                                val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                                val focusDelta = (center - tapPos) * (targetScale - 1f)
                                val targetOffset = clampOffset(focusDelta, targetScale)
                                launch { scaleAnim.animateTo(targetScale, tween(220)) }
                                launch { offsetAnim.animateTo(targetOffset, tween(220)) }
                            }
                        }
                    }
                )
            }
            .pointerInput(imageUrl) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val currentScale = scaleAnim.value
                        val currentOffset = offsetAnim.value

                        if (pressedCount > 1 || zoomChange != 1f) {
                            // 双指捏合：按双指中心跟手缩放，无弹簧延迟
                            val newScale = (currentScale * zoomChange).coerceIn(1f, 4.5f)
                            val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                            val rawCentroid = event.calculateCentroid(useCurrent = true)
                            val centroid = if (rawCentroid == Offset.Unspecified) center else rawCentroid
                            val scaleRatio = newScale / currentScale
                            val adjusted = if (newScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                val pivotOffset = (currentOffset - (centroid - center)) * scaleRatio + (centroid - center)
                                clampOffset(pivotOffset + panChange, newScale)
                            }
                            scope.launch {
                                scaleAnim.snapTo(newScale)
                                offsetAnim.snapTo(adjusted)
                            }
                            event.changes.forEach { it.consume() }
                        } else if (currentScale > 1.02f && panChange != Offset.Zero) {
                            // 放大后单指拖动：已达左右边界且继续同向横滑时放行给 HorizontalPager 切图
                            val max = maxOffsetFor(currentScale)
                            val atLeftEdge = currentOffset.x >= max.x - 1f
                            val atRightEdge = currentOffset.x <= -max.x + 1f
                            val mostlyHorizontal = abs(panChange.x) > abs(panChange.y) * 1.25f
                            val handoffToPager = mostlyHorizontal &&
                                ((atLeftEdge && panChange.x > 0f) || (atRightEdge && panChange.x < 0f))
                            if (!handoffToPager) {
                                val nextOffset = clampOffset(currentOffset + panChange, currentScale)
                                scope.launch { offsetAnim.snapTo(nextOffset) }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                    translationX = offsetAnim.value.x
                    translationY = offsetAnim.value.y
                },
            contentScale = ContentScale.Fit,
            loading = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(32.dp)
                    )
                }
            },
            error = {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable { retryNonce++ }
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.BrokenImage,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "图片加载失败，点击重试",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        )
    }
}

private fun toast(context: Context, msg: String) {
    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
}

private suspend fun saveOriginalImageToGallery(
    context: Context,
    url: String,
    onSavingChange: (Boolean) -> Unit
) {
    onSavingChange(true)
    try {
        val appContext = context.applicationContext
        val downloaded = ExportManager.downloadOriginalImage(url)
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val name = "ngalite_$ts.${downloaded.extension}"
        val location = withContext(Dispatchers.IO) {
            ExportManager.saveImageBytesToGallery(appContext, name, downloaded.bytes, downloaded.mimeType)
        }
        toast(appContext, "原图已保存到相册 $location")
    } catch (e: Exception) {
        toast(context.applicationContext, "保存失败: ${e.message}")
    } finally {
        onSavingChange(false)
    }
}
