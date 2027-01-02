package com.ngalite.app.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.zxing.BarcodeFormat
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 帖子导出与图片保存管理器：
 * - 纯文本：整理主楼与回复写入剪贴板
 * - 长图：内联本地表情与站内图片后用 WebView 渲染并按安全尺寸上限截图，保存到相册
 * - 原图：按原始字节与格式保存至相册，保留 GIF 动图与 PNG 透明通道
 */
object ExportManager {

    private const val TEMPLATE_ASSET = "article_export_template.html"
    private const val EXPORT_DIR = "NgaLite"
    private const val EXPORT_DPI = 200f
    private const val MAX_INLINE_IMAGE_BYTES = 8 * 1024 * 1024
    private const val MAX_BITMAP_WIDTH = 2400
    private const val MAX_BITMAP_HEIGHT = 16_384
    private const val MAX_BITMAP_PIXELS = 24_000_000L

    /** 与图片模板的纸张外底保持一致，避免位图边缘露出异色。 */
    private const val EXPORT_PAGE_COLOR = "#EDE5D4"

    private val imageClient by lazy {
        NgaApi.sharedClientBuilder().build()
    }

    /** 缓存本地表情 WebP 的 data URL，避免重复读取 assets */
    private val emojiDataUrlCache = ConcurrentHashMap<String, String>()

    /**
     * 导出内容快照：显式区分主楼与回复列表，避免第 2 页起导出时把回复误标为主楼。
     *
     * @param totalReplies 帖子真实回复总数（未知时传 -1）
     */
    data class ExportContent(
        val title: String,
        val originalPost: Post?,
        val replies: List<Post>,
        val url: String = "",
        val page: Int = 1,
        val totalReplies: Int = -1,
    )

    /** 原图下载结果（保留原始格式与字节） */
    data class DownloadedImage(
        val bytes: ByteArray,
        val mimeType: String,
        val extension: String,
    )

    // ---- HTML 构建 ----

    fun buildExportHtml(
        context: Context,
        content: ExportContent,
        withSharePreview: Boolean = false,
        forImage: Boolean = false,
    ): String {
        val template = context.assets.open(TEMPLATE_ASSET).use { stream ->
            stream.bufferedReader().use { it.readText() }
        }
        return renderTemplate(context, template, content, withSharePreview, forImage)
    }

    private fun buildSharePreviewHtml(title: String): String {
        val safeTitle = escapeHtml(title).ifBlank { "NGA 帖子" }
        return """
            <div class="share-preview">
                <div class="preview-top">
                    <span class="preview-top-hint"><span class="down-arrow">▼</span> 展开本帖正文</span>
                </div>
                <div class="preview-hero">
                    <span class="preview-title">$safeTitle</span>
                </div>
                <div class="preview-bottom">
                    <span class="preview-bottom-decor">NGA 原帖 · 长按图片可查看全文详情</span>
                </div>
            </div>
        """.trimIndent()
    }

    private fun renderTemplate(
        context: Context,
        template: String,
        content: ExportContent,
        withSharePreview: Boolean = false,
        forImage: Boolean = false,
    ): String {
        val mainPostHtml = content.originalPost?.let { buildMainPostHtml(context, it, forImage) }.orEmpty()
        val repliesHtml = if (content.replies.isNotEmpty()) {
            buildRepliesHtml(context, content.replies, content.totalReplies, content.page)
        } else ""

        val exportedDate = "导出日期：" +
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val qrCodeHtml = buildQrCodeHtml(content.url)
        val previewHeaderHtml = if (withSharePreview) buildSharePreviewHtml(content.title) else ""
        val bodyClass = buildList {
            if (withSharePreview) add("has-share-preview")
            if (forImage) add("image-export")
        }.joinToString(" ")
        val masthead = if (forImage) {
            val tid = Regex("[?&]tid=([0-9]+)(?:[&#]|$)").find(content.url)?.groupValues?.get(1)
            val number = tid?.let { "<span class=\"thread-id\">#$it</span>" }.orEmpty()
            val section = if (content.originalPost != null) "主楼" else "第 ${content.page} 页回复"
            """<header class="masthead"><b>NGA</b><span>玩家社区　/　$section</span>$number</header>"""
        } else ""
        return template
            .replace("{{masthead}}", masthead)
            .replace("{{bodyClass}}", bodyClass)
            .replace("{{previewHeaderHtml}}", previewHeaderHtml)
            .replace("{{title}}", escapeHtml(content.title))
            .replace("{{mainPostHtml}}", mainPostHtml)
            .replace("{{repliesHtml}}", repliesHtml)
            .replace("{{exportedDate}}", escapeHtml(exportedDate))
            .replace("{{qrCodeHtml}}", qrCodeHtml)
    }

