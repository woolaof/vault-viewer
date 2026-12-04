package dev.woolaof.vault.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RefObject(val sha: String = "")

@Serializable
data class RefResponse(
    val ref: String = "",
    @SerialName("object") val obj: RefObject? = null,
)

@Serializable
data class TreeRef(val sha: String = "")

@Serializable
data class CommitResponse(
    val sha: String = "",
    val tree: TreeRef? = null,
)

@Serializable
data class TreeEntry(
    val path: String = "",
    val mode: String = "",
    val type: String = "",
    val sha: String = "",
    val size: Long? = null,
)

@Serializable
data class TreeResponse(
    val tree: List<TreeEntry> = emptyList(),
    val truncated: Boolean = false,
)

@Serializable
data class BlobResponse(
    val content: String = "",
    val encoding: String = "",
)

@Serializable
data class ShaResponse(val sha: String = "")

/** sha 为 null 表示删除这个路径。 */
@Serializable
data class TreeItem(
    val path: String,
    val mode: String = "100644",
    val type: String = "blob",
    val sha: String?,
)

@Serializable
data class TreeRequest(
    @SerialName("base_tree") val baseTree: String,
    val tree: List<TreeItem>,
)

@Serializable
data class BlobRequest(
    val content: String,
    val encoding: String = "base64",
)

@Serializable
data class CommitRequest(
    val message: String,
    val tree: String,
    val parents: List<String>,
)

@Serializable
data class RefUpdate(
    val sha: String,
    val force: Boolean = false,
)
