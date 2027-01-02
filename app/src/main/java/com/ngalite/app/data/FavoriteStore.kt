package com.ngalite.app.data

import android.content.Context
import com.ngalite.app.NgaApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private const val SYNC_INTERVAL_MS = 2 * 60 * 1000L

    /** 旧版本写死的默认收藏，迁移时清除。 */
    private val legacyDefaults = setOf("-7", "-7955747", "-447601")

    private val prefs by lazy {
        NgaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** 保护会话切换与本地缓存读写的原子性，防止跨账号竞态串写 */
    private val stateLock = Any()
    private val mutex = Mutex()

    private val _session = MutableStateFlow(0L)
    val session: StateFlow<Long> = _session.asStateFlow()

    @Volatile
    private var owner: String = CookieStore.uid() ?: "guest"

    @Volatile
    private var lastSyncedSession: Long = -1L

    @Volatile
    private var lastSyncedAt: Long = 0L

    private fun idsKeyFor(accountOwner: String) = "${KEY}_$accountOwner"
    private fun itemsKeyFor(accountOwner: String) = "${KEY_FORUMS}_$accountOwner"

    // 首次升级只将旧缓存归给升级时的会话，不再跨账号复用。
    init {
        if (prefs.contains(KEY)) {
            val currentOwner = owner
            prefs.edit()
                .putStringSet(idsKeyFor(currentOwner), prefs.getStringSet(KEY, emptySet())?.toSet())
                .putString(itemsKeyFor(currentOwner), prefs.getString(KEY_FORUMS, null))
                .remove(KEY).remove(KEY_FORUMS).apply()
        }
    }

    private val _favorites = MutableStateFlow(load(owner).let { current ->
        if (!prefs.getBoolean(MIGRATION_KEY, false)) {
            prefs.edit().putBoolean(MIGRATION_KEY, true).apply()
            if (current == legacyDefaults) {
                prefs.edit().remove(idsKeyFor(owner)).remove(itemsKeyFor(owner)).apply()
                return@let emptySet()
            }
        }
        current
    })
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    /** 收藏板块的元数据（含名称/合集 stid），用于展示 NGA 分类里可能不存在的板块 */
    private val _favoriteForums = MutableStateFlow(
        if (_favorites.value.isEmpty()) emptyList() else loadForums(owner).filter { it.requestId in _favorites.value }
    )
    val favoriteForums: StateFlow<List<Forum>> = _favoriteForums.asStateFlow()

    private fun load(accountOwner: String): Set<String> =
        prefs.getStringSet(idsKeyFor(accountOwner), emptySet())?.toSet().orEmpty()

    private fun loadForums(accountOwner: String): List<Forum> {
        val raw = prefs.getString(itemsKeyFor(accountOwner), null)?.takeIf { it.isNotBlank() } ?: return emptyList()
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

    /** 仅当会话版本号仍匹配时才原子写入目标账号缓存，杜绝切账号竞态串写 */
    private fun saveIfSessionMatches(
        expectedVersion: Long,
        expectedOwner: String,
        ids: Set<String>,
        forums: List<Forum>
    ): Boolean = synchronized(stateLock) {
        if (_session.value != expectedVersion || owner != expectedOwner) return false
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
        prefs.edit()
            .putStringSet(idsKeyFor(expectedOwner), ids)
            .putString(itemsKeyFor(expectedOwner), arr.toString())
            .apply()
        _favoriteForums.value = forums
        _favorites.value = ids
        true
    }

    // 在 Cookie 更新前初始化，确保旧版无账号标识的缓存归入原会话。
    fun ensureLoaded() = Unit

    fun onSessionChanged() {
        synchronized(stateLock) {
            val nextOwner = CookieStore.uid() ?: "guest"
            owner = nextOwner
            val ids = load(nextOwner)
            _favoriteForums.value = loadForums(nextOwner).filter { it.requestId in ids }
            _favorites.value = ids
            lastSyncedSession = -1L
            lastSyncedAt = 0L
            _session.value++
        }
    }

    /**
     * 拉取云端收藏板块；非强制模式在同会话同步间隔内跳过，避免频繁切换页面时重复请求。
     */
    suspend fun refresh(force: Boolean = false): String? {
        if (!CookieStore.isLogin()) return null
        val (version, currentOwner) = synchronized(stateLock) { _session.value to owner }
        if (!force &&
            lastSyncedSession == version &&
            System.currentTimeMillis() - lastSyncedAt < SYNC_INTERVAL_MS
        ) {
            return null
        }
        return mutex.withLock {
            val latestVersion = synchronized(stateLock) { _session.value }
            if (latestVersion != version) return@withLock null
            if (!force &&
                lastSyncedSession == version &&
                System.currentTimeMillis() - lastSyncedAt < SYNC_INTERVAL_MS
            ) {
                return@withLock null
            }
            try {
                val forums = withContext(Dispatchers.IO) { NgaApi.fetchFavoriteForums() }
                if (saveIfSessionMatches(version, currentOwner, forums.map { it.requestId }.toSet(), forums)) {
                    lastSyncedSession = version
                    lastSyncedAt = System.currentTimeMillis()
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val stillSame = synchronized(stateLock) { _session.value == version }
                if (stillSame) e.message ?: "网络异常" else null
            }
        }
    }

    /** 捕获点击时的目标状态，避免排队期间的刷新把添加变成删除。 */
    suspend fun toggleSynced(forum: Forum): String? {
        val (version, currentOwner) = synchronized(stateLock) { _session.value to owner }
        val id = forum.requestId
        val add = id !in _favorites.value
        return mutex.withLock {
            val (latestVersion, latestOwner) = synchronized(stateLock) { _session.value to owner }
            if (version != latestVersion || currentOwner != latestOwner) return@withLock null
            val ids = _favorites.value
            val items = _favoriteForums.value
            if (add == (id in ids)) return@withLock null
            val nextIds = if (add) ids + id else ids - id
            val nextItems = if (add) items.filterNot { it.requestId == id } + forum
            else items.filterNot { it.requestId == id }
            if (!saveIfSessionMatches(version, currentOwner, nextIds, nextItems)) return@withLock null
            if (!CookieStore.isLogin()) return@withLock null
            // 离开板块时也要完成已开始的写入或回滚。
            withContext(NonCancellable) {
                try {
                    withContext(Dispatchers.IO) {
                        if (synchronized(stateLock) { _session.value == version }) {
                            NgaApi.setForumFavorite(forum, add)
                        }
                    }
                    null
                } catch (e: Exception) {
                    if (synchronized(stateLock) { _session.value != version }) return@withContext null
                    saveIfSessionMatches(version, currentOwner, ids, items)
                    e.message ?: "网络异常"
                }
            }
        }
    }
}
