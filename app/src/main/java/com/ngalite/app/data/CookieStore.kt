package com.ngalite.app.data

import android.content.Context
import android.webkit.CookieManager
import com.ngalite.app.NgaApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URLDecoder

/**
 * Cookie 持久化与登录态管理。
 *
 * - 账号密码登录、网页快捷登录或手动粘贴 Cookie 均通过此类读写；
 * - 通过 [isLoggedIn] 与 [accountName] 向 UI 实时同步会话变化；
 * - 退出登录时同步清理 OkHttp CookieJar 与系统 WebView CookieManager。
 */
object CookieStore {

    private const val PREFS = "nga_prefs"
    private const val KEY_COOKIE = "cookie"
    private const val KEY_ACCOUNT = "account_name"

    private val UID_REGEX = Regex("""(?:^|;\s*)ngaPassportUid=(\d+)(?:;|$)""")
    private val CID_REGEX = Regex("""(?:^|;\s*)ngaPassportCid=([^;\s]+)(?:;|$)""")
    private val UNAME_REGEX = Regex("""(?:^|;\s*)ngaPassportUrlencodedUname=([^;\s]+)(?:;|$)""")

    private val prefs by lazy {
        NgaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private val _isLoggedIn = MutableStateFlow(computeIsLogin(get()))
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _accountName = MutableStateFlow(getAccountName())
    val accountName: StateFlow<String> = _accountName.asStateFlow()

    fun get(): String {
        if (!NgaApp.isInitialized()) return ""
        return prefs.getString(KEY_COOKIE, "") ?: ""
    }

    fun uid(cookie: String = get()): String? = UID_REGEX
        .find(cookie)?.groupValues?.get(1)?.takeIf { it.isNotBlank() && it != "0" }

    /** 判断一段 Cookie 字符串是否包含有效的 NGA 登录凭证（uid 非 0 且含 cid 或编码用户名）。 */
    fun isValidCookieString(cookie: String): Boolean {
        val trimmed = cookie.trim()
        if (trimmed.isEmpty()) return false
        val validUid = uid(trimmed) != null
        val hasCid = CID_REGEX.find(trimmed)?.groupValues?.get(1)?.isNotBlank() == true
        val hasUname = UNAME_REGEX.find(trimmed)?.groupValues?.get(1)?.isNotBlank() == true
        return validUid && (hasCid || hasUname)
    }

    /** 严格判定完整登录会话（要求同时具备非 0 的 uid 与有效 cid），用于网页登录自动检测。 */
    fun hasCompleteLoginCookie(cookie: String): Boolean {
        val trimmed = cookie.trim()
        if (trimmed.isEmpty()) return false
        val validUid = uid(trimmed) != null
        val hasCid = CID_REGEX.find(trimmed)?.groupValues?.get(1)?.isNotBlank() == true
        return validUid && hasCid
    }

    /** 从 Cookie 的 `ngaPassportUrlencodedUname` 中解码用户名（兼容 UTF-8 / GBK）。 */
    fun extractUsername(cookie: String = get()): String? {
        val encoded = UNAME_REGEX.find(cookie)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            ?: return null
        val utf8 = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
        if (!utf8.isNullOrBlank() && '\uFFFD' !in utf8) return utf8.trim()
        val gbk = runCatching { URLDecoder.decode(encoded, "GBK") }.getOrNull()
        return gbk?.trim()?.takeIf { it.isNotBlank() }
    }

    fun save(cookie: String) {
        FavoriteStore.ensureLoaded()
        val oldUid = uid()
        val trimmed = cookie.trim()
        val newUid = uid(trimmed)
        prefs.edit().putString(KEY_COOKIE, trimmed).apply()
        NgaApi.setLoginCookies(trimmed)
        _isLoggedIn.value = computeIsLogin(trimmed)
        // 切换账号或此前未保存账号名时，从 Cookie 中自动补全昵称或 UID
        if (oldUid != newUid || getAccountName().isBlank()) {
            val fallbackName = extractUsername(trimmed) ?: newUid?.let { "UID:$it" } ?: ""
            saveAccountName(fallbackName)
        }
        FavoriteStore.onSessionChanged()
    }

    /** 保存账号名（仅用于登录态展示，非登录凭证）。 */
    fun saveAccountName(name: String) {
        val trimmed = name.trim()
        prefs.edit().putString(KEY_ACCOUNT, trimmed).apply()
        _accountName.value = trimmed
    }

    fun getAccountName(): String {
        if (!NgaApp.isInitialized()) return ""
        return prefs.getString(KEY_ACCOUNT, "") ?: ""
    }

    fun clear() {
        FavoriteStore.ensureLoaded()
        prefs.edit().remove(KEY_COOKIE).remove(KEY_ACCOUNT).apply()
        NgaApi.clearCookies()
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        _isLoggedIn.value = false
        _accountName.value = ""
        FavoriteStore.onSessionChanged()
    }

    fun isLogin(): Boolean = computeIsLogin(get())

    private fun computeIsLogin(cookie: String): Boolean = isValidCookieString(cookie)
}
