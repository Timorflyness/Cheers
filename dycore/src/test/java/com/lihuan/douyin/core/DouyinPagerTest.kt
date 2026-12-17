package com.lihuan.douyin.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 离线单测：游标 / 换批 / 去重 —— 不联网，不需要 Android runtime。
 */
class DouyinPagerTest {

    private fun aweme(id: String) = Aweme(id = id, desc = "v$id")

    private fun page(ids: List<String>, next: Int, hasMore: Boolean = true, ref: Int = 0) =
        FeedPage(items = ids.map(::aweme), nextCursor = next, hasMore = hasMore, refreshIndex = ref)

    private class FakeSource(private val pages: ArrayDeque<FeedPage>) : PageSource {
        val calls = ArrayList<Triple<Int, Int, Int>>()
        override suspend fun page(cursor: Int, count: Int, refreshIndex: Int): FeedPage {
            calls.add(Triple(cursor, count, refreshIndex))
            return pages.removeFirstOrNull()
                ?: FeedPage(emptyList(), cursor + 20, false, refreshIndex)
        }
    }

    @Test
    fun cursorMovesForwardEvenWhenServerReturnsZero() {
        // 服务端 max_cursor 恒为 0：next_cursor 传 0 也不能原地打转
        val src = FakeSource(ArrayDeque(listOf(page(listOf("a"), 0), page(listOf("b"), 0))))
        val pager = DouyinPager(src)
        val r = runBlocking { pager.next(n = 2, maxRounds = 2) }
        assertEquals(listOf("a", "b"), r.items.map { it.id })
        assertEquals(40, r.cursor)
        assertEquals(listOf(0, 20), src.calls.map { it.first })
    }

    @Test
    fun dedupeNeverReturnsSameIdTwice() {
        val src = FakeSource(
            ArrayDeque(
                listOf(
                    page(listOf("a", "b"), 20),
                    page(listOf("b", "c"), 40),
                    page(listOf("c", "d"), 60),
                ),
            ),
        )
        val pager = DouyinPager(src)
        val r1 = runBlocking { pager.next(n = 2, maxRounds = 1) }
        val r2 = runBlocking { pager.next(n = 2, maxRounds = 2) }
        assertEquals(listOf("a", "b"), r1.items.map { it.id })
        assertEquals(listOf("c", "d"), r2.items.map { it.id })
        assertTrue(pager.seenRecently("a"))
        assertTrue(pager.seenRecently("d"))
    }

    @Test
    fun rotateBatchWhenPageIsLowYield() {
        val src = FakeSource(
            ArrayDeque(
                listOf(
                    page(listOf("a", "b"), 20), // 2 条新：不换批
                    page(listOf("b"), 40),      // 0 条新：换批 0→1
                    page(listOf("c"), 60),      // 1 条新：换批 1→2
                ),
            ),
        )
        val pager = DouyinPager(src)
        runBlocking { pager.next(n = 3, maxRounds = 3) }
        assertEquals(listOf(0, 0, 1), src.calls.map { it.third })
        assertEquals(2, pager.refreshIndex)
    }

    @Test
    fun newBatchResetsCursorAndRotatesIndex() {
        val pager = DouyinPager(FakeSource(ArrayDeque(listOf(page(listOf("a"), 20)))))
        runBlocking { pager.next(n = 1, maxRounds = 1) }
        assertEquals(20, pager.cursor)
        // 这一页只有 1 条新货 → 取完就自动换了一档（0→1）
        assertEquals(1, pager.refreshIndex)
        pager.newBatch()
        assertEquals(0, pager.cursor)
        assertEquals(2, pager.refreshIndex)
    }

    @Test
    fun seenWindowIsCapped() {
        val pager = DouyinPager(FakeSource(ArrayDeque()), seenLimit = 3)
        pager.markSeen(listOf("1", "2", "3", "4"))
        assertFalse(pager.seenRecently("1"))
        assertTrue(pager.seenRecently("4"))
    }

    @Test
    fun stopsWhenNoMorePages() {
        val src = FakeSource(ArrayDeque(listOf(page(listOf("a"), 20, hasMore = false))))
        val pager = DouyinPager(src)
        val r = runBlocking { pager.next(n = 10, maxRounds = 5) }
        assertEquals(1, r.items.size)
        assertFalse(r.hasMore)
        assertEquals(1, src.calls.size)
    }
}