    /** 生成帖子链接的二维码 HTML，微信可长按扫码识别 */
    private fun buildQrCodeHtml(url: String): String {
        if (url.isBlank()) return ""
        val dataUrl = try {
            generateQrCodeDataUrl(url, sizePx = 200)
        } catch (_: Exception) {
            return ""
        }
        return """
            <div class="export-qrcode">
                <img src="$dataUrl" alt="扫码访问原帖" />
                <span class="export-qrcode-tip">扫码查看原帖</span>
            </div>
        """.trimIndent()
    }

    /** 使用 ZXing 生成二维码，并返回 PNG base64 data URL */
    private fun generateQrCodeDataUrl(content: String, sizePx: Int): String {
        val writer = QRCodeWriter()
        val bitMatrix: BitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val rowOffset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[rowOffset + x] = if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        val bytes = stream.toByteArray()
        bitmap.recycle()
        val base64 = Base64.getEncoder().encodeToString(bytes)
        return "data:image/png;base64,$base64"
    }

    /** 读取本地打包的 WebP 表情并转为 data URL，避免外链裂图 */
    private fun resolveLocalEmojiDataUrl(context: Context, folder: String, name: String): String? {
        val key = "$folder/$name"
        emojiDataUrlCache[key]?.let { return it.takeIf { v -> v.isNotEmpty() } }
        val dataUrl = runCatching {
            context.assets.open("$key.webp").use { stream ->
                val bytes = stream.readBytes()
                if (bytes.isEmpty()) "" else "data:image/webp;base64,${Base64.getEncoder().encodeToString(bytes)}"
            }
        }.getOrDefault("")
        emojiDataUrlCache[key] = dataUrl
        return dataUrl.takeIf { it.isNotEmpty() }
    }

    /** 主楼完整渲染：保留富文本、图片、引用、折叠块与本地表情 */
    private fun buildMainPostHtml(context: Context, post: Post, forImage: Boolean): String {
        val imageCount = if (forImage) post.contentNodes.count { it is ContentNode.Image } else 0
        val imageInfo = if (imageCount > 0) """<span class="image-count">$imageCount 张配图</span>""" else ""
        val contentHtml = post.contentNodes.joinToString("") { nodeToHtml(context, it) }
        val likesHtml = if (post.likes.isNotBlank() && post.likes != "0") {
            """<span class="post-likes">赞 ${escapeHtml(post.likes)}</span>"""
        } else ""
        val author = escapeHtml(post.author.ifBlank { "匿名" })
        return """
        |<div class="post-main">
        |    <div class="post-head">
        |        <div class="post-head-left">
        |            <span class="post-author">$author</span>
        |            <span class="post-lz">楼主</span>
        |            $likesHtml
        |        </div>
        |        <span class="post-date">${escapeHtml(post.date)}</span>$imageInfo
        |    </div>
        |    <div class="post-content">$contentHtml</div>
        |</div>
        """.trimMargin()
    }

    private fun buildAvatarHtml(avatarUrl: String, author: String): String {
        if (avatarUrl.isNotBlank()) {
            return """<img class="reply-avatar" src="${escapeHtml(avatarUrl)}" alt="" />"""
        }
        val letter = escapeHtml(author.trim().take(1).ifBlank { "?" })
        return """<span class="reply-avatar reply-avatar-fallback">$letter</span>"""
    }

