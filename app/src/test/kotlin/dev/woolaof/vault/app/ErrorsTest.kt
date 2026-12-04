package dev.woolaof.vault.app

import dev.woolaof.vault.core.GitHubException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

class ErrorsTest {
    @Test
    fun `401 提示换 token`() {
        val info = Errors.describe(GitHubException(401, """{"message":"Bad credentials"}"""))
        assertTrue(info.title.contains("token"))
        assertTrue(info.hint.contains("重新生成"))
    }

    @Test
    fun `403 区分限流和没权限`() {
        val limited = Errors.describe(GitHubException(403, """{"message":"API rate limit exceeded"}"""))
        assertTrue(limited.title.contains("限流"))

        val denied = Errors.describe(GitHubException(403, """{"message":"Resource not accessible"}"""))
        assertTrue(denied.title.contains("权限"))
    }

    @Test
    fun `404 提示核对仓库设置`() {
        val info = Errors.describe(GitHubException(404, """{"message":"Not Found"}"""))
        assertEquals("找不到仓库或分支", info.title)
        assertTrue(info.hint.contains("owner"))
    }

    @Test
    fun `域名解析失败算网络问题`() {
        val info = Errors.describe(UnknownHostException("api.github.com"))
        assertEquals("连不上 GitHub", info.title)
    }

    @Test
    fun `写盘失败给存储提示`() {
        val info = Errors.describe(IOException("No space left on device"))
        assertTrue(info.hint.contains("空间"))
    }
}
