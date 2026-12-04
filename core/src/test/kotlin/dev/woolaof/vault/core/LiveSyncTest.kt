package dev.woolaof.vault.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 真打 GitHub 的往返测试，只在给了 GITHUB_TOKEN 时跑。
 * 目标仓库是 vault-viewer 的 sync-e2e 分支，不会碰笔记库。
 */
class LiveSyncTest {
    private val token: String = System.getenv("GITHUB_TOKEN").orEmpty()

    @Test
    fun `拉取推送再拉回来的内容一致`() {
        assumeTrue("没有 GITHUB_TOKEN，跳过", token.isNotBlank())
        val api = GitHubApi("woolaof", "vault-viewer", "sync-e2e", token)

        val dir = Files.createTempDirectory("vault-live").toFile()
        val state = File.createTempFile("state", ".json").apply { delete() }
        val engine = SyncEngine(api, dir, state)
        val pulled = engine.pull()
        assertTrue("拉取应该是非空的", pulled.downloaded > 0)

        val name = "e2e-${System.currentTimeMillis()}.md"
        File(dir, name).writeText("# 端到端\n\n中文内容\n")
        val pushed = engine.push("e2e: ${System.currentTimeMillis()}")
        assertTrue("推送应该成功，实际 $pushed", pushed is PushResult.Updated)

        val dir2 = Files.createTempDirectory("vault-live-2").toFile()
        val engine2 = SyncEngine(api, dir2, File.createTempFile("state2", ".json").apply { delete() })
        engine2.pull()
        assertEquals("# 端到端\n\n中文内容\n", File(dir2, name).readText())

        dir.deleteRecursively()
        dir2.deleteRecursively()
    }

    @Test
    fun `真删云端文件`() {
        assumeTrue("没有 GITHUB_TOKEN，跳过", token.isNotBlank())
        val api = GitHubApi("woolaof", "vault-viewer", "sync-e2e", token)

        val dir = Files.createTempDirectory("vault-live-del").toFile()
        val engine = SyncEngine(api, dir, File.createTempFile("state-del", ".json").apply { delete() })
        engine.pull()

        val name = "e2e-del-${System.currentTimeMillis()}.md"
        File(dir, name).writeText("要删掉的文件\n")
        val added = engine.push("e2e: 新增待删")
        assertTrue("新增应该成功，实际 $added", added is PushResult.Updated)

        File(dir, name).delete()
        val removed = engine.push("e2e: 删除")
        assertTrue("删除应该成功，实际 $removed", removed is PushResult.Updated)
        assertEquals(listOf(name), (removed as PushResult.Updated).deleted)

        val dir2 = Files.createTempDirectory("vault-live-del-2").toFile()
        val engine2 = SyncEngine(api, dir2, File.createTempFile("state-del-2", ".json").apply { delete() })
        engine2.pull()
        assertFalse("云端应该已经没有这个文件", File(dir2, name).exists())

        dir.deleteRecursively()
        dir2.deleteRecursively()
    }
}
