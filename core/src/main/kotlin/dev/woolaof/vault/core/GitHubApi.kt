package dev.woolaof.vault.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64

class GitHubException(val code: Int, val body: String) :
    Exception("GitHub 返回 $code: ${body.take(300)}")

/**
 * 只用 Git Data API，不在设备上跑 git。
 * 每个调用对应一个 HTTP 请求，便于在测试里用 MockWebServer 逐个复现。
 */
class GitHubApi(
    private val owner: String,
    private val repo: String,
    private val branch: String = "main",
    private val token: String,
    baseUrl: String = "https://api.github.com/",
    private val client: OkHttpClient = OkHttpClient(),
) {
    private val base = baseUrl.toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun url(vararg segments: String): HttpUrl {
        val b = base.newBuilder()
            .addPathSegment("repos")
            .addPathSegment(owner)
            .addPathSegment(repo)
        segments.forEach { b.addPathSegment(it) }
        return b.build()
    }

    private fun exec(method: String, url: HttpUrl, body: String? = null): String {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .method(method, body?.toRequestBody(jsonMedia))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw GitHubException(response.code, text)
            return text
        }
    }

    /** 当前分支指向的提交。 */
    fun ref(): String {
        val text = exec("GET", url("git", "ref", "heads", branch))
        return json.decodeFromString<RefResponse>(text).obj?.sha
            ?: throw IllegalStateException("响应里没有 object.sha")
    }

    /** 提交对应的 tree。 */
    fun commitTree(commitSha: String): String {
        val text = exec("GET", url("git", "commits", commitSha))
        return json.decodeFromString<CommitResponse>(text).tree?.sha
            ?: throw IllegalStateException("响应里没有 tree.sha")
    }

    /**
     * 递归列出整棵树。
     * GitHub 在超过 10 万条或 7MB 时只返回一部分并置 truncated，这里直接报错，
     * 不能拿着缺文件的树去同步，否则远端有的文件会被当成「已删除」。
     */
    fun tree(treeSha: String, recursive: Boolean = true): List<TreeEntry> {
        val u = url("git", "trees", treeSha).newBuilder()
            .apply { if (recursive) addQueryParameter("recursive", "1") }
            .build()
        val text = exec("GET", u)
        val response = json.decodeFromString<TreeResponse>(text)
        check(!response.truncated) {
            "GitHub 返回的目录树被截断（$treeSha），库太大或文件太多，本次同步没有完成"
        }
        return response.tree
    }

    /** 取 blob 的原始字节。 */
    fun blob(sha: String): ByteArray {
        val text = exec("GET", url("git", "blobs", sha))
        val parsed = json.decodeFromString<BlobResponse>(text)
        return when (parsed.encoding) {
            "base64" -> Base64.getMimeDecoder().decode(parsed.content)
            else -> parsed.content.toByteArray(Charsets.UTF_8)
        }
    }

    /** 上传一个 blob，返回它的 sha。 */
    fun createBlob(bytes: ByteArray): String {
        val body = json.encodeToString(BlobRequest(Base64.getEncoder().encodeToString(bytes)))
        val text = exec("POST", url("git", "blobs"), body)
        return json.decodeFromString<ShaResponse>(text).sha
    }

    /** 以 baseTree 为底建新树，只包含改动项。 */
    fun createTree(baseTree: String, items: List<TreeItem>): String {
        val body = json.encodeToString(TreeRequest(baseTree, items))
        val text = exec("POST", url("git", "trees"), body)
        return json.decodeFromString<ShaResponse>(text).sha
    }

    /** 建提交。 */
    fun createCommit(message: String, tree: String, parents: List<String>): String {
        val body = json.encodeToString(CommitRequest(message, tree, parents))
        val text = exec("POST", url("git", "commits"), body)
        return json.decodeFromString<ShaResponse>(text).sha
    }

    /** 移动分支指针。非快进时 GitHub 返回 422。 */
    fun updateRef(commitSha: String) {
        val body = json.encodeToString(RefUpdate(commitSha))
        exec("PATCH", url("git", "refs", "heads", branch), body)
    }
}
