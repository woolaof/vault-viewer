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
    /** 云端删掉、本地跟着删掉的文件数。 */
    val removed: Int = 0,
)

sealed class PushResult {
    data object NoChange : PushResult()
    data class Conflicts(val paths: List<String>) : PushResult()
    data class Updated(
        val commit: String,
        val files: List<String>,
        /** 这次提交里删掉的路径。 */
        val deleted: List<String> = emptyList(),
    ) : PushResult()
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

    /** 远端当前的提交号，诊断用。 */
    fun remoteHead(): String = api.ref()

    /** 本地受管文件数。 */
    fun localCount(): Int = scanLocal().size

    /**
     * 拉取远端变化。
     * overwrite 里的路径即使本地改过也用远端版本覆盖，用于「保留云端」。
     */
    fun pull(overwrite: Set<String> = emptySet()): SyncResult {
        val ref = api.ref()
        val remoteTree = api.commitTree(ref)
        val entries = api.tree(remoteTree)
            .filter { it.type == "blob" && !ignore(it.path) }
        val remote = entries.associate { it.path to it.sha }

        val conflicts = mutableListOf<String>()
        var downloaded = 0
        var removed = 0

        for (entry in entries) {
            val known = state.files[entry.path]
            if (known?.sha == entry.sha) continue

            val local = localSha(entry.path)
            // 本地改过，或者本地删了但云端又改过，都不能直接覆盖
            val touched = known != null && local != known.sha
            if (touched && entry.path !in overwrite) {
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
            if (local != null && local != known.sha && path !in overwrite) {
                conflicts += path
                continue
            }
            if (fileOf(path).exists()) removed++
            fileOf(path).delete()
            state = state.copy(files = state.files - path)
        }

        state = state.copy(commit = ref)
        save()
        return SyncResult(downloaded, conflicts, ref, removed)
    }

    /** 「保留云端」：把指定路径的远端版本取下来覆盖本地。 */
    fun acceptRemote(paths: Set<String>): SyncResult = pull(overwrite = paths)

    /**
     * 一个提交装下这次所有改动。
     * force = true 时不看冲突，直接用本地版本覆盖远端对应文件。
     */
    fun push(message: String, force: Boolean = false): PushResult {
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
            // 状态里有、本地已没有的，就是删掉的
            val deleted = state.files.keys.filter { it !in local }
            if (!force) {
                val conflicts = (changed.keys + deleted).filter { path ->
                    val remoteSha = remote[path] ?: return@filter false
                    remoteSha != state.files[path]?.sha
                }
                if (conflicts.isNotEmpty()) return PushResult.Conflicts(conflicts.toList())
            }
            if (changed.isEmpty() && deleted.isEmpty()) return PushResult.NoChange

            val items = changed.map { (path, _) ->
                TreeItem(path = path, sha = api.createBlob(fileOf(path).readBytes()))
            } + deleted.filter { it in remote }.map { TreeItem(path = it, sha = null) }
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
                files = (state.files + changed.mapValues { FileEntry(it.value, fileOf(it.key).length()) }) - deleted,
            )
            save()
            return PushResult.Updated(commit, changed.keys.toList(), deleted)
        }
    }

    /** 「保留手机版」：不做冲突检查，直接覆盖远端。 */
    fun pushForce(message: String): PushResult = push(message, force = true)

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
