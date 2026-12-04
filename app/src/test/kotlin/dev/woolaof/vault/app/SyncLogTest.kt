package dev.woolaof.vault.app

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncLogTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("sync-log", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `只留最近 50 条且最新在前`() {
        val log = SyncLog(ctx)
        repeat(51) { i -> log.ok("同步", "第 $i 条") }

        val entries = log.entries()

        assertEquals(50, entries.size)
        assertEquals("第 50 条", entries.first().detail)
        assertEquals("第 1 条", entries.last().detail)
    }

    @Test
    fun `失败记录标记为失败`() {
        SyncLog(ctx).fail("推送", "冲突 2 个")

        val entry = SyncLog(ctx).entries().single()

        assertFalse(entry.ok)
        assertEquals("推送", entry.action)
        assertEquals("冲突 2 个", entry.detail)
    }

    @Test
    fun `asText 带标记和缩进明细`() {
        SyncLog(ctx).ok("同步", "下载 1")

        val text = SyncLog(ctx).asText()

        assertTrue(text, text.contains("[OK] "))
        assertTrue(text, text.contains("同步"))
        assertTrue(text, text.contains("    下载 1"))
    }

    @Test
    fun `坏掉的记录当成空`() {
        ctx.getSharedPreferences("sync-log", Context.MODE_PRIVATE).edit()
            .putString("entries", "{坏的").commit()

        assertEquals(emptyList<SyncLog.Entry>(), SyncLog(ctx).entries())
        assertEquals("还没有同步记录\n", SyncLog(ctx).asText())
    }
}
