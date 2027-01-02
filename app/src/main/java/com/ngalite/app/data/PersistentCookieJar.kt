package com.ngalite.app.data

import android.content.Context
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject

/**
 * 持久化 CookieJar：自动保存服务端下发的 Cookie，并在后续请求中携带。
 *
 * - 未登录时，NGA 会下发访客 Cookie，持久化后可避免 403。
 * - 登录后，由 [CookieStore] 保存的登录 Cookie 也会通过 [saveCookies] 注入到这里。
 * - 完整持久化 name/value/domain/path/expiresAt，避免过期删除 Cookie 重启复活及同名重复累积。
 */
class PersistentCookieJar(context: Context) : CookieJar {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val store = java.util.concurrent.ConcurrentHashMap<String, MutableList<Cookie>>()
    private val lock = Any()

    init {
        val now = System.currentTimeMillis()
        prefs.all.forEach { (key, value) ->
            if (!key.startsWith(HOST_PREFIX)) return@forEach
            val host = key.removePrefix(HOST_PREFIX)
            val raw = value as? String ?: return@forEach
            val cookies = deserialize(raw, host).filter { it.expiresAt > now }
            if (cookies.isNotEmpty()) {
                store[host] = cookies.toMutableList()
            }
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val host = url.host
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val list = store.getOrPut(host, ::mutableListOf)
            cookies.forEach { incoming ->
                // 按 Cookie 名称去重，避免 domain 格式差异（bbs.nga.cn vs nga.cn）造成同名累积
                list.removeAll { it.name == incoming.name }
                // 服务端下发过期 Cookie（如 Max-Age=0）表示删除，仅保留未过期且值非空的 Cookie
                if (incoming.expiresAt > now && incoming.value.isNotBlank()) {
                    list.add(incoming)
                }
            }
            if (list.isEmpty()) {
                store.remove(host)
                prefs.edit().remove("$HOST_PREFIX$host").apply()
            } else {
                persist(host, list)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val list = store[url.host] ?: return emptyList()
            val valid = list.filter { it.expiresAt > now }
            if (valid.size != list.size) {
                if (valid.isEmpty()) {
                    store.remove(url.host)
                    prefs.edit().remove("$HOST_PREFIX${url.host}").apply()
                } else {
                    store[url.host] = valid.toMutableList()
                    persist(url.host, valid)
                }
            }
            return valid.toList()
        }
    }

    /** 直接注入一串 Cookie（用于登录成功后把登录态写入 jar）。 */
    fun saveCookies(url: HttpUrl, cookieHeader: String) {
        val cookies = cookieHeader.split(";")
            .map { it.trim() }
            .mapNotNull { parseLegacyPair(it, url.host) }
        saveFromResponse(url, cookies)
    }

    fun clear() {
        synchronized(lock) {
            store.clear()
            prefs.edit().clear().apply()
        }
    }

    private fun persist(host: String, cookies: List<Cookie>) {
        val arr = JSONArray()
        cookies.forEach { cookie ->
            arr.put(
                JSONObject().apply {
                    put("name", cookie.name)
                    put("value", cookie.value)
                    put("domain", cookie.domain)
                    put("path", cookie.path)
                    put("expiresAt", cookie.expiresAt)
                    put("secure", cookie.secure)
                    put("httpOnly", cookie.httpOnly)
                    put("hostOnly", cookie.hostOnly)
                }
            )
        }
        prefs.edit().putString("$HOST_PREFIX$host", arr.toString()).apply()
    }

    private fun deserialize(raw: String, fallbackHost: String): List<Cookie> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("[")) {
            return runCatching {
                val arr = JSONArray(trimmed)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        val value = obj.optString("value").trim()
                        if (name.isBlank() || value.isBlank()) continue
                        val domain = obj.optString("domain").trim().ifBlank { fallbackHost }
                        val path = obj.optString("path").trim().ifBlank { "/" }
                        val expiresAt = obj.optLong("expiresAt", Long.MAX_VALUE)
                        val builder = Cookie.Builder()
                            .name(name)
                            .value(value)
                            .path(path)
                            .expiresAt(expiresAt)
                        if (obj.optBoolean("hostOnly", false)) {
                            builder.hostOnlyDomain(domain)
                        } else {
                            builder.domain(domain)
                        }
                        if (obj.optBoolean("secure", false)) builder.secure()
                        if (obj.optBoolean("httpOnly", false)) builder.httpOnly()
                        runCatching { builder.build() }.getOrNull()?.let(::add)
                    }
                }
            }.getOrDefault(emptyList())
        }
        // 兼容旧版本 "name=value; name2=value2" 存储格式
        return trimmed.split("; ").mapNotNull { parseLegacyPair(it, fallbackHost) }
    }

    private fun parseLegacyPair(str: String, host: String): Cookie? {
        val eq = str.indexOf('=')
        if (eq <= 0) return null
        val name = str.substring(0, eq).trim()
        val value = str.substring(eq + 1).trim()
        if (name.isBlank() || value.isBlank()) return null
        return runCatching {
            Cookie.Builder()
                .name(name)
                .value(value)
                .domain(host)
                .path("/")
                .build()
        }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "nga_persistent_cookies"
        private const val HOST_PREFIX = "host_"
    }
}
