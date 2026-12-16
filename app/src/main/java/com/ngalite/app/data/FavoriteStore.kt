package com.ngalite.app.data

import android.content.Context
import com.ngalite.app.NgaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * 收藏板块持久化：记录板块标识（合集为 stid，普通版面为 fid）集合，
 * 并通过 StateFlow 跨页面同步。
 *
 * 登录后由 NGA 收藏接口整体覆盖；未登录时仅保存在本地。
 */
object FavoriteStore {

    private const val PREFS = "nga_prefs"
    private const val KEY = "favorite_forums"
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
                prefs.edit().remove(KEY).apply()
                return@let emptySet()
            }
        }
        current
    })
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private fun load(): Set<String> =
        prefs.getStringSet(KEY, emptySet())?.toSet().orEmpty()

    fun getFavorites(): Set<String> = _favorites.value

    /** NGA 账号收藏同步：整体替换本地集合。 */
    fun setAll(fids: Set<String>) {
        if (fids == _favorites.value) return
        _favorites.value = fids
        prefs.edit().putStringSet(KEY, fids).apply()
    }

    /**
     * 切换收藏。
     * @return true 表示切换后处于已收藏状态
     */
    fun toggle(fid: String): Boolean {
        val current = _favorites.value.toMutableSet()
        val nowFavorite = if (fid in current) {
            current.remove(fid)
            false
        } else {
            current.add(fid)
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
        val favorite = toggle(forum.requestId)
        if (!CookieStore.isLogin()) return null
        val error = withContext(Dispatchers.IO) {
            runCatching { NgaApi.setForumFavorite(forum.requestId, favorite) }.exceptionOrNull()
        }
        if (error != null) {
            toggle(forum.requestId)
            return error.message ?: "网络异常"
        }
        return null
    }
}
