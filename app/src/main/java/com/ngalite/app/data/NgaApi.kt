package com.ngalite.app.data

import android.util.Log
import com.ngalite.app.NgaApp
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** NGA 网络请求：携带 Cookie + 桌面 UA，按 GBK 解码 */
object NgaApi {

    private const val TAG = "NgaApi"
    private const val MAX_USER_CACHE_SIZE = 500
    private const val MAX_THREAD_HTML_CACHE = 24
    private const val THREAD_HTML_TTL_MS = 60_000L

    /** 请求域名，跟随设置页选择（bbs.nga.cn / ngabbs.com） */
    private val BASE: String
        get() = BaseConfig.baseUrl
    internal const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val cookieJar by lazy { PersistentCookieJar(NgaApp.instance) }

    private val client by lazy {
        sharedClientBuilder()
            .cookieJar(cookieJar)
            .build()
    }

    /** 共享连接池，所有 OkHttpClient 复用，降低连接建立开销 */
    private val sharedConnPool = ConnectionPool(8, 3, TimeUnit.MINUTES)

    /** 共享 Dispatcher，限制并发请求数 */
    private val sharedDispatcher = okhttp3.Dispatcher().apply { maxRequestsPerHost = 8 }

    /** HTTP 非 2xx 异常，携带状态码与响应正文以便上层识别 403/未登录提示 */
    class HttpStatusException(val code: Int, val body: String) : RuntimeException("HTTP $code")

