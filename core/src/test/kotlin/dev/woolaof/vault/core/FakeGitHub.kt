package dev.woolaof.vault.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import java.util.Base64

/**
 * 假 GitHub：只实现同步用到的这几个端点，文件内容放在内存里。
 */
class FakeGitHub : Dispatcher() {
    val files = linkedMapOf<String, ByteArray>()
    private val blobsBySha = mutableMapOf<String, ByteArray>()
    private var commitSha = "c0"
    private var counter = 0
    private val json = Json { encodeDefaults = true }

    var blobGets = 0
        private set
    var refPatches = 0
        private set
    var unauthorized = false

    fun put(path: String, content: String) {
        files[path] = content.toByteArray(Charsets.UTF_8)
        bump()
    }

    fun remove(path: String) {
        files.remove(path)
        bump()
    }

    fun bump() {
        commitSha = "c${++counter}"
    }

    override fun dispatch(request: RecordedRequest): MockResponse {
        if (unauthorized) return MockResponse().setResponseCode(401).setBody("""{"message":"Bad credentials"}""")
        val path = request.requestUrl?.encodedPath ?: return MockResponse().setResponseCode(404)
        val method = request.method
        return when {
            method == "GET" && path.endsWith("/git/ref/heads/main") -> ok(
                json.encodeToString(RefResponse("refs/heads/main", RefObject(commitSha))),
            )
            method == "GET" && path.contains("/git/commits/") -> ok(
                json.encodeToString(CommitResponse(commitSha, TreeRef("tree-1"))),
            )
            method == "GET" && path.contains("/git/trees/") -> ok(
                json.encodeToString(
                    TreeResponse(
                        files.map { (p, bytes) ->
                            TreeEntry(path = p, mode = "100644", type = "blob", sha = blobSha(bytes), size = bytes.size.toLong())
                        },
                    ),
                ),
            )
            method == "GET" && path.contains("/git/blobs/") -> {
                blobGets++
                val sha = path.substringAfterLast('/')
                val bytes = blobsBySha[sha] ?: return MockResponse().setResponseCode(404)
                ok(json.encodeToString(BlobResponse(Base64.getEncoder().encodeToString(bytes), "base64")))
            }
            method == "POST" && path.endsWith("/git/blobs") -> {
                val body = json.decodeFromString<BlobRequest>(request.body.readUtf8())
                val bytes = Base64.getDecoder().decode(body.content)
                ok(json.encodeToString(ShaResponse(blobSha(bytes))))
            }
            method == "POST" && path.endsWith("/git/trees") -> {
                val body = json.decodeFromString<TreeRequest>(request.body.readUtf8())
                for (item in body.tree) {
                    val sha = item.sha
                    if (sha == null) files.remove(item.path)
                    else files[item.path] = blobsBySha[sha] ?: ByteArray(0)
                }
                ok(json.encodeToString(ShaResponse("tree-${++counter}")))
            }
            method == "POST" && path.endsWith("/git/commits") -> {
                commitSha = "c${++counter}"
                ok(json.encodeToString(ShaResponse(commitSha)))
            }
            method == "PATCH" && path.endsWith("/git/refs/heads/main") -> {
                refPatches++
                val body = json.decodeFromString<RefUpdate>(request.body.readUtf8())
                commitSha = body.sha
                ok(json.encodeToString(RefResponse("refs/heads/main", RefObject(commitSha))))
            }
            else -> MockResponse().setResponseCode(404).setBody("""{"message":"Not Found","path":"$path"}""")
        }
    }

    private fun blobSha(bytes: ByteArray): String {
        val sha = BlobSha.of(bytes)
        blobsBySha[sha] = bytes
        return sha
    }

    private fun ok(body: String): MockResponse =
        MockResponse().setResponseCode(200)
            .addHeader("Content-Type", "application/json")
            .setBody(body)
}
