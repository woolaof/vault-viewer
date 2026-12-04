package dev.woolaof.vault.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class UiTest {

    private lateinit var ctx: Context
    private lateinit var root: File

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        root = VaultStore.root(ctx).apply { deleteRecursively(); mkdirs() }
        File(root, "高中/化学").mkdirs()
        File(root, "高中/化学/笔记.md").writeText(
            "# 化学\n\n- 第一行\n- 第二行\n- [x] 已完成\n- [ ] 待办\n\n" +
                "| 元素 | 符号 |\n|---|---|\n| 钠 | Na |\n\n" +
                "**粗体** 和 ~~删除线~~\n\n![[pic.png]]\n",
        )
        File(root, "日记").mkdirs()
        File(root, "我的现状.md").writeText("# 现状\n")
        writeImage(File(root, "pic.png"))
        Settings(ctx).apply {
            owner = "woolaof"
            repo = "obsidian_vault"
            branch = "main"
            token = "test-token"
        }
    }

    private fun editor(): EditorActivity {
        val intent = Intent(ctx, EditorActivity::class.java).putExtra("path", "高中/化学/笔记.md")
        return Robolectric.buildActivity(EditorActivity::class.java, intent).setup().get()
    }

    private fun writeImage(target: File) {
        val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(android.graphics.Color.rgb(200, 60, 40))
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `文件列表显示中文目录和文件`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val items = (0 until activity.adapter.count).map { activity.adapter.getItem(it) }

        assertTrue("应有日记目录，实际 $items", items.contains("日记/"))
        assertTrue("应有高中目录，实际 $items", items.contains("高中/"))
        assertTrue("应有根目录笔记，实际 $items", items.contains("我的现状.md"))
        screenshot(activity, "01-list.png")
    }

    @Test
    fun `编辑器保存并预览`() {
        val intent = Intent(ctx, EditorActivity::class.java).putExtra("path", "高中/化学/笔记.md")
        val activity = Robolectric.buildActivity(EditorActivity::class.java, intent).setup().get()

        assertTrue(activity.editor.text.toString().startsWith("# 化学"))

        activity.editor.setText("# 改过的标题\n\n正文\n")
        val save = findText(activity, "保存")
        assertNotNull("找不到保存按钮", save)
        save!!.performClick()

        assertEquals("# 改过的标题\n\n正文\n", File(root, "高中/化学/笔记.md").readText())
        screenshot(activity, "02-editor.png")

        findText(activity, "预览")!!.performClick()
        assertEquals(View.VISIBLE, activity.previewScroll.visibility)
        assertEquals("预览文字控件必须可见", View.VISIBLE, activity.preview.visibility)
        assertTrue("预览文本为空，实际=「${activity.preview.text}」", activity.preview.text.contains("改过的标题"))
        screenshot(activity, "03-preview.png")
    }

    @Test
    fun `预览把双链图片换成可渲染的链接`() {
        val intent = Intent(ctx, EditorActivity::class.java).putExtra("path", "高中/化学/笔记.md")
        val activity = Robolectric.buildActivity(EditorActivity::class.java, intent).setup().get()
        findText(activity, "预览")!!.performClick()

        val text = activity.preview.text.toString()
        assertFalse("原始双链语法不该出现在预览里：$text", text.contains("![[pic.png]]"))
        // 图片是异步解码的，等主线程空闲后再截
        Thread.sleep(500)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        activity.preview.invalidate()
        screenshot(activity.preview, "04-preview-image.png")
    }

    @Test
    fun `顶栏四个按钮都是两个字`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val labels = (0 until activity.bar.childCount)
            .map { activity.bar.getChildAt(it) }
            .filterIsInstance<TextView>()
            .map { it.text.toString() }

        assertEquals(listOf("obsidian_vault", "搜索", "同步", "新建", "设置"), labels)
    }

    @Test
    fun `缩进给选中行加两个空格`() {
        val activity = editor()
        activity.editor.setText("第一行\n第二行\n")
        activity.editor.setSelection(0, 7)

        findText(activity, "缩进")!!.performClick()

        assertEquals("  第一行\n  第二行\n", activity.editor.text.toString())
    }

    @Test
    fun `反缩进去掉行首两个空格`() {
        val activity = editor()
        activity.editor.setText("  第一行\n  第二行\n")
        activity.editor.setSelection(0, 11)

        findText(activity, "反缩进")!!.performClick()

        assertEquals("第一行\n第二行\n", activity.editor.text.toString())
    }

    @Test
    fun `没有选中时缩进在光标处插两个空格`() {
        val activity = editor()
        activity.editor.setText("abc")
        activity.editor.setSelection(1)

        findText(activity, "缩进")!!.performClick()

        assertEquals("a  bc", activity.editor.text.toString())
        assertEquals(3, activity.editor.selectionStart)
    }

    @Test
    fun `没有 token 时弹设置`() {
        Settings(ctx).token = ""
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertNotNull("应该弹出设置对话框", org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        screenshot(dialog.window!!.decorView, "05-settings.png")
    }

    @Test
    fun `360dp 宽时顶栏只有一行`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val root = activity.window.decorView
        val width = 720 // xhdpi 下正好 360dp，窄屏手机
        val height = 1280
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, width, height)

        assertEquals("库名要单行，实际 ${activity.pathLabel.lineCount} 行", 1, activity.pathLabel.lineCount)
        assertTrue("顶栏高度 ${activity.bar.height}px 太大，可能换行了", activity.bar.height <= 130)
        assertEquals(
            "库名被按钮挤没了，宽度 ${activity.pathLabel.width}px",
            0,
            activity.pathLabel.layout?.getEllipsisCount(0) ?: -1,
        )
        screenshotAt(root, "08-narrow.png", width, height)
    }

    @Test
    fun `搜索页按正文命中并能打开笔记`() {
        val activity = Robolectric.buildActivity(SearchActivity::class.java).setup().get()

        activity.searchNow("第一行")

        assertTrue("应该搜到结果，状态=「${activity.status.text}」", activity.adapter.count > 0)
        assertEquals("高中/化学/笔记.md", (activity.adapter.getItem(0) as Search.Hit).path)
        assertTrue("状态应显示条数，实际=「${activity.status.text}」", activity.status.text.contains("找到"))
        screenshot(activity, "06-search.png")

        activity.list.performItemClick(null, 0, 0)
        val next = org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
        assertEquals(EditorActivity::class.java.name, next.component?.className)
        assertEquals("高中/化学/笔记.md", next.getStringExtra("path"))
    }

    @Test
    fun `长按删除的文件从列表消失`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val file = File(root, "我的现状.md")
        assertTrue("测试前文件应该存在", file.exists())

        assertTrue(activity.deleteItem(file))

        assertFalse("文件应该被删掉", file.exists())
        val items = (0 until activity.adapter.count).map { activity.adapter.getItem(it) }
        assertFalse("列表里不该还有它：$items", items.contains("我的现状.md"))
    }

    @Test
    fun `深色外观把背景换成深色`() {
        Settings(ctx).theme = ThemedActivity.DARK
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val value = TypedValue()
        assertTrue(activity.theme.resolveAttribute(android.R.attr.colorBackground, value, true))
        val red = (value.data shr 16) and 0xFF

        assertTrue("背景应该是深色，实际 #${Integer.toHexString(value.data)}", red < 0x60)
        screenshot(activity, "07-dark.png")
    }

    @Test
    fun `浅色外观背景不暗`() {
        Settings(ctx).theme = ThemedActivity.LIGHT
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val value = TypedValue()
        activity.theme.resolveAttribute(android.R.attr.colorBackground, value, true)

        assertTrue("背景应该是浅色，实际 #${Integer.toHexString(value.data)}", ((value.data shr 16) and 0xFF) > 0xC0)
    }

    private fun findText(activity: Activity, text: String): View? =
        find(activity.window.decorView) { v -> v is TextView && v.text.toString() == text }

    private fun find(view: View, predicate: (View) -> Boolean): View? {
        if (predicate(view)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                find(view.getChildAt(i), predicate)?.let { return it }
            }
        }
        return null
    }

    private fun screenshot(activity: Activity, name: String) = screenshot(activity.window.decorView, name)

    private fun screenshot(view: View, name: String) = screenshotAt(view, name, 1080, 2160)

    private fun screenshotAt(view: View, name: String, w: Int, h: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
