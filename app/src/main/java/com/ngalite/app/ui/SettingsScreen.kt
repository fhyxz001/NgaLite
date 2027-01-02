package com.ngalite.app.ui

import android.content.pm.PackageManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.ngalite.app.data.AppearanceStore
import com.ngalite.app.data.BaseConfig
import com.ngalite.app.data.CookieStore
import com.ngalite.app.data.FontScale
import com.ngalite.app.data.ThemeMode
import com.ngalite.app.data.ThreadRecordsStore
import com.ngalite.app.data.UpdateManager
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SettingsScreen(
    onBack: (() -> Unit)? = null,
    onLoginClick: () -> Unit = {},
    onRecordsClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val themeMode by AppearanceStore.themeMode.collectAsState()
    val fontScale by AppearanceStore.fontScale.collectAsState()
    val logged by CookieStore.isLoggedIn.collectAsState()
    val loggedAccount by CookieStore.accountName.collectAsState()
    val bookmarks by ThreadRecordsStore.bookmarks.collectAsState()
    val history by ThreadRecordsStore.history.collectAsState()
    val downloadState by UpdateManager.downloadState.collectAsState()

    var showLogin by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showCookieDialog by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }
    var cookieError by remember { mutableStateOf<String?>(null) }

    var baseDomain by remember { mutableStateOf(BaseConfig.domain()) }
    var showDomainDialog by remember { mutableStateOf(false) }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateManager.UpdateResult?>(null) }
    var pendingInstallFile by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(downloadState) {
        val ready = downloadState as? UpdateManager.DownloadState.ReadyToInstall ?: return@LaunchedEffect
        if (UpdateManager.canInstallApk(context)) {
            UpdateManager.installApk(context, ready.file)
            UpdateManager.resetDownloadState()
        } else {
            pendingInstallFile = ready.file
        }
    }

    val currentVersionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (_: PackageManager.NameNotFoundException) {
            ""
        }
    }

    fun triggerCheckUpdate() {
        if (isCheckingUpdate) return
        isCheckingUpdate = true
        scope.launch {
            val result = UpdateManager.checkUpdate(currentVersionName)
            updateResult = result
            isCheckingUpdate = false
        }
    }

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ForumColors.Page)
    ) {
        // 顶部标题栏
        Surface(color = ForumColors.Surface, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topInset + 14.dp, start = 16.dp, end = 16.dp, bottom = 12.dp)
            ) {
                NgaMasthead("设置", Modifier.fillMaxWidth(), trailing = "v$currentVersionName")
            }
        }
        HorizontalDivider(color = ForumColors.Divider, thickness = 1.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsSectionHeader("账号")
            AccountHeroCard(
                logged = logged,
                accountName = loggedAccount,
                onLoginPassword = { showLogin = true },
                onLoginWeb = onLoginClick,
                onPasteCookie = {
                    cookieInput = ""
                    cookieError = null
                    showCookieDialog = true
                },
                onLogout = { showLogoutConfirm = true }
            )

            // 阅读记录入口（打通收藏帖子与足迹）
            SettingsSectionHeader("阅读记录")
            SettingsGroupCard {
                SettingsRow(
                    icon = Icons.Outlined.Bookmarks,
                    iconTint = ForumColors.OwnerText,
                    title = "收藏帖子与浏览足迹",
                    subtitle = "${bookmarks.size} 收藏 · ${history.size} 足迹",
                    onClick = onRecordsClick
                )
            }

            // 外观与阅读
            SettingsSectionHeader("外观与阅读")
            SettingsGroupCard {
                IconChoiceRow(
                    icon = Icons.Default.DarkMode,
                    iconTint = ForumColors.Accent,
                    title = "主题模式",
                    items = ThemeMode.entries,
                    selectedItem = themeMode,
                    iconOf = {
                        when (it) {
                            ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                            ThemeMode.LIGHT -> Icons.Default.LightMode
                            ThemeMode.DARK -> Icons.Default.DarkMode
                        }
                    },
                    labelOf = { it.label },
                    onSelect = { AppearanceStore.setThemeMode(it) }
                )

                SettingsDivider()

                IconChoiceRow(
                    icon = Icons.Default.FormatSize,
                    iconTint = ForumColors.Link,
                    title = "阅读字号",
                    items = FontScale.entries,
                    selectedItem = fontScale,
                    iconOf = {
                        when (it) {
                            FontScale.COMPACT -> Icons.Default.TextDecrease
                            FontScale.NORMAL -> Icons.Default.FormatSize
                            FontScale.COMFORTABLE -> Icons.Default.TextIncrease
                            FontScale.LARGE -> Icons.Default.Title
                        }
                    },
                    labelOf = { it.label },
                    onSelect = { AppearanceStore.setFontScale(it) }
                )
            }

            // 通用配置
            SettingsSectionHeader("通用设置")
            SettingsGroupCard {
                SettingsRow(
                    icon = Icons.Default.Language,
                    iconTint = ForumColors.Link,
                    title = "服务器域名",
                    subtitle = "https://$baseDomain",
                    onClick = { showDomainDialog = true }
                )
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.Update,
                    iconTint = ForumColors.Accent,
                    title = "检查更新",
                    subtitle = when (val ds = downloadState) {
                        is UpdateManager.DownloadState.Downloading ->
                            ds.progress?.let { "正在后台下载 $it%" } ?: "正在后台下载…"
                        else -> "当前版本 v$currentVersionName"
                    },
                    onClick = { triggerCheckUpdate() },
                    trailing = {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = ForumColors.Accent
                            )
                        }
                    }
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showLogin) {
        LoginDialog(onDismiss = { showLogin = false })
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("退出登录") },
            text = { Text("确定要退出当前账号吗？退出后将清除本地登录凭证与网页登录会话。") },
            confirmButton = {
                TextButton(onClick = {
                    CookieStore.clear()
                    cookieInput = ""
                    showLogoutConfirm = false
                }) {
                    Text("退出", color = ForumColors.Hot, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showDomainDialog) {
        SingleChoiceDialog(
            title = "选择服务器域名",
            subtitle = if (logged) "切换服务器域名将退出当前登录账号，切换后需重新登录。" else null,
            options = BaseConfig.DOMAINS,
            selected = baseDomain,
            labelOf = { "https://$it" },
            onSelect = { domain ->
                if (domain != baseDomain) {
                    baseDomain = domain
                    BaseConfig.setDomain(domain)
                    CookieStore.clear()
                    cookieInput = ""
                }
                showDomainDialog = false
            },
            onDismiss = { showDomainDialog = false }
        )
    }

    if (showCookieDialog) {
        AlertDialog(
            onDismissRequest = { showCookieDialog = false },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("粘贴 Cookie") },
            text = {
                Column {
                    Text(
                        text = "请在下方粘贴从浏览器复制的 NGA Cookie 字符串（需包含 ngaPassportUid 与 ngaPassportCid）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ForumColors.Meta
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = cookieInput,
                        onValueChange = {
                            cookieInput = it
                            cookieError = null
                        },
                        label = { Text("Cookie 字符串") },
                        singleLine = false,
                        maxLines = 5,
                        isError = cookieError != null,
                        supportingText = cookieError?.let { err -> { Text(err) } },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!CookieStore.isValidCookieString(cookieInput)) {
                        cookieError = "未检测到有效的 ngaPassportUid / ngaPassportCid"
                        return@TextButton
                    }
                    CookieStore.save(cookieInput)
                    showCookieDialog = false
                }) { Text("保存", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showCookieDialog = false }) { Text("取消") }
            }
        )
    }

    updateResult?.let { result ->
        AlertDialog(
            onDismissRequest = { updateResult = null },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("检查更新") },
            text = {
                Column {
                    Text(
                        text = result.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (result.hasUpdate) ForumColors.Accent else ForumColors.TextPrimary
                    )
                    if (result.hasUpdate) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "当前版本：v$currentVersionName",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForumColors.Meta
                        )
                        Text(
                            text = "最新版本：v${result.latestVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForumColors.Meta
                        )
                    }
                }
            },
            confirmButton = {
                val downloadUrl = result.downloadUrl
                if (result.hasUpdate && downloadUrl != null) {
                    TextButton(onClick = {
                        updateResult = null
                        UpdateManager.startDownload(context, downloadUrl)
                    }) {
                        Text("立即更新", fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { updateResult = null }) { Text("关闭") }
            }
        )
    }

    val downloading = downloadState as? UpdateManager.DownloadState.Downloading
    if (downloading != null) {
        AlertDialog(
            onDismissRequest = {},
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("正在下载更新") },
            text = {
                Column {
                    val progress = downloading.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = ForumColors.Accent
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "${progress}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForumColors.Meta,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = ForumColors.Accent
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "正在下载安装包…",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForumColors.Meta,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { UpdateManager.cancelDownload() }) {
                    Text("取消下载", color = ForumColors.Hot)
                }
            }
        )
    }

    pendingInstallFile?.let { apkFile ->
        var canInstall by remember(apkFile) { mutableStateOf(UpdateManager.canInstallApk(context)) }
        LifecycleResumeEffect(apkFile) {
            canInstall = UpdateManager.canInstallApk(context)
            onPauseOrDispose { }
        }
        AlertDialog(
            onDismissRequest = {
                pendingInstallFile = null
                UpdateManager.resetDownloadState()
            },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text(if (canInstall) "安装更新" else "需要安装权限") },
            text = {
                Text(
                    if (canInstall) "权限已就绪，点击下方按钮立即安装新版本。"
                    else "安装包已下载完成，请先在系统设置中允许 NgaLite 安装未知来源应用，授权后返回点击安装。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (UpdateManager.canInstallApk(context)) {
                        UpdateManager.installApk(context, apkFile)
                        pendingInstallFile = null
                        UpdateManager.resetDownloadState()
                    } else {
                        UpdateManager.openInstallPermissionSettings(context)
                    }
                }) {
                    Text(
                        if (canInstall) "立即安装" else "前往授权",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingInstallFile = null
                    UpdateManager.resetDownloadState()
                }) { Text("稍后") }
            }
        )
    }

    val failed = downloadState as? UpdateManager.DownloadState.Failed
    if (failed != null) {
        AlertDialog(
            onDismissRequest = { UpdateManager.resetDownloadState() },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("下载失败") },
            text = {
                Text(
                    text = failed.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForumColors.Hot
                )
            },
            confirmButton = {
                TextButton(onClick = { UpdateManager.resetDownloadState() }) { Text("确定") }
            }
        )
    }
}

