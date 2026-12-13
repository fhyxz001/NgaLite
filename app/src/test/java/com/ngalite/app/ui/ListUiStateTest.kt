package com.ngalite.app.ui

import com.ngalite.app.data.Topic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ListUiStateTest {
    private val first = Topic("1", "标题", "0", "作者", "", listOf("preview"))

    @Test fun refreshStopsPaginationAndClearsErrors() {
        val state = ListUiState.Success(listOf(first), page = 3, isLoadingMore = true,
            loadMoreError = "failed").refreshing()
        assertFalse(state.canAppend)
        assertFalse(state.isLoadingMore)
        assertNull(state.loadMoreError)
        assertEquals(3, state.page)
        assertEquals(listOf(first), state.topics)
    }

    @Test fun appendKeepsPreviewsAndUniqueKeys() {
        val next = first.copy(tid = "2")
        val state = ListUiState.Success(listOf(first), isLoadingMore = true)
            .append(listOf(first.copy(previewImages = emptyList()), next, next))
        assertEquals(listOf(first, next), state.topics)
        assertEquals(2, state.page)
        assertFalse(state.isLoadingMore)
    }

    @Test fun repeatedPageEndsPagination() {
        val state = ListUiState.Success(listOf(first)).append(listOf(first))
        assertFalse(state.canAppend)
        assertEquals(listOf(first), state.topics)
    }
}
