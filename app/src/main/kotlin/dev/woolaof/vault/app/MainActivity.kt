package dev.woolaof.vault.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import dev.woolaof.vault.core.PushResult
import dev.woolaof.vault.core.SyncEngine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var settings: Settings
    private lateinit var list: ListView
    private lateinit var pathLabel: TextView
    private lateinit var syncButton: Button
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
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(8), dp(8))
        }
        pathLabel = TextView(this).apply {
            textSize = 16f
            text = "库"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        syncButton = Button(this).apply {
            text = "同步"
            setOnClickListener { sync() }
        }
        bar.addView(pathLabel)
        bar.addView(syncButton)
        bar.addView(Button(this).apply {
            text = "＋"
            setOnClickListener { newNote() }
        })
        bar.addView(Button(this).apply {
            text = "设置"
            setOnClickListener { showSettings() }
        })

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

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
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
                        log.ok("同步", "下载 ${pulled.downloaded}，上传 ${pushed.files.size}")
                        handler.post {
                            setBusy(false)
                            refresh()
                            toast("下载 ${pulled.downloaded}，上传 ${pushed.files.size}")
                        }
                    }
                    is PushResult.NoChange -> {
                        log.ok("同步", "下载 ${pulled.downloaded}，无本地改动")
                        handler.post {
                            setBusy(false)
                            refresh()
                            toast(if (pulled.downloaded > 0) "下载 ${pulled.downloaded} 个文件" else "已经是最新")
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
        AlertDialog.Builder(this)
            .setTitle("${paths.size} 个文件两边都改过")
            .setMessage(paths.joinToString("\n") + "\n\n选哪边，另一边的版本都会被覆盖。")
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
                    toast(if (result is PushResult.Updated) "已覆盖云端 ${result.files.size} 个文件" else "没有要上传的改动")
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

    private fun newNote() {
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

    private fun showSettings() {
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
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
            inputs.forEach { addView(it) }
        }
        AlertDialog.Builder(this)
            .setTitle("仓库设置")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                settings.owner = inputs[0].text.toString()
                settings.repo = inputs[1].text.toString()
                settings.branch = inputs[2].text.toString()
                settings.token = inputs[3].text.toString()
                refresh()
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