@Composable
private fun AccountHeroCard(
    logged: Boolean,
    accountName: String,
    onLoginPassword: () -> Unit,
    onLoginWeb: () -> Unit,
    onPasteCookie: () -> Unit,
    onLogout: () -> Unit
) {
    if (logged) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = ForumColors.Surface,
            border = BorderStroke(1.dp, ForumColors.Divider),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(ForumColors.Accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = accountName.ifBlank { "NGA 会员" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ForumColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(6.dp))
                        BadgePill(
                            text = "已登录",
                            containerColor = ForumColors.AccentSoft,
                            contentColor = ForumColors.Accent
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onLogout,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("退出", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    } else {
        SettingsGroupCard {
            SettingsRow(
                icon = Icons.AutoMirrored.Filled.Login,
                iconTint = ForumColors.Accent,
                title = "账号密码登录",
                onClick = onLoginPassword
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.Public,
                iconTint = ForumColors.Link,
                title = "网页快捷登录",
                onClick = onLoginWeb
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.ContentPaste,
                iconTint = ForumColors.OwnerText,
                title = "粘贴 Cookie 登录",
                onClick = onPasteCookie
            )
        }
    }
}

@Composable
private fun <T> IconChoiceRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    items: List<T>,
    selectedItem: T,
    iconOf: (T) -> ImageVector,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(icon = icon, tint = iconTint)
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            color = ForumColors.TextPrimary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEach { item ->
                val selected = item == selectedItem
                val bg by animateColorAsState(
                    targetValue = if (selected) ForumColors.Accent else ForumColors.SurfaceMuted,
                    animationSpec = tween(160),
                    label = "iconChoiceBg"
                )
                Surface(
                    onClick = { onSelect(item) },
                    shape = RoundedCornerShape(9.dp),
                    color = bg
                ) {
                    Box(
                        modifier = Modifier.size(36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = iconOf(item),
                            contentDescription = labelOf(item),
                            tint = if (selected) MaterialTheme.colorScheme.onPrimary else ForumColors.TextSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> SingleChoiceDialog(
    title: String,
    subtitle: String? = null,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = ForumColors.Hot
                    )
                    Spacer(Modifier.height(6.dp))
                }
                options.forEach { option ->
                    val isSelected = option == selected
                    Surface(
                        onClick = { onSelect(option) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) ForumColors.AccentSoft else ForumColors.SurfaceMuted,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = labelOf(option),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) ForumColors.Accent else ForumColors.TextPrimary
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = ForumColors.Accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun SettingsSectionHeader(text: String) {
    Row(
        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = ForumColors.Accent
        )
        Spacer(Modifier.width(12.dp))
        HorizontalDivider(Modifier.weight(1f), color = ForumColors.Divider)
    }
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = ForumColors.Surface,
        border = BorderStroke(1.dp, ForumColors.Divider)
    ) {
        Column {
            content()
        }
    }
}

@Composable
private fun SettingsIconBadge(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ForumColors.QuoteBg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(icon = icon, tint = iconTint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = ForumColors.TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = ForumColors.Meta
                )
            }
        }
        if (trailing != null) {
            trailing()
            Spacer(Modifier.width(6.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = ForumColors.Floor,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        color = ForumColors.Divider,
        modifier = Modifier.padding(start = 62.dp)
    )
}
