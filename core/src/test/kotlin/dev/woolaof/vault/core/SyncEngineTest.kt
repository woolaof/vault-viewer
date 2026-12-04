package dev.woolaof.vault.core

import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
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

    @Test
    fun `本地删除的文件推送时从远端删掉`() {
        fake.put("a.md", "a")
        fake.put("b.md", "b")
        val e = engine()
        e.pull()

        File(dir, "a.md").delete()
        val result = e.push("phone: 删除")

        assertTrue(result is PushResult.Updated)
        assertEquals(listOf("a.md"), (result as PushResult.Updated).deleted)
        assertFalse("远端应已删除 a.md", "a.md" in fake.files)
        assertTrue("b.md 不该动", "b.md" in fake.files)

        e.pull()
        assertFalse("再拉一次不该把文件带回来", File(dir, "a.md").exists())
    }

    @Test
    fun `删除推送后状态里不再有该文件`() {
        fake.put("a.md", "a")
        val e = engine()
        e.pull()

        File(dir, "a.md").delete()
        e.push("phone: 删除")

        assertFalse("a.md" in e.currentState.files)
        assertEquals(PushResult.NoChange, e.push("phone: 再来一次"))
    }

    @Test
    fun `本地删除但远端改过时算冲突`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()

        File(dir, "a.md").delete()
        fake.put("a.md", "远端改")

        val result = e.push("phone: 测试")

        assertTrue(result is PushResult.Conflicts)
        assertEquals(listOf("a.md"), (result as PushResult.Conflicts).paths)
        assertTrue("冲突时不该删云端文件", "a.md" in fake.files)
    }

    @Test
    fun `强制推送时删除也生效`() {
        fake.put("a.md", "原名")
        val e = engine()
        e.pull()

        File(dir, "a.md").delete()
        fake.put("a.md", "远端改")

        val result = e.pushForce("phone: force")

        assertTrue(result is PushResult.Updated)
        assertFalse("a.md" in fake.files)
    }

    @Test
    fun `拉取时本地删除而云端改过算冲突`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()

        File(dir, "a.md").delete()
        fake.put("a.md", "远端改")

        val result = e.pull()

        assertEquals(listOf("a.md"), result.conflicts)
        assertFalse("冲突时不该把文件下载回来", File(dir, "a.md").exists())
    }

    @Test
    fun `保留云端时恢复本地删掉的文件`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()

        File(dir, "a.md").delete()
        fake.put("a.md", "远端改")

        val result = e.acceptRemote(setOf("a.md"))

        assertEquals(emptyList<String>(), result.conflicts)
        assertEquals("远端改", File(dir, "a.md").readText())
    }

    @Test
    fun `云端删除的文件本地跟着删并计数`() {
        fake.put("a.md", "a")
        fake.put("b.md", "b")
        val e = engine()
        e.pull()

        fake.remove("a.md")
        val result = e.pull()

        assertEquals(1, result.removed)
        assertFalse(File(dir, "a.md").exists())
        assertTrue(File(dir, "b.md").exists())
    }

    @Test
    fun `目录树被截断时直接报错`() {
        fake.put("a.md", "x")
        fake.truncated = true

        val error = runCatching { engine().pull() }.exceptionOrNull()

        assertTrue("应该抛截断异常，实际 $error", error is IllegalStateException)
        assertTrue("消息里要说明截断，实际「${error?.message}」", error!!.message!!.contains("截断"))
        assertFalse("截断时不该写任何文件", File(dir, "a.md").exists())
    }

    @Test
    fun `推送遇到 422 时重试并成功`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()
        File(dir, "a.md").writeText("手机改的")

        fake.updateRefFailures = 2
        val result = e.push("phone: 重试")

        assertTrue("重试两次后应该成功，实际 $result", result is PushResult.Updated)
        assertEquals("422 两次加成功一次", 3, fake.updateRefAttempts)
        assertEquals(1, fake.refPatches)
        assertEquals("手机改的", String(fake.files["a.md"]!!))
    }

    @Test
    fun `连续三次 422 后抛出异常`() {
        fake.put("a.md", "原始")
        val e = engine()
        e.pull()
        File(dir, "a.md").writeText("手机改的")

        fake.updateRefFailures = 99
        val error = runCatching { e.push("phone: 一直冲突") }.exceptionOrNull()

        assertTrue("应该抛 422，实际 $error", error is GitHubException)
        assertEquals(422, (error as GitHubException).code)
        assertEquals("最多试三次", 3, fake.updateRefAttempts)
        assertEquals("失败时不该改远端", "原始", String(fake.files["a.md"]!!))
    }

    @Test
    fun `状态文件损坏时按空状态重新拉取`() {
        fake.put("a.md", "x")
        engine().pull()
        File(dir.parentFile, "vault-state.json").writeText("{坏掉的 json")

        val fresh = engine()

        assertEquals(emptyMap<String, FileEntry>(), fresh.currentState.files)
        assertEquals(1, fresh.pull().downloaded)
        assertEquals("x", File(dir, "a.md").readText())
    }

    @Test
    fun `远端路径带上级目录时拒绝写入`() {
        fake.put("../evil.md", "坏")

        val error = runCatching { engine().pull() }.exceptionOrNull()

        assertTrue("应该拒绝 .. 路径，实际 $error", error is IllegalArgumentException)
        assertTrue("消息应说明非法路径，实际「${error?.message}」", error!!.message!!.contains("非法路径"))
        assertFalse("不能写到工作区外面", File(dir.parentFile, "evil.md").exists())
    }

    @Test
    fun `忽略 obsidian 和 trash 目录`() {
        fake.put("a.md", "正常")
        fake.put(".obsidian/app.json", "{}")
        fake.put(".trash/删掉的.md", "x")

        val e = engine()
        val pulled = e.pull()
        File(dir, ".obsidian/local.json").apply { parentFile?.mkdirs() }.writeText("{}")

        assertEquals(1, pulled.downloaded)
        assertFalse(File(dir, ".obsidian/app.json").exists())
        assertFalse(File(dir, ".trash/删掉的.md").exists())

        assertEquals(PushResult.NoChange, e.push("phone: 忽略"))
        assertFalse("本地的 .obsidian 不该上传", ".obsidian/local.json" in fake.files)
    }

    @Test
    fun `二进制文件原样往返`() {
        val bytes = byteArrayOf(0, 1, 2, -1, 0x7F, 0x0A)
        fake.put("图/像素.bin", bytes)

        val e = engine()
        e.pull()
        assertArrayEquals(bytes, File(dir, "图/像素.bin").readBytes())

        val changed = bytes + byteArrayOf(9)
        File(dir, "图/像素.bin").writeBytes(changed)
        assertTrue(e.push("phone: 二进制") is PushResult.Updated)
        assertArrayEquals(changed, fake.files["图/像素.bin"])
    }

    @Test
    fun `空文件也能同步`() {
        fake.put("空.md", ByteArray(0))

        val e = engine()
        e.pull()

        assertTrue(File(dir, "空.md").exists())
        assertEquals(0, File(dir, "空.md").length())
        assertEquals(PushResult.NoChange, e.push("noop"))
    }

    @Test
    fun `文件名含空格和表情也能同步`() {
        val name = "我的 笔记 🙂.md"
        fake.put(name, "内容")

        val e = engine()
        e.pull()

        assertEquals("内容", File(dir, name).readText())
        File(dir, name).writeText("改过")
        assertTrue(e.push("phone: 空格") is PushResult.Updated)
        assertEquals("改过", String(fake.files[name]!!))
    }
}
