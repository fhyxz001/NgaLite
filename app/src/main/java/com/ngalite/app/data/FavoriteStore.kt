package com.ngalite.app.data

import android.content.Context
import com.ngalite.app.NgaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    private val mutex = Mutex()
    private val _session = MutableStateFlow(0L)
    val session = _session.asStateFlow()
    private var owner = CookieStore.uid() ?: "guest"
    private val idsKey get() = "${KEY}_$owner"
    private val itemsKey get() = "${KEY_FORUMS}_$owner"

    // 首次升级只将旧缓存归给升级时的会话，不再跨账号复用。
    init {
        if (prefs.contains(KEY)) {
            prefs.edit().putStringSet(idsKey, prefs.getStringSet(KEY, emptySet())?.toSet())
                .putString(itemsKey, prefs.getString(KEY_FORUMS, null))
                .remove(KEY).remove(KEY_FORUMS).apply()
        }
    }

    private val _favorites = MutableStateFlow(load().let { current ->
        // 旧版本的默认收藏是写死的，升级后不再保留；用户自己的收藏不受影响
        if (!prefs.getBoolean(MIGRATION_KEY, false)) {
            prefs.edit().putBoolean(MIGRATION_KEY, true).apply()
            if (current == legacyDefaults) {
                prefs.edit().remove(idsKey).remove(itemsKey).apply()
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
        prefs.getStringSet(idsKey, emptySet())?.toSet().orEmpty()

    private fun loadForums(): List<Forum> {
        val raw = prefs.getString(itemsKey, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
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

    private fun save(ids: Set<String>, forums: List<Forum>) {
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
        prefs.edit().putStringSet(idsKey, ids).putString(itemsKey, arr.toString()).apply()
        _favoriteForums.value = forums
        _favorites.value = ids
    }

    // 在 Cookie 更新前初始化，确保旧版无账号标识的缓存归入原会话。
    fun ensureLoaded() = Unit

    fun onSessionChanged() {
        owner = CookieStore.uid() ?: "guest"
        val ids = load()
        _favoriteForums.value = loadForums().filter { it.requestId in ids }
        _favorites.value = ids
        _session.value++
    }

    suspend fun refresh(): String? {
        if (!CookieStore.isLogin()) return null
        val version = session.value
        return mutex.withLock {
            if (session.value != version) return@withLock null
            try {
                val forums = withContext(Dispatchers.IO) { NgaApi.fetchFavoriteForums() }
                if (session.value == version) save(forums.map { it.requestId }.toSet(), forums)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (session.value == version) e.message ?: "网络异常" else null
            }
        }
    }

    /** 捕获点击时的目标状态，避免排队期间的刷新把添加变成删除。 */
    suspend fun toggleSynced(forum: Forum): String? {
        val version = session.value
        val id = forum.requestId
        val add = id !in _favorites.value
        return mutex.withLock {
            if (version != session.value) return@withLock null
            val ids = _favorites.value
            val items = _favoriteForums.value
            if (add == (id in ids)) return@withLock null
            if (add) save(ids + id, items + forum)
            else save(ids - id, items.filterNot { it.requestId == id })
            if (!CookieStore.isLogin()) return@withLock null
            // 离开板块时也要完成已开始的写入或回滚。
            withContext(NonCancellable) {
                try {
                    withContext(Dispatchers.IO) {
                        if (version == session.value) NgaApi.setForumFavorite(id, add)
                    }
                    null
                } catch (e: Exception) {
                    if (version != session.value) return@withContext null
                    save(ids, items)
                    e.message ?: "网络异常"
                }
            }
        }
    }
}
