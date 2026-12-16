package com.ngalite.app.data

import org.json.JSONArray
import org.json.JSONObject

internal object ForumFavorites {
    private fun JSONObject.id(key: String) = optString(key).trim()
        .takeIf { it.toLongOrNull()?.let { n -> n != 0L } == true }

    fun parseForum(obj: JSONObject): Forum? {
        if (obj.optBoolean("is_forumlist") || obj.optInt("is_forumlist") == 1) return null
        val name = obj.optString("name").trim()
        if (name.isBlank() || obj.isNull("name")) return null
        val stid = obj.id("stid")
        val fid = obj.id("fid")
        if (fid == null && stid == null) return null
        return Forum(fid.orEmpty(), name, obj.optString("info").trim(), stid)
    }

    private fun checkError(obj: JSONObject) {
        val error = obj.opt("error")
        val message = when (error) {
            null, JSONObject.NULL, false, 0, "0" -> ""
            is JSONArray -> if (error.length() == 0) "" else error.optString(0).ifBlank { "收藏请求失败" }
            is JSONObject -> if (error.length() == 0) "" else error.optString("0").ifBlank { "收藏请求失败" }
            else -> error.toString()
        }
        check(message.isBlank()) { message }
        check(obj.optBoolean("success", true) && obj.optString("success") != "0") { "收藏请求失败" }
    }

    private fun decode(body: String): Any {
        val text = body.trim().removePrefix("\uFEFF").trimStart()
        return when (text.firstOrNull()) {
            '[' -> JSONArray(text)
            '{' -> JSONObject(text).also(::checkError)
            else -> error("收藏接口未返回 JSON，请检查登录状态")
        }
    }

    fun checkWrite(body: String) {
        when (val result = decode(body)) {
            is JSONArray -> for (i in 0 until result.length()) result.optJSONObject(i)?.let(::checkError)
            is JSONObject -> {
                check(result.length() > 0) { "收藏接口缺少操作结果" }
                result.optJSONObject("data")?.let(::checkError)
                result.optJSONObject("0")?.let(::checkError)
            }
        }
    }

    fun parse(body: String): List<Forum> {
        val root = decode(body)
        val payload = when {
            root !is JSONObject -> root
            root.has("data") -> root.opt("data")
            root.has("forums") -> root.opt("forums")
            root.has("0") && !root.has("1") -> root.opt("0")
            root.has("0") -> root
            else -> error("收藏响应缺少列表，已保留本地数据")
        }
        val forums = linkedMapOf<String, Forum>()
        fun collect(node: Any?, depth: Int = 0) {
            check(depth <= 8) { "收藏响应层级异常" }
            when (node) {
                is JSONObject -> {
                    checkError(node)
                    val forum = parseForum(node)
                    if (forum != null) forums.putIfAbsent(forum.requestId, forum)
                    else {
                        val keys = node.keys()
                        while (keys.hasNext()) collect(node.opt(keys.next()), depth + 1)
                    }
                }
                is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i), depth + 1)
            }
        }
        collect(payload)
        // 只允许明确的空列表清空缓存，不能把未知结构当作无收藏。
        fun empty(node: Any?): Boolean = when (node) {
            is JSONArray -> node.length() == 0 || (node.length() == 1 && empty(node.opt(0)))
            is JSONObject -> node.length() == 0 || (node.length() == 1 &&
                listOf("0", "forums", "list").any { node.has(it) && empty(node.opt(it)) })
            else -> false
        }
        check(forums.isNotEmpty() || empty(payload)) { "未识别收藏列表，已保留本地数据" }
        return forums.values.toList()
    }
}
