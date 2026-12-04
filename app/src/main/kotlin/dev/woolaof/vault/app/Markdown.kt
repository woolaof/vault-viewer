package dev.woolaof.vault.app

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import io.noties.markwon.Markwon
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.image.ImagesPlugin
import io.noties.markwon.image.SchemeHandler
import io.noties.markwon.image.ImageItem
import java.io.File

/**
 * Obsidian 的 ![[图片]] 语法 Markwon 不认，预览前先换成标准图片链接。
 */
object Markdown {
    private val embed = Regex("""!\[\[([^\]|#]+)(#[^\]|]*)?(\|[^\]]*)?]]""")

    fun index(root: File): Map<String, File> =
        root.walkTopDown()
            .filter { it.isFile && !it.name.startsWith(".") }
            .associateBy { it.name }

    fun expand(text: String, index: Map<String, File>): String = embed.replace(text) { match ->
        val name = match.groupValues[1].trim()
        val file = index[name] ?: index[name.substringAfterLast('/')]
        if (file == null) match.value else "![$name](${file.toURI()})"
    }

    fun renderer(context: Context): Markwon =
        Markwon.builder(context)
            .usePlugin(ImagesPlugin.create { plugin -> plugin.addSchemeHandler(FileScheme(context)) })
            .usePlugin(TablePlugin.create(context))
            .usePlugin(TaskListPlugin.create(context))
            .usePlugin(StrikethroughPlugin.create())
            .build()

    private class FileScheme(private val context: Context) : SchemeHandler() {
        override fun supportedSchemes(): Collection<String> = listOf("file")

        override fun handle(rawUri: String, uri: Uri): ImageItem {
            val drawable = uri.path
                ?.let(::File)
                ?.takeIf { it.isFile }
                ?.let { BitmapDrawable.createFromPath(it.absolutePath) }
                ?: BitmapDrawable(context.resources, android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888))
            return ImageItem.withResult(drawable)
        }
    }
}
