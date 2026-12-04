package dev.woolaof.vault.core

import java.security.MessageDigest

/** 按 git 的规则算 blob 对象的 SHA-1：sha1("blob <字节数>\0" + 内容)。 */
object BlobSha {
    fun of(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update("blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8))
        md.update(bytes)
        return md.digest().joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }
    }

    fun of(text: String): String = of(text.toByteArray(Charsets.UTF_8))
}
