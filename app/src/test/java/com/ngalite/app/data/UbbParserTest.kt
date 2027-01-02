package com.ngalite.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UbbParserTest {

    @Test
    fun parsesExternalAndRelativeImagesIncludingSizedTag() {
        val raw = "[img]https://example.com/a.png[/img] [img=100,200]./mon_202601/b.jpg[/img] [img]//cdn.test.com/c.webp[/img]"
        val images = UbbParser.parse(raw).filterIsInstance<ContentNode.Image>().map { it.url }
        assertEquals(
            listOf(
                "https://example.com/a.png",
                "https://img.nga.cn/attachments/mon_202601/b.jpg",
                "https://cdn.test.com/c.webp"
            ),
            images
        )
    }

    @Test
    fun strayClosingTagsDoNotBreakSubsequentTags() {
        val raw = "前缀[/img]文字[img]./mon_202601/ok.jpg[/img] 还有[/quote][quote]内部引用[/quote]"
        val nodes = UbbParser.parse(raw)
        assertEquals(
            listOf("https://img.nga.cn/attachments/mon_202601/ok.jpg"),
            nodes.filterIsInstance<ContentNode.Image>().map { it.url }
        )
        assertEquals(
            listOf("内部引用"),
            nodes.filterIsInstance<ContentNode.Quote>().map { it.content }
        )
    }

    @Test
    fun handlesNestedQuotesAndCollapse() {
        val raw = "[quote]外层[quote]内层[/quote]尾部[/quote][collapse=剧透警告]隐藏的[B]真相[/B][/collapse]"
        val nodes = UbbParser.parse(raw)
        val quotes = nodes.filterIsInstance<ContentNode.Quote>()
        val collapses = nodes.filterIsInstance<ContentNode.Collapse>()
        assertEquals(1, quotes.size)
        assertTrue(quotes.first().content.contains("外层"))
        assertTrue(quotes.first().content.contains("内层"))
        assertTrue(quotes.first().content.contains("尾部"))
        assertEquals(1, collapses.size)
        assertEquals("剧透警告", collapses.first().title)
        assertEquals("隐藏的真相", collapses.first().content)
    }

    @Test
    fun parsesUbbUrlsBareUrlsAndCaseInsensitiveStripping() {
        val raw = "[B]加粗[/B] [url=https://bbs.nga.cn/read.php?tid=123]原帖[/url] 和 https://example.org/test。"
        val nodes = UbbParser.parse(raw)
        val links = nodes.filterIsInstance<ContentNode.Link>()
        assertEquals(2, links.size)
        assertEquals(ContentNode.Link("https://bbs.nga.cn/read.php?tid=123", "原帖"), links[0])
        assertEquals(ContentNode.Link("https://example.org/test", "https://example.org/test"), links[1])
        val text = nodes.filterIsInstance<ContentNode.Text>().joinToString("") { it.text }
        assertTrue(text.contains("加粗"))
        assertTrue(!text.contains("[B]") && !text.contains("[/B]"))
    }
}
