package dev.woolaof.vault.app

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import dev.woolaof.vault.core.PushResult
import dev.woolaof.vault.core.SyncEngine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : ThemedActivity() {

    private lateinit var settings: Settings
    internal lateinit var bar: LinearLayout
    private lateinit var list: ListView
    internal lateinit var pathLabel: TextView
    private lateinit var syncButton: TextView
    internal lateinit var adapter: ArrayAdapter<String>
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private var currentDir = ""
    internal var files: List<File> = emptyList()
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        intent?.getStringExtra("token")?.let { settings.token = it }
        intent?.getStringExtra("owner")?.let { settings.owner = it }
        intent?.getStringExtra("repo")?.let { settings.repo = it }
        setContentView(buildLayout())
        if (!settings.configured) showSettings() else refresh()
    }

    override fun onResume() {
        super.onResume()
        if (settings.configured) refresh()
    }

    private fun buildLayout(): LinearLayout {
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(6), dp(6))
        }
        pathLabel = TextView(this).apply {
            textSize = 15f
            text = "库"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        syncButton = actionButton("同步") { sync() }
        bar.addView(pathLabel)
        bar.addView(actionButton("搜索") { startActivity(Intent(this@MainActivity, SearchActivity::class.java)) })
        bar.addView(syncButton)
        bar.addView(actionButton("新建") { showNewMenu() })
        bar.addView(actionButton("设置") { showSettings() })

        list = ListView(this)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val file = files[position]
            if (file.isDirectory) {
                currentDir = relative(file)
                refresh()
            } else {
                startActivity(Intent(this, EditorActivity::class.java).putExtra("path", relative(file)))
            }
        }
        list.setOnItemLongClickListener { _, _, position, _ ->
            val file = files[position]
            AlertDialog.Builder(this)
                .setTitle(file.name + if (file.isDirectory) "（目录）" else "")
                .setItems(arrayOf("重命名", "删除")) { _, which ->
                    if (which == 0) rename(file) else confirmDelete(file)
                }
                .show()
            true
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    /**
     * 顶栏四个动作要挤进 360dp 的屏。默认 Button 带 88dp 最小宽度和按钮底图的横向留白，
     * 四个占掉 352dp，库名被挤成竖排、整条顶栏拉得很高。这里用文字按钮，宽度只由文字和
     * 左右各 10dp 内边距决定，点按范围靠最小高度保证。
     */
    private fun actionButton(label: String, action: () -> Unit): TextView {
        val ripple = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        return TextView(this).apply {
            text = label
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), 0)
            minimumHeight = dp(44)
            setTextColor(themeColor(android.R.attr.colorAccent))
            isClickable = true
            isFocusable = true
            if (ripple.resourceId != 0) setBackgroundResource(ripple.resourceId)
            setOnClickListener { action() }
        }
    }

    private fun themeColor(attr: Int): Int {
        val value = TypedValue()
        theme.resolveAttribute(attr, value, true)
        return value.data
    }

    override fun onBackPressed() {
        if (currentDir.isNotEmpty()) {
            currentDir = currentDir.substringBeforeLast('/', "")
            refresh()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun refresh() {
        val root = VaultStore.root(this)
        if (!root.exists()) root.mkdirs()
        val dir = File(root, currentDir)
        files = (dir.listFiles() ?: emptyArray())
            .filter { !it.name.startsWith(".") }
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name })

        adapter.clear()
        adapter.addAll(files.map { if (it.isDirectory) "${it.name}/" else it.name })
        adapter.notifyDataSetChanged()
        pathLabel.text = if (currentDir.isEmpty()) settings.repo else "/$currentDir"
    }

    private fun relative(file: File): String =
        file.relativeTo(VaultStore.root(this)).invariantSeparatorsPath

    private fun setBusy(value: Boolean) {
        busy = value
        syncButton.isEnabled = !value
        syncButton.alpha = if (value) 0.4f else 1f
        syncButton.text = if (value) "同步中…" else "同步"
    }

    private fun sync() {
        if (busy) return
        if (!settings.configured) {
            showSettings()
            return
        }
        setBusy(true)
        val log = SyncLog(this)
        executor.execute {
            try {
                val engine = VaultStore.engine(this, settings)
                val pulled = engine.pull()
                if (pulled.conflicts.isNotEmpty()) {
                    log.fail("拉取", "冲突 ${pulled.conflicts.size} 个：${pulled.conflicts.joinToString()}")
                    handler.post {
                        setBusy(false)
                        refresh()
                        showConflicts(engine, pulled.conflicts)
                    }
                    return@execute
                }

                when (val pushed = engine.push("phone: ${now()}")) {
                    is PushResult.Updated -> {
                        log.ok(
                            "同步",
                            "下载 ${pulled.downloaded}，删除 ${pulled.removed}，上传 ${pushed.files.size}，" +
                                "云端删除 ${pushed.deleted.size}",
                        )
                        handler.post {
                            setBusy(false)
                            refresh()
                            toast(summary(pulled.downloaded, pulled.removed, pushed.files.size, pushed.deleted.size))
                        }
                    }
                    is PushResult.NoChange -> {
                        log.ok("同步", "下载 ${pulled.downloaded}，删除 ${pulled.removed}，无本地改动")
                        handler.post {
                            setBusy(false)
                            refresh()
                            toast(summary(pulled.downloaded, pulled.removed, 0, 0))
                        }
                    }
                    is PushResult.Conflicts -> {
                        log.fail("推送", "冲突 ${pushed.paths.size} 个")
                        handler.post {
                            setBusy(false)
                            refresh()
                            showConflicts(engine, pushed.paths)
                        }
                    }
                }
            } catch (e: Throwable) {
                log.fail("同步", e.javaClass.simpleName + ": " + (e.message ?: ""))
                handler.post {
                    setBusy(false)
                    refresh()
                    showError(e)
                }
            }
        }
    }

    private fun showConflicts(engine: SyncEngine, paths: List<String>) {
        val root = VaultStore.root(this)
        val lines = paths.joinToString("\n") { path ->
            if (File(root, path).exists()) path else "$path（手机上没有，可能删过）"
        }
        AlertDialog.Builder(this)
            .setTitle("${paths.size} 个文件两边都改过")
            .setMessage(lines + "\n\n选哪边，另一边的版本都会被覆盖。")
            .setPositiveButton("保留手机版") { _, _ -> pushForce(engine) }
            .setNegativeButton("用云端版") { _, _ -> acceptRemote(engine, paths) }
            .setNeutralButton("稍后", null)
            .show()
    }

    private fun pushForce(engine: SyncEngine) {
        setBusy(true)
        executor.execute {
            try {
                val result = engine.pushForce("phone: 覆盖 ${now()}")
                handler.post {
                    setBusy(false)
                    refresh()
                    toast(
                        if (result is PushResult.Updated) {
                            "已覆盖云端：写 ${result.files.size}，删 ${result.deleted.size}"
                        } else {
                            "没有要上传的改动"
                        },
                    )
                }
            } catch (e: Throwable) {
                handler.post { setBusy(false); showError(e) }
            }
        }
    }

    private fun acceptRemote(engine: SyncEngine, paths: List<String>) {
        setBusy(true)
        executor.execute {
            try {
                val result = engine.acceptRemote(paths.toSet())
                handler.post {
                    setBusy(false)
                    refresh()
                    toast("已用云端版本覆盖 ${result.downloaded} 个文件")
                }
            } catch (e: Throwable) {
                handler.post { setBusy(false); showError(e) }
            }
        }
    }

    private fun showError(error: Throwable) {
        val info = Errors.describe(error)
        AlertDialog.Builder(this)
            .setTitle(info.title)
            .setMessage("${info.message}\n\n${info.hint}\n\n${error.javaClass.simpleName}: ${error.message ?: ""}")
            .setPositiveButton("诊断") { _, _ -> startActivity(Intent(this, DiagnosticsActivity::class.java)) }
            .setNegativeButton("知道了", null)
            .show()
    }

    /** 顶栏「新建」：先选笔记还是文件夹。 */
    internal fun showNewMenu() {
        if (busy) return
        AlertDialog.Builder(this)
            .setTitle(if (currentDir.isEmpty()) "新建" else "在 /$currentDir 下新建")
            .setItems(arrayOf("新建笔记", "新建文件夹")) { _, which ->
                if (which == 0) newNote() else newFolder()
            }
            .show()
    }

    /** 新建笔记，测试也走这里。 */
    internal fun newNote() {
        if (busy) return
        val input = EditText(this).apply { hint = "笔记名，不用写 .md"; setSingleLine(true) }
        AlertDialog.Builder(this)
            .setTitle(if (currentDir.isEmpty()) "新建笔记" else "在 /$currentDir 下新建")
            .setView(input)
            .setPositiveButton("创建") { _, _ ->
                val name = input.text.toString().trim().removeSuffix(".md")
                if (name.isBlank()) return@setPositiveButton
                val target = File(VaultStore.root(this), if (currentDir.isEmpty()) "$name.md" else "$currentDir/$name.md")
                target.parentFile?.mkdirs()
                if (target.exists()) {
                    toast("已经有同名笔记")
                    return@setPositiveButton
                }
                target.writeText("# $name\n\n")
                refresh()
                startActivity(Intent(this, EditorActivity::class.java).putExtra("path", relative(target)))
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 在当前目录下建一个空文件夹，测试也走这里。 */
    internal fun newFolder() {
        if (busy) return
        val input = EditText(this).apply { hint = "文件夹名"; setSingleLine(true) }
        AlertDialog.Builder(this)
            .setTitle(if (currentDir.isEmpty()) "新建文件夹" else "在 /$currentDir 下新建文件夹")
            .setView(input)
            .setPositiveButton("创建") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                if (name.contains('/')) {
                    toast("名字里不能有斜杠")
                    return@setPositiveButton
                }
                val target = File(VaultStore.root(this), if (currentDir.isEmpty()) name else "$currentDir/$name")
                if (target.exists()) {
                    toast("已经有同名的")
                    return@setPositiveButton
                }
                if (target.mkdirs()) {
                    refresh()
                    toast("已创建")
                } else {
                    toast("创建失败，检查文件是否被占用")
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun summary(downloaded: Int, removed: Int, uploaded: Int, deleted: Int): String {
        val parts = mutableListOf<String>()
        if (downloaded > 0) parts += "下载 $downloaded"
        if (removed > 0) parts += "跟随云端删 $removed"
        if (uploaded > 0) parts += "上传 $uploaded"
        if (deleted > 0) parts += "删掉 $deleted"
        return if (parts.isEmpty()) "已经是最新" else parts.joinToString("，")
    }

    /** 列表里的重命名，测试也走这里。 */
    internal fun rename(file: File) {
        val input = EditText(this).apply {
            setText(file.name)
            setSelection(file.name.length)
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("重命名")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                val name = input.text.toString().trim()
                when {
                    name.isEmpty() || name == file.name -> Unit
                    name.contains('/') -> toast("名字里不能有斜杠")
                    else -> {
                        val target = File(file.parentFile, name)
                        if (target.exists()) {
                            toast("已经有同名的")
                        } else if (file.renameTo(target)) {
                            refresh()
                            toast("已改名，下次同步一起提交")
                        } else {
                            toast("改名失败，检查文件和目录是否被占用")
                        }
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDelete(file: File) {
        val what = if (file.isDirectory) "目录「${file.name}」和里面的所有文件" else "「${file.name}」"
        AlertDialog.Builder(this)
            .setTitle("删除")
            .setMessage(
                "删除$what？\n\n手机本地立刻删除，下次同步提交到云端。" +
                    "如果电脑上也改过这个文件，同步时会问你要哪边。",
            )
            .setPositiveButton("删除") { _, _ -> deleteItem(file) }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 列表里的删除，测试也走这里。 */
    internal fun deleteItem(file: File): Boolean {
        val ok = runCatching { file.deleteRecursively() }.getOrDefault(false)
        refresh()
        toast(if (ok) "已删除，下次同步一起提交" else "删除失败，检查文件是否被占用")
        return ok
    }

    /** 仓库设置，测试也走这里。 */
    internal fun showSettings() {
        val fields = listOf(
            "owner" to settings.owner,
            "repo" to settings.repo,
            "branch" to settings.branch,
            "token" to settings.token,
        )
        val inputs = fields.map { (name, value) ->
            EditText(this).apply {
                hint = name
                setText(value)
                setSingleLine(true)
            }
        }
        val themeValues = listOf(ThemedActivity.SYSTEM, ThemedActivity.LIGHT, ThemedActivity.DARK)
        val themePicker = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("跟随系统", "浅色", "深色"),
            )
            setSelection(themeValues.indexOf(settings.theme).coerceAtLeast(0))
        }
        val themeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
            addView(TextView(this@MainActivity).apply { text = "外观"; textSize = 16f })
            addView(themePicker, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
            inputs.forEach { addView(it) }
            addView(themeRow)
        }
        AlertDialog.Builder(this)
            .setTitle("仓库设置")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                settings.owner = inputs[0].text.toString()
                settings.repo = inputs[1].text.toString()
                settings.branch = inputs[2].text.toString()
                settings.token = inputs[3].text.toString()
                val before = settings.theme
                settings.theme = themeValues.getOrElse(themePicker.selectedItemPosition) { ThemedActivity.SYSTEM }
                if (settings.theme != before) recreate() else refresh()
            }
            .setNegativeButton("取消", null)
            .setNeutralButton("诊断") { _, _ -> startActivity(Intent(this, DiagnosticsActivity::class.java)) }
            .setCancelable(settings.configured)
            .show()
    }

    private fun now(): String = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