    /** 判断主机名是否属于 NGA 站内/官方图床域名，防止向第三方站点泄露登录 Cookie 或 Referer */
    fun isNgaHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "nga.cn" || h.endsWith(".nga.cn") ||
            h == "ngabbs.com" || h.endsWith(".ngabbs.com") ||
            h == "178.com" || h.endsWith(".178.com")
    }

    /** 供其他模块复用的共享 OkHttpClient 配置构建器 */
    fun sharedClientBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
        .connectionPool(sharedConnPool)
        .dispatcher(sharedDispatcher)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)

    internal fun loginClient(cookieJar: CookieJar): OkHttpClient =
        sharedClientBuilder()
            .cookieJar(cookieJar)
            .build()

    /** 把登录成功后得到的 Cookie 头字符串注入到持久化 jar，并清空旧会话缓存。 */
    fun setLoginCookies(cookieHeader: String) {
        val url = "$BASE/".toHttpUrlOrNull() ?: return
        cookieJar.saveCookies(url, cookieHeader)
        clearSessionCaches()
    }

    /** 清空持久化 jar 中的 Cookie 与会话相关缓存。 */
    fun clearCookies() {
        cookieJar.clear()
        clearSessionCaches()
    }

    private fun clearSessionCaches() {
        userCache.clear()
        synchronized(threadHtmlCache) { threadHtmlCache.clear() }
    }

    /** 拉取版块帖子列表 HTML；合集需传 [stid]，普通版面传 [fid]。 */
    fun fetchThreadList(fid: String, page: Int = 1, stid: String? = null): String {
        val key = if (!stid.isNullOrBlank()) "stid=$stid" else "fid=$fid"
        return fetch("$BASE/thread.php?$key&page=$page")
    }

    private data class CachedHtml(val html: String, val cachedAt: Long)

    /** 首页帖子 HTML 短期缓存：供瀑布流预览与详情页复用，避免重复拉取 */
    private val threadHtmlCache = object : LinkedHashMap<String, CachedHtml>(MAX_THREAD_HTML_CACHE + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedHtml>?): Boolean =
            size > MAX_THREAD_HTML_CACHE
    }

    /**
     * 拉取帖子详情 HTML（统一复用持久化 CookieJar，支持翻页与服务端只看楼主）。
     *
     * @param authorId 传入楼主 uid 时走服务端 `authorid` 筛选（仅返回楼主楼层）
     * @param useCache 第 1 页且非只看楼主时可复用短期缓存（刷新时传 false）
     */
    fun fetchThread(
        tid: String,
        page: Int = 1,
        authorId: String? = null,
        useCache: Boolean = false
    ): String {
        val safePage = page.coerceAtLeast(1)
        val canCache = safePage == 1 && authorId.isNullOrBlank()
        val cacheKey = "${BaseConfig.domain()}:$tid"
        if (useCache && canCache) {
            val now = System.currentTimeMillis()
            synchronized(threadHtmlCache) {
                val entry = threadHtmlCache[cacheKey]
                if (entry != null && now - entry.cachedAt <= THREAD_HTML_TTL_MS) {
                    return entry.html
                }
            }
        }
        val pageQuery = if (safePage == 1) "" else "&page=$safePage"
        val authorQuery = if (!authorId.isNullOrBlank()) "&authorid=$authorId" else ""
        val html = fetch("$BASE/read.php?tid=$tid$authorQuery$pageQuery")
        if (canCache && html.isNotEmpty()) {
            synchronized(threadHtmlCache) {
                threadHtmlCache[cacheKey] = CachedHtml(html, System.currentTimeMillis())
            }
        }
        return html
    }

    /**
     * 拉取 NGA 最新板块分类（APP 接口，匿名可用）。
     *
     * 必须 POST 空表单，服务端在无请求体时返回 411。
     */
    fun fetchForumCategories(): List<ForumCategory> {
        val body = postText(
            "$BASE/app_api.php?__lib=home&__act=category&__inchst=UTF8&__output=11",
            FormBody.Builder(null).build()
        )
        val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
        val categories = mutableListOf<ForumCategory>()
        for (i in 0 until data.length()) {
            val category = data.optJSONObject(i) ?: continue
            val name = category.optString("name").ifBlank { category.optString("_id") }
            if (name.isBlank()) continue
            val groups = category.optJSONArray("groups") ?: continue
            val forums = LinkedHashMap<String, Forum>()
            for (g in 0 until groups.length()) {
                val items = groups.optJSONObject(g)?.optJSONArray("forums") ?: continue
                for (f in 0 until items.length()) {
                    val forum = ForumFavorites.parseForum(items.optJSONObject(f) ?: continue) ?: continue
                    forums.putIfAbsent(forum.requestId, forum)
                }
            }
            if (forums.isNotEmpty()) categories.add(ForumCategory(name, forums.values.toList()))
        }
        return categories
    }

    /** 拉取当前账号收藏的板块（需登录）。 */
    fun fetchFavoriteForums(): List<Forum> {
        val form = FormBody.Builder(null).add("action", "get")
        addAccessFields(form)
        val body = postText(
            "$BASE/nuke.php?__lib=forum_favor2&__act=forum_favor&__inchst=UTF8&__output=8",
            form.build()
        ).trim()
        return ForumFavorites.parse(body)
    }

    /** 收藏 / 取消收藏板块（需登录）；合集（stid）额外携带 `type=1` 与普通版面区分。 */
    fun setForumFavorite(forum: Forum, favorite: Boolean) {
        val id = forum.requestId
        if (id.isBlank()) return
        val form = FormBody.Builder(null)
            .add("action", if (favorite) "add" else "del")
            .add("fid", id)
        if (forum.isSubforum) {
            form.add("type", "1")
        }
        addAccessFields(form)
        val body = postText(
            "$BASE/nuke.php?__lib=forum_favor2&__act=forum_favor&__inchst=UTF8&__output=8",
            form.build()
        )
        ForumFavorites.checkWrite(body)
    }

    /** 登录 Cookie 里的 uid/cid 也作为表单字段提交，与官方 APP 请求保持一致。 */
    private fun addAccessFields(builder: FormBody.Builder) {
        val cookie = CookieStore.get()
        val uid = Regex("ngaPassportUid=([^;\\s]+)").find(cookie)?.groupValues?.get(1)
        val cid = Regex("ngaPassportCid=([^;\\s]+)").find(cookie)?.groupValues?.get(1)
        if (!uid.isNullOrBlank()) builder.add("access_uid", uid)
        if (!cid.isNullOrBlank()) builder.add("access_token", cid)
    }

    /** POST 请求并按 UTF-8 优先、GBK 兜底解码响应文本。 */
    private fun postText(url: String, form: FormBody): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .post(form)
            .build()
        client.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            val text = decodeUtf8OrGbk(bytes)
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, text)
            if (bytes.isEmpty()) throw RuntimeException("响应为空")
            return text
        }
    }

    private fun decodeUtf8OrGbk(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            String(bytes, Charset.forName("GBK"))
        }
    }

    private fun fetch(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Charset", "GBK")
            .build()
        client.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            val text = String(bytes, Charset.forName("GBK"))
            if (!resp.isSuccessful) throw HttpStatusException(resp.code, text)
            return text
        }
    }

    /** 用户信息内存缓存（带容量上限）：uid → 用户名/头像；切换登录态时自动清空 */
    private val userCache = java.util.concurrent.ConcurrentHashMap<String, UserBrief>()

    /**
     * 按 uid 查询用户名与头像短码。
     * 未登录时服务端返回占位名，登录态变更时会通过 [clearSessionCaches] 清空缓存。
     */
    fun fetchUserBrief(uid: String): UserBrief? {
        if (uid.isBlank() || !uid.all { it.isDigit() }) return null
        userCache[uid]?.let { return it.takeIf { cached -> cached.name.isNotBlank() || cached.avatar.isNotBlank() } }
        val body = fetch("$BASE/nuke.php?__lib=ucp&__act=get&lite=js&uid=$uid")
        val brief = NgaParser.readUserBrief(body)
        if (userCache.size >= MAX_USER_CACHE_SIZE) {
            userCache.clear()
        }
        userCache[uid] = brief
        return brief.takeIf { it.name.isNotBlank() || it.avatar.isNotBlank() }
    }

    /** 账号密码登录，返回成功后的 Cookie 头字符串与用户名。 */
    fun login(name: String, type: String, password: String): LoginResult {
        val encPwd = RsaCipher.encrypt(password.trim())
        val form = FormBody.Builder(null)
            .add("__lib", "login")
            .add("__output", "1")
            .add("__act", "login")
            .add("name", name.trim())
            .add("type", type)
            .add("password", encPwd)
            .add("__inchst", "UTF-8")
            .build()
        val loginReq = Request.Builder()
            .url("$BASE/nuke.php")
            .header("User-Agent", UA)
            .header("Referer", "$BASE/nuke.php?__lib=login&__act=account&login")
            .post(form)
            .build()

        val jar = MemCookieJar()
        val tempClient = loginClient(jar)

        val loginResp = tempClient.newCall(loginReq).execute()
        val (body, httpCode) = loginResp.use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            String(bytes, Charset.forName("GBK")) to resp.code
        }
        if (httpCode !in 200..299) throw LoginException("网络错误 HTTP $httpCode")

        val (uid, token, username) = parseLoginResult(body)
        return finalizeLoginSession(tempClient, jar, uid, token, username)
    }

    private fun finalizeLoginSession(
        tempClient: OkHttpClient,
        jar: MemCookieJar,
        uid: String,
        token: String,
        username: String
    ): LoginResult {
        val setForm = FormBody.Builder(null)
            .add("uid", uid)
            .add("cid", token)
            .build()
        val setReq = Request.Builder()
            .url("$BASE/nuke.php?__lib=login&__act=login_set_cookie_quick&__output=9")
            .header("User-Agent", UA)
            .header("Referer", "$BASE/nuke.php?__lib=login&__act=account&login")
            .post(setForm)
            .build()
        tempClient.newCall(setReq).execute().close()

        val cookieHeader = jar.cookieHeader()
        val cookie = if (cookieHeader.isBlank() || !CookieStore.hasCompleteLoginCookie(cookieHeader)) {
            "ngaPassportUid=$uid; ngaPassportCid=$token"
        } else {
            cookieHeader
        }
        return LoginResult(cookie = cookie, username = username)
    }

    /** 登录结果：会话 Cookie 头字符串 + 用户名（可能为空）。 */
    data class LoginResult(val cookie: String, val username: String)

    /**
     * 解析 `/nuke.php` 登录响应：`window.script_muti_get_var_store={json}` 或纯 JSON。
     * 使用标准 [JSONObject] 解析，正确处理字符串内括号与 `\uXXXX` 转义，避免向用户暴露原始 Hex。
     */
    internal fun parseLoginResult(body: String): Triple<String, String, String> {
        val jsonText = extractJson(body) ?: run {
            runCatching { Log.w(TAG, "登录响应缺少 JSON: ${body.take(300)}") }
            throw LoginException("登录响应解析失败，请稍后重试或改用网页登录")
        }
        val root = runCatching { JSONObject(jsonText) }.getOrElse { e ->
            runCatching { Log.w(TAG, "登录 JSON 解析异常: ${body.take(300)}", e) }
            throw LoginException("登录响应格式异常，请稍后重试或改用网页登录")
        }

        extractError(root)?.let { throw LoginException(it) }

        val item3 = when (val data = root.opt("data")) {
            is JSONArray -> data.optJSONObject(3)
            is JSONObject -> data.optJSONObject("3")
            else -> null
        } ?: run {
            runCatching { Log.w(TAG, "登录响应缺少 data[3]: ${jsonText.take(300)}") }
            throw LoginException("登录返回数据不完整，请稍后重试")
        }

        val uid = item3.optString("uid").trim().takeIf { it.isNotBlank() && it != "0" }
            ?: throw LoginException("未获取到用户 UID")
        val token = item3.optString("token").trim().takeIf { it.isNotBlank() }
            ?: throw LoginException("未获取到登录凭证")
        val username = item3.optString("username").trim()
        return Triple(uid, token, username)
    }

    /** 从 JSON 根对象提取 error 提示（兼容数组与对象两种形态） */
    private fun extractError(root: JSONObject): String? {
        val error = root.opt("error") ?: return null
        if (error == JSONObject.NULL || error == false || error == 0 || error == "0") return null
        val msg = when (error) {
            is JSONArray -> (0 until error.length())
                .asSequence()
                .map { error.optString(it).trim() }
                .firstOrNull { it.isNotBlank() }
            is JSONObject -> error.optString("0").trim().ifBlank {
                val keys = error.keys()
                var first = ""
                while (keys.hasNext() && first.isBlank()) {
                    first = error.optString(keys.next()).trim()
                }
                first
            }
            else -> error.toString().trim()
        }
        return msg?.takeIf { it.isNotBlank() }
    }

    /** 从 `window.script_muti_get_var_store=...` 或纯 JSON 中取出 JSON 对象文本。 */
    private fun extractJson(body: String): String? {
        val raw = body.trim().removePrefix("\uFEFF").trimStart()
        val start = if (raw.startsWith("{")) {
            0
        } else {
            val marker = "window.script_muti_get_var_store"
            val idx = raw.indexOf(marker)
            if (idx < 0) return null
            val eq = raw.indexOf('=', idx)
            if (eq < 0) return null
            raw.indexOf('{', eq)
        }
        if (start < 0) return null
        val end = raw.lastIndexOf('}')
        if (end <= start) return null
        return raw.substring(start, end + 1)
    }

    /** 登录失败异常，携带服务端/可读错误信息。 */
    class LoginException(message: String) : RuntimeException(message)

    /** 判断错误信息是否表示需要图形验证码。 */
    fun isCaptchaError(message: String?): Boolean {
        if (message == null) return false
        return "验证码" in message || "captcha" in message.lowercase()
    }

    /** 图形验证码会话：保持同一 cookie 会话，用于先加载验证码图片再提交登录。 */
    class CaptchaSession(private val from: String = "login") {

        var captchaId: String = generateCaptchaId()
            private set

        private val jar = MemCookieJar()
        private val client = NgaApi.loginClient(jar)

        val imageUrl: String
            get() = "$BASE/login_check_code.php?id=$captchaId&from=$from"

        fun refresh() {
            captchaId = generateCaptchaId()
        }

        /** 下载验证码图片字节（使用会话 cookie）。 */
        fun fetchImageBytes(): ByteArray {
            val req = Request.Builder()
                .url(imageUrl)
                .header("User-Agent", UA)
                .header("Referer", "$BASE/nuke.php?__lib=login&__act=account&login")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw RuntimeException("验证码加载失败 HTTP ${resp.code}")
                return resp.body?.bytes() ?: throw RuntimeException("验证码图片为空")
            }
        }

        /** 使用图形验证码登录。 */
        fun login(name: String, type: String, password: String, captchaText: String): LoginResult {
            val encPwd = RsaCipher.encrypt(password.trim())
            val prid = "P" + Random.nextDouble().toString().substring(2)
            val form = FormBody.Builder(null)
                .add("__lib", "login")
                .add("__output", "1")
                .add("__act", "login")
                .add("name", name.trim())
                .add("type", type)
                .add("password", encPwd)
                .add("rid", captchaId)
                .add("captcha", captchaText.trim())
                .add("prid", prid)
                .add("__inchst", "UTF-8")
                .build()

            val loginReq = Request.Builder()
                .url("$BASE/nuke.php")
                .header("User-Agent", UA)
                .header("Referer", "$BASE/nuke.php?__lib=login&__act=account&login")
                .post(form)
                .build()

            val loginResp = client.newCall(loginReq).execute()
            val (body, httpCode) = loginResp.use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                String(bytes, Charset.forName("GBK")) to resp.code
            }
            if (httpCode !in 200..299) throw LoginException("网络错误 HTTP $httpCode")

            val (uid, token, username) = parseLoginResult(body)
            return finalizeLoginSession(client, jar, uid, token, username)
        }

        private fun generateCaptchaId(): String =
            from + Random.nextDouble().toString().substring(2)
    }

    /** 临时 CookieJar，用于捕获登录流程中服务端下发的 Set-Cookie。 */
    internal class MemCookieJar : CookieJar {
        private val store = java.util.concurrent.CopyOnWriteArrayList<Cookie>()
        private val lock = Any()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val now = System.currentTimeMillis()
            synchronized(lock) {
                cookies.forEach { new ->
                    store.removeAll { it.name == new.name }
                    if (new.expiresAt > now && new.value.isNotBlank()) {
                        store.add(new)
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) { store.toList() }

        /** 把捕获到的 cookie 拼成请求头格式的字符串。 */
        fun cookieHeader(): String = synchronized(lock) {
            store.distinctBy { it.name }
                .filter { it.name.isNotBlank() }
                .joinToString("; ") { "${it.name}=${it.value}" }
        }
    }
}