    private fun buildRepliesHtml(
        context: Context,
        replies: List<Post>,
        totalReplies: Int = -1,
        page: Int = 1
    ): String {
        val lines = replies.mapIndexed { index, post ->
            val body = post.contentNodes.joinToString("") { node -> replyNodeToHtml(context, node) }
            val author = escapeHtml(post.author.ifBlank { "匿名" })
            val date = escapeHtml(post.date)
            val floor = escapeHtml(post.floor.ifBlank { "${index + 1}#" })
            val avatarHtml = buildAvatarHtml(post.avatarUrl, post.author)
            val likesHtml = if (post.likes.isNotBlank() && post.likes != "0") {
                """<span class="reply-likes">赞 ${escapeHtml(post.likes)}</span>"""
            } else ""
            """
            |<div class="reply-line">
            |    $avatarHtml
            |    <div class="reply-main">
            |        <div class="reply-head">
            |            <span class="reply-author">$author</span>
            |            <span class="reply-date">$date</span>
            |            $likesHtml
            |            <span class="reply-floor">$floor</span>
            |        </div>
            |        <div class="reply-body">$body</div>
            |    </div>
            |</div>
            """.trimMargin()
        }.joinToString("\n")
        val truncated = totalReplies > replies.size
        val titleText = when {
            page > 1 -> "第 $page 页回复"
            truncated -> "回复"
            else -> "全部回复"
        }
        val countText = if (truncated) "共 $totalReplies 条 · 显示 ${replies.size} 条" else "${replies.size} 条"
        return """
        |<div class="replies-section">
        |    <div class="replies-title"><span>$titleText</span><span>$countText</span></div>
        |    $lines
        |</div>
        """.trimMargin()
    }

    private fun nodeToHtml(context: Context, node: ContentNode): String = when (node) {
        is ContentNode.Text -> {
            if (node.text.isBlank()) ""
            else "<p>${escapeHtml(node.text).replace("\n", "<br>")}</p>"
        }
        is ContentNode.Image -> {
            "<img src=\"${escapeHtml(node.url)}\" alt=\"图片\" />"
        }
        is ContentNode.Quote -> {
            val body = escapeHtml(node.content).replace("\n", "<br>")
            "<blockquote><span class=\"quote-label\">引用</span>$body</blockquote>"
        }
        is ContentNode.Collapse -> {
            val label = escapeHtml(node.title.ifBlank { "折叠内容" })
            val body = escapeHtml(node.content).replace("\n", "<br>")
            "<blockquote><span class=\"quote-label\">折叠 · $label</span>$body</blockquote>"
        }
        is ContentNode.Link -> {
            "<a href=\"${escapeHtml(node.url)}\">${escapeHtml(node.label)}</a>"
        }
        is ContentNode.Emoji -> {
            val dataUrl = resolveLocalEmojiDataUrl(context, node.folder, node.name)
            if (dataUrl != null) {
                "<img src=\"$dataUrl\" alt=\"[${escapeHtml(node.name)}]\" class=\"emoji\" />"
            } else {
                escapeHtml("[${node.name}]")
            }
        }
    }

    private fun replyNodeToHtml(context: Context, node: ContentNode): String = when (node) {
        is ContentNode.Text -> {
            val text = node.text.trim()
            if (text.isBlank()) "" else escapeHtml(text).replace("\n", "<br>")
        }
        is ContentNode.Image -> "<img class=\"reply-img\" src=\"${escapeHtml(node.url)}\" alt=\"图片\" />"
        is ContentNode.Quote -> "<span class=\"reply-quote\">「${escapeHtml(node.content.trim())}」</span>"
        is ContentNode.Collapse ->
            "<span class=\"reply-quote\">【${escapeHtml(node.title)}】${escapeHtml(node.content.trim())}</span>"
        is ContentNode.Link -> "<a href=\"${escapeHtml(node.url)}\">${escapeHtml(node.label)}</a>"
        is ContentNode.Emoji -> {
            val dataUrl = resolveLocalEmojiDataUrl(context, node.folder, node.name)
            if (dataUrl != null) {
                "<img class=\"reply-emoji\" src=\"$dataUrl\" alt=\"[${escapeHtml(node.name)}]\" />"
            } else {
                escapeHtml("[${node.name}]")
            }
        }
    }

    // ---- 纯文本导出 ----

