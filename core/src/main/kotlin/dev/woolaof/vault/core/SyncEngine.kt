package dev.woolaof.vault.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** 本地记录：每个文件对应哪个 git blob。用于判断哪边改过。 */
@Serializable
data class FileEntry(val sha: String, val size: Long = 0)

@Serializable
data class VaultState(
    val version: Int = 1,
    val commit: String = "",
    val files: Map<String, FileEntry> = emptyMap(),
)

data class SyncResult(
    val downloaded: Int,
    val conflicts: List<String>,
    val commit: String,
)

sealed class PushResult {
    data object NoChange : PushResult()
    data class Conflicts(val paths: List<String>) : PushResult()
    data class Updated(val commit: String, val files: List<String>) : PushResult()
}

object VaultPaths {
    private val blockedPrefixes = listOf(".obsidian/", ".trash/", ".git/")
    private val blockedNames = setOf(".obsidian", ".trash", ".git")

    fun ignored(path: String): Boolean =
        path in blockedNames || blockedPrefixes.any { path.startsWith(it) }
}

/**
 * 同步引擎：目录里放工作区，状态文件放目录外面。
 * pull 只处理远端变化，push 只提交本地变化，冲突两边都不动。
 */
class SyncEngine(
    private val api: GitHubApi,
    private val root: File,
    private val stateFile: File = File(root.parentFile ?: root, "vault-state.json"),
    private val ignore: (String) -> Boolean = { VaultPaths.ignored(it) },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private var state: VaultState = readState()

    val currentState: VaultState get() = state

    fun pull(): SyncResult {
        val ref = api.ref()
        val remoteTree = api.commitTree(ref)
        val entries = api.tree(remoteTree)
            .filter { it.type == "blob" && !ignore(it.path) }
        val remote = entries.associate { it.path to it.sha }

        val conflicts = mutableListOf<String>()
        var downloaded = 0

        for (entry in entries) {
            val known = state.files[entry.path]
            if (known?.sha == entry.sha) continue

            val local = localSha(entry.path)
            if (local != null && known != null && local != known.sha) {
                // 本地改过，远端也改过，留给用户决定
                conflicts += entry.path
                continue
            }

            writeFile(entry.path, api.blob(entry.sha))
            state = state.copy(files = state.files + (entry.path to FileEntry(entry.sha)))
            downloaded++
        }

        for ((path, known) in state.files.toMap()) {
            if (path in remote) continue
            val local = localSha(path)
            if (local != null && local != known.sha) {
                conflicts += path
                continue
            }
            fileOf(path).delete()
            state = state.copy(files = state.files - path)
        }

        state = state.copy(commit = ref)
        save()
        return SyncResult(downloaded, conflicts, ref)
    }

    /**
     * 一个提交装下这次所有改动。任一文件远端也改过就整批放弃，不写远端。
     */
    fun push(message: String): PushResult {
        var attempt = 0
        while (true) {
            attempt++
            val ref = api.ref()
            val remoteTree = api.commitTree(ref)
            val remote = api.tree(remoteTree)
                .filter { it.type == "blob" && !ignore(it.path) }
                .associate { it.path to it.sha }

            val local = scanLocal()
            val changed = local.filter { (path, sha) -> state.files[path]?.sha != sha }
            val conflicts = changed.keys.filter { path ->
                val remoteSha = remote[path] ?: return@filter false
                remoteSha != state.files[path]?.sha
            }
            if (conflicts.isNotEmpty()) return PushResult.Conflicts(conflicts.toList())
            if (changed.isEmpty()) return PushResult.NoChange

            val items = changed.map { (path, _) ->
                TreeItem(path = path, sha = api.createBlob(fileOf(path).readBytes()))
            }
            val tree = api.createTree(remoteTree, items)
            val commit = api.createCommit(message, tree, listOf(ref))

            try {
                api.updateRef(commit)
            } catch (e: GitHubException) {
                if (e.code in RETRYABLE && attempt < 3) continue
                throw e
            }

            state = state.copy(
                commit = commit,
                files = state.files + changed.mapValues { FileEntry(it.value, fileOf(it.key).length()) },
            )
            save()
            return PushResult.Updated(commit, changed.keys.toList())
        }
    }

    /** 目录里所有受管文件的 blob sha。 */
    fun scanLocal(): Map<String, String> {
        if (!root.exists()) return emptyMap()
        return root.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .filterNot(ignore)
            .associateWith { path -> BlobSha.of(fileOf(path).readBytes()) }
    }

    fun localSha(path: String): String? =
        fileOf(path).takeIf { it.isFile }?.let { BlobSha.of(it.readBytes()) }

    private fun fileOf(path: String): File {
        require(!path.startsWith("/") && !path.split('/').contains("..")) { "非法路径：$path" }
        return File(root, path)
    }

    private fun writeFile(path: String, bytes: ByteArray) {
        val f = fileOf(path)
        f.parentFile?.mkdirs()
        f.writeBytes(bytes)
    }

    private fun readState(): VaultState {
        if (!stateFile.isFile) return VaultState()
        return runCatching {
            json.decodeFromString<VaultState>(stateFile.readText())
        }.getOrElse { VaultState() }
    }

    private fun save() {
        stateFile.parentFile?.mkdirs()
        stateFile.writeText(json.encodeToString(state))
    }

    private companion object {
        val RETRYABLE = setOf(409, 422)
    }
}
