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
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 帖子导出管理器：支持导出 Markdown、图片、HTML、PDF，输出适配手机屏幕 16:9 展示。
 *
 * - Markdown：转成 MD 文本并写入剪贴板
 * - 图片：用 WebView 按手机屏幕宽度渲染后截图，保存到相册
 * - HTML：内联图片为 data URL，保存到下载目录，便于离线查看
 * - PDF：通过 Android 打印框架输出，可保存为 PDF
 */
object ExportManager {

    private const val TEMPLATE_ASSET = "article_export_template.html"
    private const val EXPORT_DIR = "NgaLite"
    private const val EXPORT_DPI = 200f

    /** 与图片模板的纸张外底保持一致，避免位图边缘露出异色。 */
    private const val EXPORT_PAGE_COLOR = "#EDE5D4"

    private val imageClient by lazy {
        NgaApi.sharedClientBuilder().build()
    }

    /** 导出内容快照；[totalReplies] 为帖子实际回复总数，用于标注"仅显示前 N 条" */
    data class ExportContent(
        val title: String,
        val posts: List<Post>,
        val url: String = "",
        val totalReplies: Int = -1,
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
        return renderTemplate(template, content, withSharePreview, forImage)
    }

    /**
     * 构建"倒 T 型"分享预览区（仅在导出图片时启用）：
     * 顶部 0~33% 放极简提示，中部承载大字号标题，底部放弱化装饰，便于微信预览显示中部标题。
     */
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
        template: String,
        content: ExportContent,
        withSharePreview: Boolean = false,
        forImage: Boolean = false,
    ): String {
        // 区分主楼和回复：主楼完整渲染，回复合并为紧凑格式
        val mainPost = content.posts.firstOrNull()
        val replies = content.posts.drop(1)

        val mainPostHtml = if (mainPost != null) buildMainPostHtml(mainPost, forImage) else ""
        val repliesHtml = if (replies.isNotEmpty()) {
            buildRepliesHtml(replies, content.totalReplies)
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
            """<header class="masthead"><b>NGA</b><span>玩家社区　/　主楼</span>$number</header>"""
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
        } catch (e: Exception) {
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
        val writer = MultiFormatWriter()
        val bitMatrix: BitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        // 批量写入像素数组，比逐像素 setPixel 快数十倍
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

    /** 主楼完整渲染：保留富文本、图片、引用等全部内容 */
    private fun buildMainPostHtml(post: Post, forImage: Boolean): String {
        val imageCount = if (forImage) post.contentNodes.count { it is ContentNode.Image } else 0
        val imageInfo = if (imageCount > 0) """<span class="image-count">$imageCount 张配图</span>""" else ""
        val contentHtml = post.contentNodes.joinToString("") { nodeToHtml(it) }
        val likesHtml = if (post.likes != "0") {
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

    /** 楼层头：有头像地址时渲染圆形头像，缺失时用昵称首字占位 */
    private fun buildAvatarHtml(avatarUrl: String, author: String): String {
        if (avatarUrl.isNotBlank()) {
            return """<img class="reply-avatar" src="${escapeHtml(avatarUrl)}" alt="" />"""
        }
        val letter = escapeHtml(author.trim().take(1).ifBlank { "?" })
        return """<span class="reply-avatar reply-avatar-fallback">$letter</span>"""
    }

    /** 回复渲染：论坛楼层样式，每条回复显示头像/作者/时间/点赞/楼层号后保留正文 */
    private fun buildRepliesHtml(replies: List<Post>, totalReplies: Int = -1): String {
        val lines = replies.mapIndexed { index, post ->
            val body = post.contentNodes.joinToString("") { node -> replyNodeToHtml(node) }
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
        // 评论被截断时标注实际总数，避免误读为帖子只有 N 条回复
        val truncated = totalReplies > replies.size
        val titleText = if (truncated) "回复" else "全部回复"
        val countText = if (truncated) "共 $totalReplies 条 · 显示前 ${replies.size} 条" else "${replies.size} 条"
        return """
        |<div class="replies-section">
        |    <div class="replies-title"><span>$titleText</span><span>$countText</span></div>
        |    $lines
        |</div>
        """.trimMargin()
    }

    private fun nodeToHtml(node: ContentNode): String = when (node) {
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
        is ContentNode.Emoji -> {
            "<img src=\"https://img.nga.cn/attachments/${node.folder}/${node.name}.gif\" alt=\"[${node.name}]\" class=\"emoji\" />"
        }
    }

    /** 回复正文渲染：紧凑内联文本，图片/表情保留为真实图片 */
    private fun replyNodeToHtml(node: ContentNode): String = when (node) {
        is ContentNode.Text -> {
            val text = node.text.trim()
            // 先转义再替换换行，避免 <br> 标签被转义成 &lt;br&gt; 显示为文字
            if (text.isBlank()) "" else escapeHtml(text).replace("\n", "<br>")
        }
        is ContentNode.Image -> "<img class=\"reply-img\" src=\"${escapeHtml(node.url)}\" alt=\"图片\" />"
        is ContentNode.Quote -> "<span class=\"reply-quote\">「${escapeHtml(node.content.trim())}」</span>"
        is ContentNode.Emoji ->
            "<img class=\"reply-emoji\" src=\"https://img.nga.cn/attachments/${node.folder}/${node.name}.gif\" alt=\"[${node.name}]\" />"
    }

    // ---- Markdown ----

    fun convertToMarkdown(content: ExportContent): String {
        val sb = StringBuilder()
        sb.append("# ").append(content.title).append("\n\n")
        sb.append("---\n\n")

        val mainPost = content.posts.firstOrNull()
        val replies = content.posts.drop(1)

        // 主楼完整输出
        if (mainPost != null) {
            val likesStr = if (mainPost.likes != "0") " 赞 ${mainPost.likes} " else " "
            sb.append("### ").append(mainPost.floor).append(" ")
                .append(mainPost.author).append("（").append(mainPost.date).append(likesStr).append("）\n\n")
            mainPost.contentNodes.forEach { node ->
                appendNodeToMarkdown(sb, node)
            }
            sb.append("---\n\n")
        }

        // 回复合并输出
        if (replies.isNotEmpty()) {
            sb.append("### 回复\n\n")
            replies.forEachIndexed { index, post ->
                val textContent = post.contentNodes.mapNotNull { node ->
                    when (node) {
                        is ContentNode.Text -> node.text.trim().takeIf { it.isNotBlank() }
                        is ContentNode.Quote -> "「${node.content.trim()}」"
                        is ContentNode.Image -> "[图片]"
                        is ContentNode.Emoji -> "[表情]"
                    }
                }.joinToString("")
                sb.append("- ").append(index + 1).append("# ").append(textContent).append("\n")
            }
        }
        return sb.toString().trimEnd()
    }

    /** 生成纯文本（用于复制文本），不含任何 Markdown 标记 */
    fun convertToPlainText(content: ExportContent): String {
        val sb = StringBuilder()
        if (content.title.isNotBlank()) {
            sb.append(content.title).append("\n\n")
        }

        val mainPost = content.posts.firstOrNull()
        val replies = content.posts.drop(1)

        if (mainPost != null) {
            val likesStr = if (mainPost.likes != "0") " 赞 ${mainPost.likes} " else " "
            sb.append(mainPost.floor).append(" ")
                .append(mainPost.author).append("（").append(mainPost.date).append(likesStr).append("）\n\n")
            mainPost.contentNodes.forEach { node ->
                appendNodeToPlainText(sb, node)
                sb.append("\n")
            }
        }

        if (replies.isNotEmpty()) {
            sb.append("回复\n")
            replies.forEachIndexed { index, post ->
                val textContent = post.contentNodes.mapNotNull { node ->
                    when (node) {
                        is ContentNode.Text -> node.text.trim().takeIf { it.isNotBlank() }
                        is ContentNode.Quote -> "「${node.content.trim()}」"
                        is ContentNode.Image -> "[图片]"
                        is ContentNode.Emoji -> "[表情]"
                    }
                }.joinToString("")
                sb.append(index + 1).append("# ").append(textContent).append("\n")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun appendNodeToPlainText(sb: StringBuilder, node: ContentNode) {
        when (node) {
            is ContentNode.Text -> {
                if (node.text.isNotBlank()) sb.append(node.text.trim())
            }
            is ContentNode.Image -> {
                sb.append("[图片]")
            }
            is ContentNode.Quote -> {
                sb.append("「").append(node.content.trim()).append("」")
            }
            is ContentNode.Emoji -> {
                sb.append("[表情]")
            }
        }
    }

    private fun appendNodeToMarkdown(sb: StringBuilder, node: ContentNode) {
        when (node) {
            is ContentNode.Text -> {
                if (node.text.isNotBlank()) {
                    sb.append(node.text.trim()).append("\n\n")
                }
            }
            is ContentNode.Image -> {
                sb.append("![图片](").append(node.url).append(")\n\n")
            }
            is ContentNode.Quote -> {
                node.content.lines().forEach { line ->
                    sb.append("> ").append(line).append("\n")
                }
                sb.append("\n")
            }
            is ContentNode.Emoji -> {
                sb.append("[s:").append(node.folder).append(":").append(node.name).append("]")
            }
        }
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

    // ---- 图片内联（离线 HTML 用） ----

    /**
     * 将 HTML 中的图片下载并内联为 data URL，失败时保留原地址。
     */
    suspend fun inlineImagesInHtml(html: String, cookie: String): String = withContext(Dispatchers.IO) {
        val document = Jsoup.parse(html)
        val images = document.select("img")
        if (images.isEmpty()) return@withContext html
        // 并行下载所有外部图片
        images.map { img ->
            val src = img.attr("src")
            async {
                if (src.isNotBlank() && !src.startsWith("data:")) {
                    runCatching { fetchImageAsDataUrl(src, cookie) }
                        .onSuccess { img.attr("src", it) }
                }
            }
        }.awaitAll()
        document.outerHtml()
    }

    private fun fetchImageAsDataUrl(url: String, cookie: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", NgaApi.UA)
            .header("Cookie", cookie)
            .header("Referer", "${BaseConfig.baseUrl}/")
            .build()
        imageClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
            val bytes = resp.body?.bytes() ?: throw RuntimeException("图片内容为空")
            val mime = resp.header("Content-Type")
                ?.substringBefore(';')?.trim()
                ?.takeIf { it.startsWith("image/") }
                ?: guessImageMime(url)
            val base64 = Base64.getEncoder().encodeToString(bytes)
            return "data:$mime;base64,$base64"
        }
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

    // ---- Pad 分享 ----

    private const val PAD_PUSH_URL = "https://pad.genwebapp.com/push"
    private const val PAD_BASE = "https://pad.genwebapp.com/p/"
    private const val PAD_RANDOM_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    /**
     * 将帖子 HTML 上传到 pad 服务，生成可访问的分享链接。
     * padId 使用"当前毫秒时间戳 + 10 位随机字符"生成；成功以响应中的 ok 字段为准，并采用响应返回的 padId 拼接链接。
     */
    suspend fun uploadHtmlToPad(html: String): String = withContext(Dispatchers.IO) {
        val random = (1..10).map { PAD_RANDOM_CHARS[Random.nextInt(PAD_RANDOM_CHARS.length)] }.joinToString("")
        val body = JSONObject()
            .put("padId", "${System.currentTimeMillis()}$random")
            .put("content", html)
            .toString()
        val req = Request.Builder()
            .url(PAD_PUSH_URL)
            .header("User-Agent", NgaApi.UA)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        imageClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
            val responseBody = resp.body?.string() ?: throw RuntimeException("响应为空")
            val json = JSONObject(responseBody)
            if (!json.optBoolean("ok", false)) {
                val reason = json.optString("message")
                    .ifBlank { json.optString("error") }
                    .ifBlank { "服务端返回失败" }
                throw RuntimeException("$reason")
            }
            val finalPadId = json.optString("padId").ifBlank {
                throw RuntimeException("响应缺少 padId")
            }
            PAD_BASE + finalPadId
        }
    }

    // ---- HTML To Link 分享（配置2） ----

    private const val HTMLTO_PUSH_URL = "https://htmlto.link/api/shares"
    private const val HTMLTO_TEMPLATE_ID = "plain"

    /**
     * 与 App 导出页一致的论坛（BBS）风格 CSS，覆盖 htmlto.link 默认模板，
     * 使分享页与 App 内文章的视觉观感一致（浅灰页面底、白色内容块、发丝线、链接蓝）。
     */
    private const val HTMLTO_CUSTOM_CSS =
        "body{background:#EDEFF3;color:#1F2733;font-family:'PingFang SC','Helvetica Neue',STHeiti,'Microsoft Yahei',sans-serif;line-height:1.85;}" +
            "h1,h2,h3,h4{color:#1F2733;font-weight:700;}" +
            "a{color:#1F6FB2;}" +
            "blockquote{margin:10px 0;padding:8px 10px;border-left:3px solid #B9C6D3;background:#F5F7F9;border-radius:2px;color:#5A6572;}" +
            "code{background:#F5F7F9;border-radius:2px;padding:2px 6px;}" +
            "pre{background:#F5F7F9;border:1px solid #E3E7EC;border-radius:4px;padding:12px;}" +
            "img{max-width:100%;border-radius:3px;}" +
            "hr{border:none;border-top:1px solid #E3E7EC;}" +
            "table{border-collapse:collapse;}" +
            "th,td{border:1px solid #E3E7EC;padding:6px 10px;}"

    /**
     * 将帖子 Markdown 上传到 htmlto.link，生成可访问的分享链接。
     * content 支持 Markdown；请求可选携带 htmlto.link 站点 Cookie，
     * 配置后链接有效期由 1 天提升到 3 天。成功以响应中的 success 为准，返回 url 字段。
     */
    suspend fun uploadMarkdownToHtmltoLink(title: String, markdown: String): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("content", markdown)
                .put("templateId", HTMLTO_TEMPLATE_ID)
                .put("title", title)
                .put("customCss", HTMLTO_CUSTOM_CSS)
                .toString()
            val builder = Request.Builder()
                .url(HTMLTO_PUSH_URL)
                .header("User-Agent", NgaApi.UA)
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            HtmlShareConfig.htmltoCookie().takeIf { it.isNotBlank() }?.let { cookie ->
                builder.header("Cookie", cookie)
            }
            imageClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
                val responseBody = resp.body?.string() ?: throw RuntimeException("响应为空")
                val json = JSONObject(responseBody)
                if (!json.optBoolean("success", false)) {
                    val reason = json.optString("message")
                        .ifBlank { json.optString("error") }
                        .ifBlank { "服务端返回失败" }
                    throw RuntimeException(reason)
                }
                json.optString("url").ifBlank { throw RuntimeException("响应缺少 url") }
            }
        }

    // ---- 保存到存储 ----

    fun saveHtmlToDownloads(context: Context, displayName: String, htmlContent: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/html")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/$EXPORT_DIR")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法创建下载文件")
            return try {
                resolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(htmlContent)
                } ?: throw IllegalStateException("无法打开下载文件")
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
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), EXPORT_DIR)
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建下载目录")
        val file = File(dir, displayName)
        file.writeText(htmlContent)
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

    // ---- 图片渲染（WebView 截图，宽度跟随手机屏幕） ----

    /**
     * 使用 WebView 按手机屏幕宽度渲染 HTML 并截图，输出图片适配手机屏幕 16:9 展示。
     */
    suspend fun renderHtmlToBitmap(
        context: Context,
        html: String,
        timeoutMs: Long = 15_000L,
    ): Bitmap = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val webView = WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.useWideViewPort = true
                setBackgroundColor(Color.parseColor(EXPORT_PAGE_COLOR))
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
            }
            val handler = Handler(Looper.getMainLooper())
            // 渲染宽度跟随手机屏幕，保证在 16:9 手机屏幕上完整展示
            val viewportWidth = context.resources.displayMetrics.widthPixels.coerceAtLeast(360)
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
                val safeHeight = contentHeightPx.coerceAtLeast(1)
                measureAndLayout(webView, viewportWidth, safeHeight)
                val density = context.resources.displayMetrics.densityDpi.coerceAtLeast(1).toFloat()
                val scale = (EXPORT_DPI / density).coerceAtLeast(1f)
                val bitmapWidth = (viewportWidth * scale).roundToInt().coerceAtLeast(1)
                val bitmapHeight = (safeHeight * scale).roundToInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.parseColor(EXPORT_PAGE_COLOR))
                canvas.scale(
                    bitmapWidth.toFloat() / viewportWidth.toFloat(),
                    bitmapHeight.toFloat() / safeHeight.toFloat(),
                )
                webView.draw(canvas)
                runCatching { webView.destroy() }
                if (cont.isActive) cont.resume(bitmap)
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
                    runCatching { webView.stopLoading() }
                    runCatching { webView.destroy() }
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

    // ---- PDF（Android 打印框架） ----

    /**
     * 通过系统打印对话框输出 PDF，内容已适配手机屏幕宽度。
     * 打印任务结束后自动销毁 WebView，避免内存泄漏。
     */
    fun printPdf(context: Context, jobName: String, html: String) {
        val webView = WebView(context).apply {
            settings.javaScriptEnabled = true
        }
        var printed = false
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (printed) return
                printed = true
                val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                val adapter = webView.createPrintDocumentAdapter(jobName)
                val attrs = PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setResolution(PrintAttributes.Resolution("default", "default", 300, 300))
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build()
                // 打印任务开始后延迟销毁 WebView：打印框架在 layout 阶段仍需访问 WebView
                printManager.print(jobName, adapter, attrs)
                Handler(Looper.getMainLooper()).postDelayed({
                    runCatching {
                        webView.stopLoading()
                        webView.destroy()
                    }
                }, 5000L)
            }
        }
        webView.loadDataWithBaseURL(BaseConfig.baseUrl, html, "text/html", "UTF-8", null)
    }
}