    /** 生成纯文本（用于复制文本），显式区分主楼与回复，避免第 2 页起错标主楼 */
    fun convertToPlainText(content: ExportContent): String {
        val sb = StringBuilder()
        if (content.title.isNotBlank()) {
            sb.append(content.title).append("\n\n")
        }

        val mainPost = content.originalPost
        if (mainPost != null) {
            val likesStr = if (mainPost.likes.isNotBlank() && mainPost.likes != "0") " 赞 ${mainPost.likes} " else " "
            sb.append(mainPost.floor).append(" ")
                .append(mainPost.author.ifBlank { "匿名" }).append("（").append(mainPost.date).append(likesStr).append("）\n\n")
            sb.append(postToPlainText(mainPost)).append("\n\n")
        }

        if (content.replies.isNotEmpty()) {
            sb.append(if (content.page > 1) "第 ${content.page} 页回复\n" else "回复\n")
            content.replies.forEachIndexed { index, post ->
                val floor = post.floor.ifBlank { "${index + 1}#" }
                val author = post.author.ifBlank { "匿名" }
                sb.append(floor).append(" ").append(author).append("：")
                    .append(postToPlainText(post)).append("\n")
            }
        }
        return sb.toString().trimEnd()
    }

    /** 将单条楼层正文转为纯文本（用于复制单楼） */
    fun postToPlainText(post: Post): String {
        val sb = StringBuilder()
        post.contentNodes.forEach { node ->
            when (node) {
                is ContentNode.Text -> if (node.text.isNotBlank()) sb.append(node.text.trim()).append("\n")
                is ContentNode.Image -> sb.append("[图片] ").append(node.url).append("\n")
                is ContentNode.Quote -> sb.append("「").append(node.content.trim()).append("」\n")
                is ContentNode.Collapse -> sb.append("【").append(node.title).append("】\n")
                    .append(node.content.trim()).append("\n")
                is ContentNode.Link -> {
                    if (node.label == node.url) sb.append(node.url)
                    else sb.append(node.label).append(" (").append(node.url).append(")")
                    sb.append("\n")
                }
                is ContentNode.Emoji -> sb.append("[").append(node.name).append("]")
            }
        }
        return sb.toString().trim()
    }

    // ---- 工具方法 ----

