package dev.woolaof.vault.core

import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SyncEngineTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var fake: FakeGitHub
    private lateinit var api: GitHubApi
    private lateinit var dir: File

    @Before
    fun setUp() {
        fake = FakeGitHub()
        server = MockWebServer().apply { dispatcher = fake; start() }
        api = GitHubApi("o", "r", "main", "token", server.url("/").toString())
        dir = tmp.newFolder("vault")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun engine() = SyncEngine(api, dir, File(dir.parentFile, "vault-state.json"))

    @Test
    fun `首次拉取写入全部文件`() {
        fake.put("a.md", "你好")
        fake.put("高中/化学/笔记.md", "内容")
        val result = engine().pull()

        assertEquals(2, result.downloaded)
        assertEquals(emptyList<String>(), result.conflicts)
        assertEquals("你好", File(dir, "a.md").readText())
        assertEquals("内容", File(dir, "高中/化学/笔记.md").readText())
    }

    @Test
    fun `没有变化时不重复下载`() {
        fake.put("a.md", "x")
        val e = engine()
        e.pull()
        val before = fake.blobGets
        val second = e.pull()

        assertEquals(0, second.downloaded)
        assertEquals(before, fake.blobGets)
    }

    @Test
    fun `只下载远端改过的文件`() {
        fake.put("a.md", "a1")
        fake.put("b.md", "b1")
        val e = engine()
        e.pull()

        fake.put("a.md", "a2")
        val result = e.pull()

        assertEquals(1, result.downloaded)
        assertEquals("a2", File(dir, "a.md").readText())
        assertEquals("b1", File(dir, "b.md").readText())
    }

    @Test
    fun `远端删除的文件本地跟着删`() {
        fake.put("a.md", "a")
        fake.put("b.md", "b")
        val e = engine()
        e.pull()

        fake.remove("a.md")
        e.pull()

        assertFalse(File(dir, "a.md").exists())
        assertTrue(File(dir, "b.md").exists())
    }

    @Test
    fun `两边都改过的文件不覆盖本地`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()

        File(dir, "a.md").writeText("本地改")
        fake.put("a.md", "远端改")

        val result = e.pull()

        assertEquals(listOf("a.md"), result.conflicts)
        assertEquals("本地改", File(dir, "a.md").readText())
    }

    @Test
    fun `推送把本地改动做成一个提交`() {
        fake.put("a.md", "原始")
        fake.put("b.md", "不动")
        val e = engine()
        e.pull()

        File(dir, "a.md").writeText("手机改的")
        File(dir, "新高/笔记.md").apply { parentFile?.mkdirs() }.writeText("新增")

        val result = e.push("phone: 测试")

        assertTrue(result is PushResult.Updated)
        assertEquals(1, fake.refPatches)
        assertEquals("手机改的", String(fake.files["a.md"]!!))
        assertEquals("新增", String(fake.files["新高/笔记.md"]!!))
    }

    @Test
    fun `没有本地改动就不写远端`() {
        fake.put("a.md", "x")
        val e = engine()
        e.pull()

        val result = e.push("noop")

        assertEquals(PushResult.NoChange, result)
        assertEquals(0, fake.refPatches)
    }

    @Test
    fun `两边都改过时推送整批放弃`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()

        File(dir, "a.md").writeText("本地改")
        fake.put("a.md", "远端改")

        val result = e.push("phone: 测试")

        assertTrue(result is PushResult.Conflicts)
        assertEquals(listOf("a.md"), (result as PushResult.Conflicts).paths)
        assertEquals(0, fake.refPatches)
        assertEquals("远端改", String(fake.files["a.md"]!!))
    }

    @Test
    fun `401 时抛异常而不是静默失败`() {
        fake.put("a.md", "x")
        fake.unauthorized = true

        val error = runCatching { engine().pull() }.exceptionOrNull()

        assertTrue(error is GitHubException)
        assertEquals(401, (error as GitHubException).code)
    }

    @Test
    fun `强制推送覆盖远端`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()

        File(dir, "a.md").writeText("本地改")
        fake.put("a.md", "远端改")

        val result = e.pushForce("phone: force")

        assertTrue(result is PushResult.Updated)
        assertEquals("本地改", String(fake.files["a.md"]!!))
    }

    @Test
    fun `保留云端时覆盖本地`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()

        File(dir, "a.md").writeText("本地改")
        fake.put("a.md", "远端改")

        val result = e.acceptRemote(setOf("a.md"))

        assertEquals(emptyList<String>(), result.conflicts)
        assertEquals("远端改", File(dir, "a.md").readText())
    }
}
