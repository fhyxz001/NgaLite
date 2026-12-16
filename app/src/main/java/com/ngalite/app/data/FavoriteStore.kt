package com.ngalite.app.data

import android.content.Context
import com.ngalite.app.NgaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 收藏板块持久化：记录板块标识（合集为 stid，普通版面为 fid）集合与板块元数据，
 * 并通过 StateFlow 跨页面同步。
 *
 * 登录后由 NGA 收藏接口整体覆盖；未登录时仅保存在本地。
 */
object FavoriteStore {

    private const val PREFS = "nga_prefs"
    private const val KEY = "favorite_forums"
    private const val KEY_FORUMS = "favorite_forum_items"
    private const val MIGRATION_KEY = "favorite_dynamic_migrated"

    /** 旧版本写死的默认收藏，迁移时清除。 */
    private val legacyDefaults = setOf("-7", "-7955747", "-447601")

    private val prefs by lazy {
        NgaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private val _favorites = MutableStateFlow(load().let { current ->
        // 旧版本的默认收藏是写死的，升级后不再保留；用户自己的收藏不受影响
        if (!prefs.getBoolean(MIGRATION_KEY, false)) {
            prefs.edit().putBoolean(MIGRATION_KEY, true).apply()
            if (current == legacyDefaults) {
                prefs.edit().remove(KEY).remove(KEY_FORUMS).apply()
                return@let emptySet()
            }
        }
        current
    })
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    /** 收藏板块的元数据（含名称/合集 stid），用于展示 NGA 分类里可能不存在的板块 */
    private val _favoriteForums = MutableStateFlow(
        if (_favorites.value.isEmpty()) emptyList() else loadForums().filter { it.requestId in _favorites.value }
    )
    val favoriteForums: StateFlow<List<Forum>> = _favoriteForums.asStateFlow()

    private fun load(): Set<String> =
        prefs.getStringSet(KEY, emptySet())?.toSet().orEmpty()

    private fun loadForums(): List<Forum> {
        val raw = prefs.getString(KEY_FORUMS, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val fid = obj.optString("fid")
                    val stid = obj.optString("stid").takeIf { it.isNotBlank() }
                    val name = obj.optString("name")
                    if (name.isBlank() || (fid.isBlank() && stid == null)) continue
                    add(
                        Forum(
                            fid = fid,
                            name = name,
                            description = obj.optString("description"),
                            stid = stid
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveForums(forums: List<Forum>) {
        val arr = JSONArray()
        forums.forEach { forum ->
            arr.put(
                JSONObject().apply {
                    put("fid", forum.fid)
                    put("name", forum.name)
                    put("description", forum.description)
                    forum.stid?.let { put("stid", it) }
                }
            )
        }
        prefs.edit().putString(KEY_FORUMS, arr.toString()).apply()
    }

    fun getFavorites(): Set<String> = _favorites.value

    /** NGA 账号收藏同步：用远程返回的板块整体替换本地集合与元数据。 */
    fun setAllForums(forums: List<Forum>) {
        val distinct = forums.distinctBy { it.requestId }
        val ids = distinct.map { it.requestId }.toSet()
        _favoriteForums.value = distinct
        saveForums(distinct)
        if (ids != _favorites.value) {
            _favorites.value = ids
            prefs.edit().putStringSet(KEY, ids).apply()
        }
    }

    /**
     * 切换收藏。
     * @return true 表示切换后处于已收藏状态
     */
    fun toggle(fid: String, forum: Forum? = null): Boolean {
        val current = _favorites.value.toMutableSet()
        val nowFavorite = if (fid in current) {
            current.remove(fid)
            _favoriteForums.value = _favoriteForums.value.filterNot { it.requestId == fid }.also(::saveForums)
            false
        } else {
            current.add(fid)
            if (forum != null) {
                _favoriteForums.value =
                    (_favoriteForums.value.filterNot { it.requestId == fid } + forum).also(::saveForums)
            }
            true
        }
        val snapshot = current.toSet()
        _favorites.value = snapshot
        prefs.edit().putStringSet(KEY, snapshot).apply()
        return nowFavorite
    }

    fun isFavorite(fid: String): Boolean = fid in _favorites.value

    /**
     * 切换收藏并同步到 NGA。
     *
     * 本地立即生效；登录状态下调用 NGA 收藏接口，失败时回滚本地状态。
     * @return null 表示成功（或未登录，仅本地生效），否则为失败原因
     */
    suspend fun toggleSynced(forum: Forum): String? {
        val favorite = toggle(forum.requestId, forum)
        if (!CookieStore.isLogin()) return null
        val error = withContext(Dispatchers.IO) {
            runCatching { NgaApi.setForumFavorite(forum.requestId, favorite) }.exceptionOrNull()
        }
        if (error != null) {
            toggle(forum.requestId, forum)
            return error.message ?: "网络异常"
        }
        return null
    }
}
