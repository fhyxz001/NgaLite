package com.ngalite.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ForumFavoritesTest {
    private val normal = """{"fid":-7,"name":"水区","stid":null}"""
    private val group = """{"fid":-7,"stid":"42","name":"合集"}"""

    @Test fun preservesBothTopLevelEntries() {
        assertEquals(listOf("-7", "42"), ForumFavorites.parse("""{"0":$normal,"1":$group}""").map { it.requestId })
    }

    @Test fun readsWrappedAndNestedLists() {
        for (body in listOf("""{"data":{"0":[$normal,$group,$normal]}}""", "[[$normal,$group]]",
            """{"0":{"0":$normal,"1":$group}}""", """{"forums":[$normal,$group]}""")) {
            assertEquals(listOf("-7", "42"), ForumFavorites.parse(body).map { it.requestId })
        }
    }

    @Test fun acceptsExplicitEmptyLists() {
        for (body in listOf("[]", "[[]]", """{"0":{}}""", """{"data":[]}""")) {
            assertEquals(emptyList<Forum>(), ForumFavorites.parse(body))
        }
    }

    @Test fun rejectsUnknownOrFailedResponses() {
        for (body in listOf("{}", "<html>", """{"0":[{"fid":1}]}""", """{"error":["登录失效"],"0":[]}""",
            """{"data":{"error":"失败"}}""", """{"0":null}""")) {
            assertThrows(IllegalStateException::class.java) { ForumFavorites.parse(body) }
        }
    }

    @Test fun handlesArrayWriteResponsesAndNestedFailures() {
        ForumFavorites.checkWrite("[1]")
        ForumFavorites.checkWrite("""{"error":0,"success":true}""")
        for (body in listOf("""[{"error":["登录失效"]}]""", """{"success":false}""", """{"0":{"error":"失败"}}""")) {
            assertThrows(IllegalStateException::class.java) { ForumFavorites.checkWrite(body) }
        }
    }
}