    fun escapeHtml(text: String): String = buildString(text.length) {
        text.forEach { c ->
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#x27;")
                else -> append(c)
            }
        }
    }

    fun buildFileName(title: String, extension: String): String {
        val safeTitle = sanitizeFileName(title).ifBlank { "NGA帖子" }
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val ext = extension.trimStart('.')
        return "ngalite_${safeTitle}_$ts.$ext"
    }

    private fun sanitizeFileName(text: String): String = text.trim()
        .replace(Regex("\\s+"), "_")
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("_+"), "_")
        .trim('_')
        .take(40)

    // ---- 图片内联与原图下载 ----

    /**
     * 将 HTML 中的图片并行下载并内联为 data URL（限制并发 4 与单图 8MB，防止 OOM），
     * 仅对 NGA 站内/图床域名携带 Cookie 与 Referer，杜绝凭证泄露到第三方站点。
     */
    suspend fun inlineImagesInHtml(html: String, cookie: String): String = withContext(Dispatchers.IO) {
        val document = Jsoup.parse(html)
        val images = document.select("img")
        if (images.isEmpty()) return@withContext html
        val semaphore = Semaphore(4)
        images.map { img ->
            val src = img.attr("src")
            async {
                if (src.isNotBlank() && !src.startsWith("data:")) {
                    semaphore.withPermit {
                        runCatching { fetchImageAsDataUrl(src, cookie) }
                            .onSuccess { img.attr("src", it) }
                    }
                }
            }
        }.awaitAll()
        document.outerHtml()
    }

    /** 下载原图字节并识别真实 MIME 与扩展名（保留 GIF 动图与 PNG 透明通道） */
    suspend fun downloadOriginalImage(url: String): DownloadedImage = withContext(Dispatchers.IO) {
        val parsed = url.toHttpUrlOrNull() ?: throw IllegalArgumentException("无效的图片地址")
        val builder = Request.Builder()
            .url(parsed)
            .header("User-Agent", NgaApi.UA)
        if (NgaApi.isNgaHost(parsed.host)) {
            builder.header("Referer", "${BaseConfig.baseUrl}/")
        }
        imageClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
            val bytes = resp.body?.bytes() ?: throw RuntimeException("图片内容为空")
            if (bytes.isEmpty()) throw RuntimeException("图片内容为空")
            val mime = detectImageMime(bytes, resp.header("Content-Type"), url)
            val ext = mimeToExtension(mime)
            DownloadedImage(bytes = bytes, mimeType = mime, extension = ext)
        }
    }

    private fun fetchImageAsDataUrl(url: String, cookie: String): String {
        val parsed = url.toHttpUrlOrNull() ?: throw IllegalArgumentException("无效图片地址")
        val builder = Request.Builder()
            .url(parsed)
            .header("User-Agent", NgaApi.UA)
        if (NgaApi.isNgaHost(parsed.host)) {
            if (cookie.isNotBlank()) builder.header("Cookie", cookie)
            builder.header("Referer", "${BaseConfig.baseUrl}/")
        }
        imageClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
            val contentLength = resp.body?.contentLength() ?: -1L
            if (contentLength > MAX_INLINE_IMAGE_BYTES) throw RuntimeException("图片过大，跳过内联")
            val bytes = resp.body?.bytes() ?: throw RuntimeException("图片内容为空")
            if (bytes.size > MAX_INLINE_IMAGE_BYTES) throw RuntimeException("图片过大，跳过内联")
            val mime = detectImageMime(bytes, resp.header("Content-Type"), url)
            val base64 = Base64.getEncoder().encodeToString(bytes)
            return "data:$mime;base64,$base64"
        }
    }

    private fun detectImageMime(bytes: ByteArray, headerContentType: String?, url: String): String {
        if (bytes.size >= 6 && bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()) {
            return "image/gif"
        }
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) {
            return "image/png"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        ) {
            return "image/jpeg"
        }
        val fromHeader = headerContentType
            ?.substringBefore(';')?.trim()
            ?.takeIf { it.startsWith("image/", ignoreCase = true) }
        if (fromHeader != null) return fromHeader.lowercase()
        return guessImageMime(url)
    }

    private fun mimeToExtension(mime: String): String = when (mime.lowercase()) {
        "image/gif" -> "gif"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/bmp" -> "bmp"
        else -> "jpg"
    }

    private fun guessImageMime(url: String): String {
        val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            else -> "image/jpeg"
        }
    }

    // ---- 保存到相册 ----

    fun saveImageBytesToGallery(
        context: Context,
        displayName: String,
        bytes: ByteArray,
        mimeType: String
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/$EXPORT_DIR")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法创建图片文件")
            return try {
                resolver.openOutputStream(uri)?.use { os ->
                    os.write(bytes)
                    os.flush()
                } ?: throw IllegalStateException("无法打开图片文件")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "$EXPORT_DIR/$displayName"
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), EXPORT_DIR)
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建图片目录")
        val file = File(dir, displayName)
        file.writeBytes(bytes)
        return file.absolutePath
    }

    fun saveBitmapToGallery(context: Context, displayName: String, bitmap: Bitmap): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/$EXPORT_DIR")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法创建图片文件")
            return try {
                resolver.openOutputStream(uri)?.use { os ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, os)) {
                        throw IllegalStateException("图片编码失败")
                    }
                } ?: throw IllegalStateException("无法打开图片文件")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "$EXPORT_DIR/$displayName"
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), EXPORT_DIR)
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建图片目录")
        val file = File(dir, displayName)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return file.absolutePath
    }

    // ---- 长图渲染（WebView 截图，带最大尺寸与像素上限防 OOM） ----

    suspend fun renderHtmlToBitmap(
        context: Context,
        html: String,
        timeoutMs: Long = 15_000L,
    ): Bitmap = withContext(Dispatchers.Main) {
        val appContext = context.applicationContext
        suspendCancellableCoroutine { cont ->
            val webView = WebView(appContext).apply {
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                settings.useWideViewPort = true
                settings.allowFileAccess = false
                setBackgroundColor(Color.parseColor(EXPORT_PAGE_COLOR))
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
            }
            val handler = Handler(Looper.getMainLooper())
            val viewportWidth = appContext.resources.displayMetrics.widthPixels.coerceAtLeast(360)
            var finished = false
            var timeoutRunnable = Runnable {}

            fun fail(error: Throwable) {
                if (finished) return
                finished = true
                handler.removeCallbacks(timeoutRunnable)
                runCatching { webView.stopLoading() }
                runCatching { webView.destroy() }
                if (cont.isActive) cont.resumeWithException(error)
            }

            fun finish(contentHeightPx: Int) {
                if (finished) return
                finished = true
                handler.removeCallbacks(timeoutRunnable)
                try {
                    val safeHeight = contentHeightPx.coerceAtLeast(1)
                    measureAndLayout(webView, viewportWidth, safeHeight)
                    val density = appContext.resources.displayMetrics.densityDpi.coerceAtLeast(1).toFloat()
                    val desiredScale = (EXPORT_DPI / density).coerceAtLeast(1f)
                    val maxScaleByWidth = MAX_BITMAP_WIDTH.toFloat() / viewportWidth.toFloat()
                    val maxScaleByHeight = MAX_BITMAP_HEIGHT.toFloat() / safeHeight.toFloat()
                    val maxScaleByPixels = sqrt(
                        MAX_BITMAP_PIXELS.toDouble() / (viewportWidth.toDouble() * safeHeight.toDouble())
                    ).toFloat()
                    val scale = minOf(desiredScale, maxScaleByWidth, maxScaleByHeight, maxScaleByPixels)
                        .coerceAtLeast(0.25f)
                    val bitmapWidth = (viewportWidth * scale).roundToInt().coerceIn(1, MAX_BITMAP_WIDTH)
                    val bitmapHeight = (safeHeight * scale).roundToInt().coerceIn(1, MAX_BITMAP_HEIGHT)
                    val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.parseColor(EXPORT_PAGE_COLOR))
                    canvas.scale(
                        bitmapWidth.toFloat() / viewportWidth.toFloat(),
                        bitmapHeight.toFloat() / safeHeight.toFloat(),
                    )
                    webView.draw(canvas)
                    runCatching { webView.destroy() }
                    if (cont.isActive) cont.resume(bitmap) else bitmap.recycle()
                } catch (t: Throwable) {
                    runCatching { webView.destroy() }
                    if (cont.isActive) cont.resumeWithException(
                        if (t is OutOfMemoryError) IllegalStateException("帖子内容过长，生成长图内存不足", t) else t
                    )
                }
            }

            fun scheduleReadinessCheck(attempt: Int = 0, lastHeight: Int = -1, stablePasses: Int = 0) {
                handler.postDelayed({
                    if (finished) return@postDelayed
                    val density = webView.resources.displayMetrics.density
                    val contentHeightPx = maxOf(
                        (webView.contentHeight * density).roundToInt(),
                        webView.measuredHeight,
                        webView.height,
                        1,
                    )
                    if (contentHeightPx <= 1 && attempt >= 20) {
                        fail(IllegalStateException("内容为空"))
                        return@postDelayed
                    }
                    measureAndLayout(webView, viewportWidth, contentHeightPx.coerceAtLeast(1))
                    val nextStable = if (contentHeightPx == lastHeight) stablePasses + 1 else 0
                    if (contentHeightPx > 1 && (nextStable >= 2 || attempt >= 20)) {
                        finish(contentHeightPx)
                    } else {
                        scheduleReadinessCheck(attempt + 1, contentHeightPx, nextStable)
                    }
                }, if (attempt == 0) 400L else 160L)
            }

            timeoutRunnable = Runnable { fail(IllegalStateException("渲染超时")) }
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!finished) scheduleReadinessCheck()
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: android.webkit.WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame != false) fail(IllegalStateException("加载错误"))
                }
            }
            measureAndLayout(webView, viewportWidth, 1)
            handler.postDelayed(timeoutRunnable, timeoutMs)
            webView.loadDataWithBaseURL(
                BaseConfig.baseUrl,
                html,
                "text/html",
                "UTF-8",
                null,
            )

            cont.invokeOnCancellation {
                if (!finished) {
                    finished = true
                    handler.removeCallbacks(timeoutRunnable)
                    handler.post {
                        runCatching { webView.stopLoading() }
                        runCatching { webView.destroy() }
                    }
                }
            }
        }
    }

    private fun measureAndLayout(webView: WebView, widthPx: Int, heightPx: Int) {
        val width = widthPx.coerceAtLeast(1)
        val height = heightPx.coerceAtLeast(1)
        webView.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        webView.layout(0, 0, width, height)
    }
}
