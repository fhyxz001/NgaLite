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
import java.io.File

/** 按分类分组的板块列表 */
data class ForumCategory(
    val name: String,
    val forums: List<Forum>
)

/**
 * 板块数据仓库：
 * 1. 优先使用上次从 NGA 获取并缓存到独立文件的分类数据；
 * 2. 没有缓存时读取内置 assets/bk.json 兜底；
 * 3. 向 NGA 刷新最新分类，仅成功后更新刷新时间戳并覆盖缓存。
 */
object ForumRepository {

    private const val LEGACY_PREFS = "nga_prefs"
    private const val LEGACY_KEY_CATEGORIES = "forum_categories_json"
    private const val CACHE_FILE_NAME = "forum_categories_cache.json"
    private const val REFRESH_INTERVAL_MS = 10 * 60 * 1000L

    private val lock = Any()

    private val _categories = MutableStateFlow<List<ForumCategory>>(emptyList())
    val categoriesFlow: StateFlow<List<ForumCategory>> = _categories.asStateFlow()

    @Volatile
    private var _allForums: List<Forum> = emptyList()

    @Volatile
    private var forumById: Map<String, Forum> = emptyMap()

    @Volatile
    private var lastRefreshAt = 0L

    val categories: List<ForumCategory> get() = _categories.value
    val allForums: List<Forum> get() = _allForums
    val isLoaded: Boolean get() = _categories.value.isNotEmpty()

    private val cacheFile: File by lazy {
        File(NgaApp.instance.filesDir, CACHE_FILE_NAME)
    }

    /** 按 [Forum.requestId]（合集 stid / 普通 fid）查找板块。 */
    fun findForum(id: String): Forum? = forumById[id]
        ?: FavoriteStore.favoriteForums.value.firstOrNull { it.requestId == id }

    /** 同步加载本地数据（缓存或内置），供 Application 预加载与 IO 线程调用。 */
    fun load(context: Context) {
        if (isLoaded) return
        synchronized(lock) {
            if (isLoaded) return
            applyCategories(loadCached(context) ?: loadBundled(context))
        }
    }

    /** 确保本地数据已加载（不触发网络）。 */
    suspend fun ensureLoadedAsync(context: Context) = withContext(Dispatchers.IO) {
        load(context)
    }

    /**
     * 从 NGA 拉取最新板块分类，成功后才更新刷新时间戳并写入缓存，失败后下次可立即重试。
     *
     * @param force 忽略刷新间隔强制请求
     * @return true 表示拿到了新数据
     */
    suspend fun refresh(context: Context, force: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            if (!force && !isStale()) return@withContext false
            val remote = runCatching { NgaApi.fetchForumCategories() }.getOrNull()
            if (remote.isNullOrEmpty()) return@withContext false
            lastRefreshAt = System.currentTimeMillis()
            applyCategories(remote)
            saveCache(remote)
            true
        }

    private fun isStale(): Boolean =
        !isLoaded || lastRefreshAt == 0L || System.currentTimeMillis() - lastRefreshAt > REFRESH_INTERVAL_MS

    private fun applyCategories(list: List<ForumCategory>) {
        if (list.isEmpty()) return
        _allForums = list.flatMap { it.forums }
        forumById = _allForums.associateBy { it.requestId }
        _categories.value = list
    }

    private fun loadCached(context: Context): List<ForumCategory>? {
        val fileRaw = runCatching {
            if (cacheFile.exists()) cacheFile.readText(Charsets.UTF_8) else null
        }.getOrNull()
        if (!fileRaw.isNullOrBlank()) {
            val parsed = runCatching { parseCached(JSONArray(fileRaw)) }.getOrNull()?.takeIf { it.isNotEmpty() }
            if (parsed != null) return parsed
        }
        // 兼容迁移旧版本存放在 SharedPreferences 中的板块缓存，并立即移除以瘦身 nga_prefs
        val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val legacyRaw = legacyPrefs.getString(LEGACY_KEY_CATEGORIES, null)?.takeIf { it.isNotBlank() }
            ?: return null
        val parsed = runCatching { parseCached(JSONArray(legacyRaw)) }.getOrNull()?.takeIf { it.isNotEmpty() }
        if (parsed != null) {
            runCatching { cacheFile.writeText(legacyRaw, Charsets.UTF_8) }
        }
        legacyPrefs.edit().remove(LEGACY_KEY_CATEGORIES).apply()
        return parsed
    }

    private fun parseCached(root: JSONArray): List<ForumCategory> {
        val categories = mutableListOf<ForumCategory>()
        for (i in 0 until root.length()) {
            val item = root.optJSONObject(i) ?: continue
            val name = item.optString("name")
            val forums = item.optJSONArray("forums") ?: continue
            val list = mutableListOf<Forum>()
            for (j in 0 until forums.length()) {
                val forum = forums.optJSONObject(j) ?: continue
                val fid = forum.optString("fid")
                val stid = forum.optString("stid").takeIf { it.isNotBlank() }
                if (fid.isBlank() && stid == null) continue
                list.add(
                    Forum(
                        fid = fid,
                        name = forum.optString("name"),
                        description = forum.optString("description"),
                        stid = stid
                    )
                )
            }
            if (list.isNotEmpty()) categories.add(ForumCategory(name, list))
        }
        return categories
    }

    private fun saveCache(categories: List<ForumCategory>) {
        val root = JSONArray()
        categories.forEach { category ->
            val forums = JSONArray()
            category.forums.forEach { forum ->
                forums.put(
                    JSONObject().apply {
                        put("fid", forum.fid)
                        put("name", forum.name)
                        put("description", forum.description)
                        forum.stid?.let { put("stid", it) }
                    }
                )
            }
            root.put(
                JSONObject().apply {
                    put("name", category.name)
                    put("forums", forums)
                }
            )
        }
        runCatching {
            val tmp = File(cacheFile.parentFile, "$CACHE_FILE_NAME.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    /** 内置板块数据兜底：assets/bk.json 为「分类 → 板块数组」结构。 */
    private fun loadBundled(context: Context): List<ForumCategory> = runCatching {
        val json = context.assets.open("bk.json").bufferedReader().use { it.readText() }
        val root = JSONObject(json)
        val categories = mutableListOf<ForumCategory>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val arr = root.optJSONArray(key) ?: continue
            val forums = mutableListOf<Forum>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val fid = item.optString("id").takeIf { it.isNotBlank() && it != "0" } ?: continue
                forums.add(
                    Forum(
                        fid = fid,
                        name = item.optString("name"),
                        description = item.optString("description")
                    )
                )
            }
            if (forums.isNotEmpty()) categories.add(ForumCategory(key, forums))
        }
        categories
    }.getOrDefault(emptyList())
}
