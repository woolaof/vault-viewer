package dev.woolaof.vault.app

import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class ActionsTest {

    private lateinit var ctx: Context
    private lateinit var root: File

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        root = VaultStore.root(ctx).apply { deleteRecursively(); mkdirs() }
        File(root, "日记").mkdirs()
        File(root, "我的现状.md").writeText("# 现状\n")
        ctx.getSharedPreferences("sync-log", Context.MODE_PRIVATE).edit().clear().commit()
        Settings(ctx).apply {
            owner = "woolaof"
            repo = "obsidian_vault"
            branch = "main"
            token = "test-token"
        }
    }

    @Test
    fun `重命名把文件换名并刷新列表`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val file = File(root, "我的现状.md")
        activity.rename(file)

        latestDialog().apply {
            editTexts(window!!.decorView).single().setText("新名字.md")
            clickPositive(this)
        }

        assertFalse("旧文件应该没了", file.exists())
        assertTrue("新文件应该存在", File(root, "新名字.md").exists())
        assertTrue("列表里应出现新名字", items(activity).contains("新名字.md"))
    }

    @Test
    fun `重命名拒绝斜杠并保留原文件`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val file = File(root, "我的现状.md")
        activity.rename(file)

        latestDialog().apply {
            editTexts(window!!.decorView).single().setText("a/b")
            clickPositive(this)
        }

        assertEquals("名字里不能有斜杠", ShadowToast.getTextOfLatestToast())
        assertTrue("原文件应该还在", file.exists())
        assertFalse("不该建出子目录", File(root, "a").exists())
    }

    @Test
    fun `重命名遇到同名时不动`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val file = File(root, "我的现状.md")
        activity.rename(file)

        latestDialog().apply {
            editTexts(window!!.decorView).single().setText("日记")
            clickPositive(this)
        }

        assertEquals("已经有同名的", ShadowToast.getTextOfLatestToast())
        assertTrue("原文件应该还在", file.exists())
        assertTrue("目标目录不该被动", File(root, "日记").isDirectory)
    }

    @Test
    fun `新建笔记写入标题并打开编辑器`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.newNote()

        latestDialog().apply {
            editTexts(window!!.decorView).single().setText("  读书笔记.md  ")
            clickPositive(this)
        }

        val created = File(root, "读书笔记.md")
        assertTrue("文件应该建出来", created.exists())
        assertEquals("# 读书笔记\n\n", created.readText())
        val next = org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull("应该打开编辑器", next)
        assertEquals(EditorActivity::class.java.name, next.component?.className)
        assertEquals("读书笔记.md", next.getStringExtra("path"))
    }

    @Test
    fun `新建同名笔记不覆盖已有内容`() {
        val existing = File(root, "读书笔记.md").apply { writeText("原来的内容\n") }
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.newNote()

        latestDialog().apply {
            editTexts(window!!.decorView).single().setText("读书笔记")
            clickPositive(this)
        }

        assertEquals("已经有同名笔记", ShadowToast.getTextOfLatestToast())
        assertEquals("原来的内容\n", existing.readText())
    }

    @Test
    fun `新建文件夹出现在列表`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.showNewMenu()
        shadowOf(latestDialog()).clickOnItem(1)
        shadowOf(Looper.getMainLooper()).idle()

        latestDialog().apply {
            editTexts(window!!.decorView).single().setText("子目录")
            clickPositive(this)
        }

        assertTrue("目录应该建出来", File(root, "子目录").isDirectory)
        assertTrue("列表里应出现子目录", items(activity).contains("子目录/"))
    }

    @Test
    fun `新建同名文件夹不覆盖`() {
        File(root, "子目录").mkdirs()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.newFolder()

        latestDialog().apply {
            editTexts(window!!.decorView).single().setText("子目录")
            clickPositive(this)
        }

        assertEquals("已经有同名的", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `设置保存写回四个字段`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.showSettings()

        val inputs = editTexts(latestDialog().window!!.decorView)
        assertEquals("应该有 owner/repo/branch/token 四个输入框", 4, inputs.size)
        inputs[0].setText(" someone ")
        inputs[1].setText(" new-repo ")
        inputs[2].setText(" dev ")
        inputs[3].setText(" tok-123 ")
        clickPositive(latestDialog())

        val saved = Settings(ctx)
        assertEquals("someone", saved.owner)
        assertEquals("new-repo", saved.repo)
        assertEquals("dev", saved.branch)
        assertEquals("tok-123", saved.token)
    }

    @Test
    fun `诊断页列出设置和同步记录`() {
        SyncLog(ctx).ok("同步", "下载 1，上传 2")
        val activity = Robolectric.buildActivity(DiagnosticsActivity::class.java).setup().get()

        val text = activity.body.text.toString()
        assertTrue("缺仓库行：$text", text.contains("仓库：woolaof/obsidian_vault@main"))
        assertTrue("缺 token 行：$text", text.contains("token：已填，长度 10"))
        assertTrue("缺本地文件数：$text", text.contains("本地文件：1"))
        assertTrue("缺同步记录小标题：$text", text.contains("=== 同步记录 ==="))
        assertTrue("缺同步明细：$text", text.contains("下载 1，上传 2"))
    }

    @Test
    fun `诊断页复制把全文放进剪贴板`() {
        val activity = Robolectric.buildActivity(DiagnosticsActivity::class.java).setup().get()
        findButton(activity.window!!.decorView, "复制")!!.performClick()

        val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = clipboard.primaryClip!!.getItemAt(0).text.toString()
        assertEquals(activity.body.text.toString(), copied)
    }

    private fun items(activity: MainActivity): List<String> =
        (0 until activity.adapter.count).map { activity.adapter.getItem(it)!! }

    /** AlertDialog 的按钮点击走 Handler，Robolectric 主循环是暂停的，要手动 idle。 */
    private fun clickPositive(dialog: AlertDialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun latestDialog(): AlertDialog =
        requireNotNull(ShadowAlertDialog.getLatestAlertDialog()) { "没有弹出对话框" }

    private fun editTexts(view: View, out: MutableList<EditText> = mutableListOf()): List<EditText> {
        if (view is EditText) out += view
        if (view is ViewGroup) for (i in 0 until view.childCount) editTexts(view.getChildAt(i), out)
        return out
    }

    private fun findButton(view: View, text: String): Button? {
        if (view is Button && view.text.toString() == text) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findButton(view.getChildAt(i), text)?.let { return it }
        }
        return null
    }
}
