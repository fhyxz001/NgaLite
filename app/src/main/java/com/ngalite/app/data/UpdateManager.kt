package com.ngalite.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 应用更新管理器：通过 GitHub Releases API 检查新版本，托管式后台下载（支持取消与跨页面保持）并安装 APK。
 */
object UpdateManager {

    private val releaseApiMirrors = listOf(
        "https://api.github.com/repos/fhyxz001/NgaLite/releases/latest"
    )

    /** 更新检查结果 */
    data class UpdateResult(
        val hasUpdate: Boolean,
        val latestVersion: String,
        val downloadUrl: String?,
        val message: String
    )

    /** 应用级下载状态，切换页面不会中断下载 */
    sealed interface DownloadState {
        data object Idle : DownloadState
        /** [progress] 为 0..100；服务端未返回 Content-Length 时为 null（不确定进度） */
        data class Downloading(val progress: Int?) : DownloadState
        data class ReadyToInstall(val file: File) : DownloadState
        data class Failed(val message: String) : DownloadState
    }

    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    @Volatile
    private var downloadJob: Job? = null

    @Volatile
    private var activeCall: Call? = null

    private val client by lazy {
        NgaApi.sharedClientBuilder().build()
    }

    private val downloadClient by lazy {
        NgaApi.sharedClientBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /** 检查最新版本，与当前版本比较 */
    suspend fun checkUpdate(currentVersion: String): UpdateResult = withContext(Dispatchers.IO) {
        var lastError = "检查更新失败"
        for (apiUrl in releaseApiMirrors) {
            try {
                val req = Request.Builder()
                    .url(apiUrl)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "NgaLite")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = "检查更新失败 (HTTP ${resp.code})"
                        return@use
                    }
                    val body = resp.body?.string()
                    if (body.isNullOrBlank()) {
                        lastError = "检查更新失败：响应为空"
                        return@use
                    }
                    val json = JSONObject(body)
                    val tagName = json.optString("tag_name", "").removePrefix("v").trim()
                    if (tagName.isBlank()) {
                        lastError = "检查更新失败：无法解析版本号"
                        return@use
                    }
                    var downloadUrl: String? = null
                    val assets = json.optJSONArray("assets")
                    if (assets != null && assets.length() > 0) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i)
                            val name = asset?.optString("name", "") ?: ""
                            if (name.endsWith(".apk")) {
                                val rawUrl = asset.optString("browser_download_url")
                                if (rawUrl.isNotBlank()) downloadUrl = rawUrl
                                break
                            }
                        }
                    }
                    val hasUpdate = compareVersions(tagName, currentVersion) > 0
                    return@withContext if (hasUpdate) {
                        UpdateResult(true, tagName, downloadUrl, "发现新版本 v$tagName")
                    } else {
                        UpdateResult(false, tagName, null, "当前已是最新版本")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = "检查更新失败：${e.message}"
            }
        }
        UpdateResult(false, currentVersion, null, "${lastError}，挂梯子试试")
    }

    /** 启动应用级 APK 下载，切走设置页不会中断，可通过 [cancelDownload] 取消。 */
    fun startDownload(context: Context, url: String) {
        if (_downloadState.value is DownloadState.Downloading) return
        val appContext = context.applicationContext
        _downloadState.value = DownloadState.Downloading(progress = null)
        downloadJob = updateScope.launch {
            try {
                val file = downloadApkInternal(appContext, url) { progress ->
                    _downloadState.value = DownloadState.Downloading(progress)
                }
                _downloadState.value = DownloadState.ReadyToInstall(file)
            } catch (ce: CancellationException) {
                _downloadState.value = DownloadState.Idle
                throw ce
            } catch (e: Exception) {
                _downloadState.value = DownloadState.Failed(e.message ?: "下载失败，请稍后重试")
            } finally {
                activeCall = null
            }
        }
    }

    /** 取消正在进行的 APK 下载并清理临时文件。 */
    fun cancelDownload() {
        activeCall?.cancel()
        activeCall = null
        downloadJob?.cancel()
        downloadJob = null
        _downloadState.value = DownloadState.Idle
    }

    /** 重置已完成或失败的下载提示状态。 */
    fun resetDownloadState() {
        if (_downloadState.value !is DownloadState.Downloading) {
            _downloadState.value = DownloadState.Idle
        }
    }

    /** 下载 APK 到缓存目录（先写临时文件，完成后原子替换），兼容 externalCacheDir 为空的情况。 */
    private suspend fun downloadApkInternal(
        context: Context,
        url: String,
        onProgress: (Int?) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val cacheDir = context.externalCacheDir ?: context.cacheDir
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val tempFile = File(cacheDir, "ngalite_update.apk.tmp")
        val targetFile = File(cacheDir, "ngalite_update.apk")
        tempFile.delete()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "NgaLite")
            .build()
        val call = downloadClient.newCall(req)
        activeCall = call
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw RuntimeException("下载失败 (HTTP ${resp.code})")
                val body = resp.body ?: throw RuntimeException("下载失败：响应为空")
                val totalBytes = body.contentLength()
                onProgress(if (totalBytes > 0) 0 else null)
                tempFile.outputStream().use { output ->
                    val input = body.byteStream()
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    var totalRead = 0L
                    var lastPercent = -1
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        ensureActive()
                        output.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                        if (totalBytes > 0) {
                            val pct = ((totalRead * 100) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastPercent) {
                                lastPercent = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            targetFile
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    /** 检查是否已获得 Android 8.0+ 安装未知应用权限 */
    fun canInstallApk(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    /** 跳转系统「安装未知应用」授权页 */
    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /** 触发系统 APK 安装界面 */
    fun installApk(context: Context, file: File) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    /** 版本号比较：返回正数表示 v1 > v2，负数表示 v1 < v2，0 表示相等 */
    internal fun compareVersions(v1: String, v2: String): Int {
        val parts1 = v1.split(".").map { it.toIntOrNull() ?: 0 }
        val parts2 = v2.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val p1 = parts1.getOrElse(i) { 0 }
            val p2 = parts2.getOrElse(i) { 0 }
            if (p1 != p2) return p1 - p2
        }
        return 0
    }
}
