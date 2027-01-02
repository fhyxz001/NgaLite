package com.ngalite.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NgaParserTest {

    @Test
    fun preservesNgaInsideThreadTitle() {
        val html = "<html><head><title>请问NGA老哥们一个问题 NGA玩家社区 P2</title></head><body></body></html>"
        assertEquals("请问NGA老哥们一个问题", NgaParser.parseThreadTitle(html))
    }

    @Test
    fun parsesPageInfoAndDeletedFloorScenario() {
        val html = """
            <html><head><title>测试贴 NGA玩家社区</title></head>
            <body>
            <script>var __PAGE = {0:'/read.php?tid=100',1:45,2:1,3:20};</script>
            <table>
                <tr class="postrow">
                    <td><a id="postauthor0" href="nuke.php?func=ucp&uid=1001" data-name="楼主A"></a></td>
                    <td><a name="l0"></a><span id="postdate0">2026-01-01</span>
                        <span id="postcontent0">正文&#8212;测试<img src="https://img.nga.cn/attachments/mon_2026/pic.jpg"/></span>
                    </td>
                </tr>
            </table>
            </body></html>
        """.trimIndent()
        val detail = NgaParser.parseDetail(html)
        assertEquals("测试贴", detail.title)
        assertEquals(3, detail.totalPages)
        assertEquals(45, detail.totalPosts)
        assertEquals(1, detail.actualPage)
        assertEquals(1, detail.posts.size)
        assertEquals("#0", detail.posts[0].floor)
        val texts = detail.posts[0].contentNodes.filterIsInstance<ContentNode.Text>().joinToString("") { it.text }
        assertTrue(texts.contains("—"))
        val imgs = detail.posts[0].contentNodes.filterIsInstance<ContentNode.Image>().map { it.url }
        assertEquals(listOf("https://img.nga.cn/attachments/mon_2026/pic.jpg"), imgs)
    }

    @Test
    fun detectsLoginRequiredPageError() {
        val html = "<html><body><div class='block_txt'>访客不能直接访问此版面，请先登录</div></body></html>"
        val err = NgaParser.parsePageError(html)
        assertNotNull(err)
        assertTrue(err!!.requiresLogin)
    }

    @Test
    fun readsMultiAvatarObjectFormat() {
        val brief = NgaParser.readUserBrief("""{"uid":12345,"username":"测试员","avatar":{"0":".a/12345_0.jpg","l":1}}""")
        assertEquals("测试员", brief.name)
        assertEquals(".a/12345_0.jpg", brief.avatar)
    }

    @Test
    fun parsesTopicAuthorPreferringOriginalAuthor() {
        val html = """
            <html><body><table>
                <tr class="topicrow">
                    <td><a class="replies">12</a></td>
                    <td><a class="topic" href="/read.php?tid=999">测试主题</a></td>
                    <td><a class="author" href="nuke.php?func=ucp&uid=10">发帖人</a></td>
                    <td><span class="replydate">1分钟前</span><a class="replyer" href="nuke.php?func=ucp&uid=20">回复人</a></td>
                </tr>
            </table></body></html>
        """.trimIndent()
        val topics = NgaParser.parseTopicList(html)
        assertEquals(1, topics.size)
        assertEquals("发帖人", topics[0].author)
        assertEquals("10", topics[0].uid)
    }

    @Test
    fun checksNgaHostAndLoginJsonParsing() {
        assertTrue(NgaApi.isNgaHost("bbs.nga.cn"))
        assertTrue(NgaApi.isNgaHost("img.nga.cn"))
        assertTrue(NgaApi.isNgaHost("ngabbs.com"))
        assertTrue(NgaApi.isNgaHost("img.nga.178.com"))
        assertFalse(NgaApi.isNgaHost("evil-nga.cn"))
        assertFalse(NgaApi.isNgaHost("nga.cn.attacker.com"))

        val body = """window.script_muti_get_var_store={"data":{"3":{"uid":12345,"token":"tok_abc","username":"\u5f20\u4e09"}}}"""
        val (uid, token, username) = NgaApi.parseLoginResult(body)
        assertEquals("12345", uid)
        assertEquals("tok_abc", token)
        assertEquals("张三", username)

        assertTrue(CookieStore.hasCompleteLoginCookie("ngaPassportUid=12345; ngaPassportCid=xyz"))
        assertFalse(CookieStore.hasCompleteLoginCookie("ngaPassportUid=0; ngaPassportCid=xyz"))
        assertEquals("张三", CookieStore.extractUsername("ngaPassportUid=12345; ngaPassportUrlencodedUname=%E5%BC%A0%E4%B8%89"))
    }
}
