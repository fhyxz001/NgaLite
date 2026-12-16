package com.ngalite.app.data

/**
 * 板块。
 *
 * [fid] 是版面 ID；合集额外带 [stid]，帖子列表必须用 stid 访问，
 * 且部分合集没有 fid。
 */
data class Forum(
    val fid: String,
    val name: String,
    val description: String = "",
    val stid: String? = null
) {
    /** 唯一标识：合集优先 stid，普通版面用 fid。收藏、最近访问与路由都用它。 */
    val requestId: String get() = stid ?: fid

    val isSubforum: Boolean get() = !stid.isNullOrBlank()
}
