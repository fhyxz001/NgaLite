package com.ngalite.app.data

/** 解析 UBB 标签，将原始正文拆分为 [ContentNode] 列表 */
object UbbParser {

    internal const val IMG_BASE = "https://img.nga.cn/attachments/"

    private val IMG_OPEN_REGEX = Regex("""\[img(?:=[^\]]*)?]""", RegexOption.IGNORE_CASE)
    private val IMG_CLOSE_REGEX = Regex("""\[/img]""", RegexOption.IGNORE_CASE)
    private val IMG_FULL_REGEX = Regex("""(?is)\[img(?:=[^\]]*)?](.*?)\[/img]""")

    private val QUOTE_OPEN_REGEX = Regex("""\[quote]""", RegexOption.IGNORE_CASE)
    private val QUOTE_CLOSE_REGEX = Regex("""\[/quote]""", RegexOption.IGNORE_CASE)

    private val COLLAPSE_OPEN_REGEX = Regex("""\[collapse(?:=([^\]]*))?]""", RegexOption.IGNORE_CASE)
    private val COLLAPSE_CLOSE_REGEX = Regex("""\[/collapse]""", RegexOption.IGNORE_CASE)

    private val URL_OPEN_REGEX = Regex("""\[url(?:=([^\]]*))?]""", RegexOption.IGNORE_CASE)
    private val URL_CLOSE_REGEX = Regex("""\[/url]""", RegexOption.IGNORE_CASE)

    /** 匹配 [s:ac:blink] / [s:a2:xxx] / [s:ng:xxx] / [s:pst:xxx] / [s:dt:xxx] / [s:pg:xxx] 格式的表情标签 */
    private val EMOJI_REGEX = Regex("""\[s:(ac|a2|ng|pst|dt|pg):([^\]]+)]""", RegexOption.IGNORE_CASE)

    /** 匹配回复元信息：[b]Reply to [pid=...]Reply[/pid] Post by [uid=...]用户名[/uid] (日期)[/b] */
    private val REPLY_META_REGEX = Regex(
        """\[b]\s*Reply to\s*\[pid=[^\]]*]Reply\[/pid]\s*Post by\s*\[uid=[^\]]*](.*?)\[/uid]\s*\([^)]*\)\s*\[/b]""",
        RegexOption.IGNORE_CASE
    )

