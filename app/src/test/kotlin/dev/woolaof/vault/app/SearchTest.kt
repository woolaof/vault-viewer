package dev.woolaof.vault.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SearchTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun vault(): File = tmp.newFolder("vault").apply {
        File(this, "笔记").mkdirs()
        File(this, "笔记/化学笔记.md").writeText("# 化学\n\n第一行 钠\n第二行 钾\n")
        File(this, "日记/2025-01-01.md").apply { parentFile?.mkdirs() }.writeText("今天看了化学书\n")
        File(this, ".obsidian/workspace.md").apply { parentFile?.mkdirs() }.writeText("化学 不该被搜到\n")
        File(this, "pic.png").writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
    }

    @Test
    fun `文件名命中排在正文命中前面`() {
        val hits = Search.run(vault(), "化学")

        assertTrue("应该有结果", hits.isNotEmpty())
        assertEquals("笔记/化学笔记.md", hits.first().path)
        assertTrue("第一条应记成文件名命中", hits.first().nameMatch)
        assertTrue(hits.any { it.path == "日记/2025-01-01.md" && !it.nameMatch })
    }

    @Test
    fun `正文命中给出所在行`() {
        val hits = Search.run(vault(), "钾")
        val hit = hits.single { it.path == "笔记/化学笔记.md" }

        assertFalse(hit.nameMatch)
        assertEquals("第二行 钾", hit.snippet)
    }

    @Test
    fun `跳过隐藏目录和二进制文件`() {
        val hits = Search.run(vault(), "化学")

        assertTrue(hits.none { it.path.startsWith(".obsidian") })
        assertTrue(hits.none { it.path.endsWith(".png") })
    }

    @Test
    fun `空关键字返回空列表`() {
        assertEquals(emptyList<Search.Hit>(), Search.run(vault(), "  "))
    }

    @Test
    fun `结果条数有上限`() {
        val root = tmp.newFolder("many")
        repeat(30) { i -> File(root, "n$i.md").writeText("关键词 $i") }

        val hits = Search.run(root, "关键词")

        assertEquals(30, hits.size)
        assertEquals("n0.md", hits.first().path)
    }

    @Test
    fun `超过 200 条时截断`() {
        val root = tmp.newFolder("huge")
        repeat(201) { i -> File(root, "n%03d.md".format(i)).writeText("关键词 $i") }

        val hits = Search.run(root, "关键词")

        assertEquals(Search.LIMIT, hits.size)
        assertEquals("截断时也要去重", Search.LIMIT, hits.map { it.path }.distinct().size)
    }
}
