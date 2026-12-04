package dev.woolaof.vault.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BlobShaTest {
    @Test
    fun `空文件`() {
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", BlobSha.of(ByteArray(0)))
    }

    @Test
    fun `纯 ascii`() {
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", BlobSha.of("hello\n"))
    }

    @Test
    fun `中文按 utf8 计算`() {
        assertEquals(BlobSha.of("你好".toByteArray(Charsets.UTF_8)), BlobSha.of("你好"))
    }
}