    private val BARE_URL_REGEX = Regex("""https?://[^\s<>\[\]"'）)】。，！？；：]+""")
    private val STRIP_UBB = Regex("""\[/?[a-z]+\w*(?:=[^\]]*)?]""", RegexOption.IGNORE_CASE)
    private val PID_REPLY = Regex("""\[pid=[^\]]*]Reply\[/pid]""", RegexOption.IGNORE_CASE)
    private val BOLD_BLOCK = Regex("""\[b](.*?)\[/b]""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val CLEAN_DATE = Regex("""\s*\(\d{4}-\d{2}-\d{2}\s*\d{2}:\d{2}\)""")
    private val CLEAN_TRAIL_COLON = Regex("""\s*:\s*$""")
    private val POST_BY = Regex("""(?i)\bPost by\b""")
    private val REPLY_TO = Regex("""(?i)\bReply to\b""")
    private val MULTI_SPACE = Regex("""[ \t]+""")
    private val MULTI_NEWLINE_UBB = Regex("""\n{3,}""")

    private const val T_IMG = 0
    private const val T_QUOTE = 1
    private const val T_COLLAPSE = 2
    private const val T_URL = 3
    private const val T_EMOJI = 4

    private data class Candidate(
        val type: Int,
        val start: Int,
        val openEnd: Int,
        val closeStart: Int,
        val afterClose: Int,
        val attr: String = "",
        val extra: String = ""
    )

    /** 标准化 NGA 与外链图片地址，兼容完整 URL、协议相对地址与站内相对路径 */
    fun normalizeImageUrl(raw: String): String? {
        val value = raw.trim().replace("&amp;", "&")
        if (value.isEmpty() ||
            value.startsWith("data:", ignoreCase = true) ||
            value.startsWith("blob:", ignoreCase = true) ||
            value.startsWith("javascript:", ignoreCase = true)
        ) return null
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://", ignoreCase = true) ||
                value.startsWith("https://", ignoreCase = true) -> value
            value.startsWith("/attachments/", ignoreCase = true) -> "https://img.nga.cn$value"
            value.startsWith("./") -> IMG_BASE + value.removePrefix("./")
            value.startsWith("/") -> BaseConfig.baseUrl + value
            else -> IMG_BASE + value
        }
    }

    /** 标准化链接地址，仅接受 http/https 链接 */
    fun normalizeLinkUrl(raw: String): String? {
        val value = raw.trim().replace("&amp;", "&")
        if (value.isEmpty()) return null
        val normalized = when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://", ignoreCase = true) ||
                value.startsWith("https://", ignoreCase = true) -> value
            value.startsWith("/") -> BaseConfig.baseUrl + value
            else -> return null
        }
        return normalized
    }

    /** 解析正文，返回 [ContentNode] 列表 */
    fun parse(content: String): List<ContentNode> {
        val nodes = mutableListOf<ContentNode>()
        val text = preprocessReplyMeta(content)
        var pos = 0

        while (pos < text.length) {
            val candidate = findEarliestCandidate(text, pos)
            if (candidate == null) {
                appendPlainTextWithLinks(nodes, stripUbbTags(text.substring(pos)))
                break
            }

            if (candidate.start > pos) {
                appendPlainTextWithLinks(nodes, stripUbbTags(text.substring(pos, candidate.start)))
            }

            when (candidate.type) {
                T_IMG -> {
                    val inner = text.substring(candidate.openEnd, candidate.closeStart)
                    normalizeImageUrl(inner)?.let { nodes.add(ContentNode.Image(it)) }
                }
                T_QUOTE -> {
                    val inner = text.substring(candidate.openEnd, candidate.closeStart)
                    val cleaned = cleanQuoteMeta(inner)
                    if (cleaned.isNotBlank()) nodes.add(ContentNode.Quote(cleaned))
                }
                T_COLLAPSE -> {
                    val inner = text.substring(candidate.openEnd, candidate.closeStart)
                    val title = stripUbbTags(candidate.attr).trim().ifBlank { "折叠内容" }
                    val cleaned = cleanCollapseBody(inner)
                    if (cleaned.isNotBlank()) nodes.add(ContentNode.Collapse(title, cleaned))
                }
                T_URL -> {
                    val inner = text.substring(candidate.openEnd, candidate.closeStart)
                    val attrHref = candidate.attr.trim().trim('"', '\'')
                    val innerStripped = stripUbbTags(inner).trim()
                    val href = normalizeLinkUrl(attrHref.ifBlank { innerStripped })
                    if (href != null) {
                        val label = innerStripped.ifBlank { href }
                        nodes.add(ContentNode.Link(href, label))
                    } else if (innerStripped.isNotBlank()) {
                        appendPlainTextWithLinks(nodes, innerStripped)
                    }
                }
                T_EMOJI -> {
                    nodes.add(ContentNode.Emoji(candidate.attr.lowercase(), candidate.extra))
                }
            }

            pos = candidate.afterClose
        }

        return nodes
    }

    private fun findEarliestCandidate(text: String, from: Int): Candidate? {
        var best: Candidate? = null

        fun consider(c: Candidate?) {
            if (c != null && (best == null || c.start < best!!.start)) best = c
        }

        consider(findSimplePair(text, from, T_IMG, IMG_OPEN_REGEX, IMG_CLOSE_REGEX))
        consider(findBalancedPair(text, from, T_QUOTE, QUOTE_OPEN_REGEX, QUOTE_CLOSE_REGEX))
        consider(findBalancedPair(text, from, T_COLLAPSE, COLLAPSE_OPEN_REGEX, COLLAPSE_CLOSE_REGEX))
        consider(findSimplePair(text, from, T_URL, URL_OPEN_REGEX, URL_CLOSE_REGEX))

        EMOJI_REGEX.find(text, from)?.let { m ->
            consider(
                Candidate(
                    type = T_EMOJI,
                    start = m.range.first,
                    openEnd = m.range.first,
                    closeStart = m.range.last + 1,
                    afterClose = m.range.last + 1,
                    attr = m.groupValues[1],
                    extra = m.groupValues[2]
                )
            )
        }

        return best
    }

    /** 匹配非嵌套成对标签：始终从开始标签之后查找闭合标签，避免孤立闭合标签阻断后续解析 */
    private fun findSimplePair(
        text: String,
        from: Int,
        type: Int,
        openRegex: Regex,
        closeRegex: Regex
    ): Candidate? {
        var cursor = from
        while (cursor < text.length) {
            val open = openRegex.find(text, cursor) ?: return null
            val openEnd = open.range.last + 1
            val close = closeRegex.find(text, openEnd) ?: return null
            val attr = if (open.groupValues.size > 1) open.groupValues[1] else ""
            return Candidate(
                type = type,
                start = open.range.first,
                openEnd = openEnd,
                closeStart = close.range.first,
                afterClose = close.range.last + 1,
                attr = attr
            )
        }
        return null
    }

    /** 匹配可嵌套成对标签（如嵌套引用、嵌套折叠块），按深度配平闭合位置 */
    private fun findBalancedPair(
        text: String,
        from: Int,
        type: Int,
        openRegex: Regex,
        closeRegex: Regex
    ): Candidate? {
        val open = openRegex.find(text, from) ?: return null
        val openEnd = open.range.last + 1
        val attr = if (open.groupValues.size > 1) open.groupValues[1] else ""
        var depth = 1
        var cursor = openEnd
        while (cursor < text.length) {
            val nextOpen = openRegex.find(text, cursor)
            val nextClose = closeRegex.find(text, cursor) ?: return null
            if (nextOpen != null && nextOpen.range.first < nextClose.range.first) {
                depth++
                cursor = nextOpen.range.last + 1
            } else {
                depth--
                if (depth == 0) {
                    return Candidate(
                        type = type,
                        start = open.range.first,
                        openEnd = openEnd,
                        closeStart = nextClose.range.first,
                        afterClose = nextClose.range.last + 1,
                        attr = attr
                    )
                }
                cursor = nextClose.range.last + 1
            }
        }
        return null
    }

    /** 将纯文本拆分出裸 HTTP(S) 链接节点 */
    private fun appendPlainTextWithLinks(nodes: MutableList<ContentNode>, text: String) {
        if (text.isEmpty()) return
        var lastEnd = 0
        var hasMatch = false
        for (m in BARE_URL_REGEX.findAll(text)) {
            hasMatch = true
            val rawUrl = m.value
            val trimmedUrl = rawUrl.trimEnd('.', ',', ';', '!', '?', ')', ']', '}')
            if (m.range.first > lastEnd) {
                addTextIfMeaningful(nodes, text.substring(lastEnd, m.range.first))
            }
            if (trimmedUrl.isNotEmpty()) {
                nodes.add(ContentNode.Link(trimmedUrl, trimmedUrl))
            }
            val trailingStart = m.range.first + trimmedUrl.length
            lastEnd = trailingStart
        }
        if (!hasMatch) {
            addTextIfMeaningful(nodes, text)
        } else if (lastEnd < text.length) {
            addTextIfMeaningful(nodes, text.substring(lastEnd))
        }
    }

    private fun addTextIfMeaningful(nodes: MutableList<ContentNode>, text: String) {
        if (text.isNotBlank()) {
            nodes.add(ContentNode.Text(text))
        } else if (text.contains(' ') && nodes.lastOrNull().let { it is ContentNode.Link || it is ContentNode.Emoji }) {
            // 保留行内链接/表情之间的空格，避免紧贴在一起
            nodes.add(ContentNode.Text(" "))
        }
    }

    /** 预处理回复元信息，将 [b]Reply to ... Post by ... (date)[/b] 格式化为 "回复 用户名。" */
    private fun preprocessReplyMeta(content: String): String {
        return REPLY_META_REGEX.replace(content) { match ->
            val username = match.groupValues[1].trim()
            "回复 ${username}。"
        }
    }

    /** 去除文本中其余未处理的 UBB 标签（不区分大小写） */
    private fun stripUbbTags(text: String): String = text.replace(STRIP_UBB, "")

    /** 清理折叠块内部文本 */
    private fun cleanCollapseBody(body: String): String {
        return body
            .replace(IMG_FULL_REGEX, "[图片]")
            .replace(STRIP_UBB, "")
            .replace(MULTI_SPACE, " ")
            .replace(MULTI_NEWLINE_UBB, "\n\n")
            .trim()
    }

    /** 去除 NGA 引用开头的元信息标签，简化可读文本 */
    private fun cleanQuoteMeta(quote: String): String {
        var cleaned = quote
            .replace(IMG_FULL_REGEX, "[图片]")
            .replace(PID_REPLY, "")
        cleaned = cleaned.replace(BOLD_BLOCK) { match ->
            match.groupValues[1]
                .replace(STRIP_UBB, "")
                .replace(CLEAN_DATE, "")
                .replace(CLEAN_TRAIL_COLON, "")
                .replace(POST_BY, "")
                .replace(REPLY_TO, "回复")
                .trim()
        }
        cleaned = cleaned.replace(STRIP_UBB, "")
        cleaned = cleaned.replace(MULTI_SPACE, " ")
            .replace(MULTI_NEWLINE_UBB, "\n\n")
        return cleaned.trim()
    }
}
