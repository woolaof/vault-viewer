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
        // sha1("blob 6\0你好")，与 git hash-object 的结果一致
        assertEquals("f3ca6104089db6e23891a35bfa058d287281c476", BlobSha.of("你好"))
    }

    @Test
    fun `含空格的内容`() {
        assertEquals("37d4e6c5c48ba0d245164c4e10d5f41140cab980", BlobSha.of("hi there\n"))
    }
}
