package dev.woolaof.vault.app

import java.io.File

/**
 * 文件名和正文一起搜。只读文本类文件，图片等按扩展名跳过。
 * 结果按「文件名命中」排在前面，正文命中靠后。
 */
object Search {

    private val TEXT = setOf(
        "md", "markdown", "txt", "canvas", "json", "yml", "yaml", "css", "js", "ts",
        "csv", "html", "htm", "xml", "toml", "ini", "conf", "sh", "py", "kt", "java", "svg",
    )

    /** 超过这个大小的文件不读正文。 */
    private const val MAX_BYTES = 4L * 1024 * 1024

    const val LIMIT = 200

    data class Hit(
        val path: String,
        val name: String,
        val snippet: String,
        /** true 表示文件名里有关键字。 */
        val nameMatch: Boolean,
    )

    /**
     * cancelled 每读一个文件问一次，输入变了就提前退出，避免旧查询拖慢新查询。
     */
    fun run(root: File, query: String, cancelled: () -> Boolean = { false }): List<Hit> {
        val q = query.trim()
        if (q.isEmpty() || !root.isDirectory) return emptyList()
        val needle = q.lowercase()

        val hits = mutableListOf<Hit>()
        for (file in root.walkTopDown()) {
            if (cancelled()) break
            if (hits.size >= LIMIT) break
            if (!file.isFile) continue
            val path = file.relativeTo(root).invariantSeparatorsPath
            if (hidden(path)) continue
            val byName = nameMatch(file, needle)
            val searchable = textSearchable(file)
            // 二进制文件只在文件名命中时收进来
            if (!byName && !searchable) continue

            val text = if (searchable && file.length() <= MAX_BYTES) {
                runCatching { file.readText() }.getOrNull()
            } else {
                null
            }
            val index = text?.let { it.lowercase().indexOf(needle) } ?: -1
            if (!byName && index < 0) continue

            val snippet = if (index >= 0 && text != null) {
                lineAround(text, index)
            } else {
                "文件名匹配 · ${path.substringBeforeLast('/', "")}"
            }
            hits += Hit(path = path, name = file.name, snippet = snippet, nameMatch = byName)
        }
        return hits.sortedWith(compareByDescending<Hit> { it.nameMatch }.thenBy { it.path })
    }

    private fun hidden(path: String): Boolean {
        var segment = path
        while (segment.isNotEmpty()) {
            val head = segment.substringBefore('/')
            if (head.startsWith(".")) return true
            segment = segment.substringAfter('/', "")
        }
        return false
    }

    private fun nameMatch(file: File, needle: String): Boolean =
        file.name.lowercase().contains(needle)

    private fun textSearchable(file: File): Boolean {
        val ext = file.extension.lowercase()
        return ext.isEmpty() || ext in TEXT
    }

    /** 命中位置所在的那一行，太长时截断到关键字附近。 */
    private fun lineAround(text: String, index: Int): String {
        val start = text.lastIndexOf('\n', index).let { if (it < 0) 0 else it + 1 }
        val end = text.indexOf('\n', index).let { if (it < 0) text.length else it }
        val line = text.substring(start, end).trim()
        if (line.length <= 120) return line
        val pos = (index - start).coerceIn(0, line.length)
        val from = (pos - 40).coerceAtLeast(0)
        val to = (from + 120).coerceAtMost(line.length)
        return (if (from > 0) "…" else "") + line.substring(from, to) + (if (to < line.length) "…" else "")
    }
}
