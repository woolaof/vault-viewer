package dev.woolaof.vault.app

import android.app.Activity
import android.app.AlertDialog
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
import dev.woolaof.vault.core.GitHubException
import dev.woolaof.vault.core.PushResult
import dev.woolaof.vault.core.SyncEngine
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var settings: Settings
    private lateinit var list: ListView
    private lateinit var pathLabel: TextView
    private lateinit var adapter: ArrayAdapter<String>
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private var currentDir = ""
    private var files: List<File> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        // 冒烟测试用：直接带参数启动，跳过设置对话框
        intent?.getStringExtra("token")?.let { settings.token = it }
        intent?.getStringExtra("owner")?.let { settings.owner = it }
        intent?.getStringExtra("repo")?.let { settings.repo = it }
        setContentView(buildLayout())
        if (!settings.configured) showSettings() else refresh()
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
        val sync = Button(this).apply {
            text = "同步"
            setOnClickListener { sync() }
        }
        val config = Button(this).apply {
            text = "设置"
            setOnClickListener { showSettings() }
        }
        bar.addView(pathLabel)
        bar.addView(sync)
        bar.addView(config)

        list = ListView(this)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val file = files[position]
            if (file.isDirectory) {
                currentDir = relative(file)
                refresh()
            } else {
                startActivity(
                    android.content.Intent(this, EditorActivity::class.java)
                        .putExtra("path", relative(file)),
                )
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
            val parent = currentDir.substringBeforeLast('/', "")
            currentDir = parent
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

    private fun sync() {
        if (!settings.configured) {
            showSettings()
            return
        }
        toast("同步中…")
        executor.execute {
            val result = runCatching { VaultStore.engine(this, settings).pull() }
            handler.post {
                result.onSuccess {
                    val conflicts = if (it.conflicts.isEmpty()) "" else "，${it.conflicts.size} 个冲突未覆盖"
                    toast("下载 ${it.downloaded} 个文件$conflicts")
                    refresh()
                }.onFailure { toastError(it) }
            }
        }
    }

    private fun toastError(error: Throwable) {
        val text = when (error) {
            is GitHubException -> when (error.code) {
                401 -> "token 无效或过期"
                403 -> "没有权限（403）"
                404 -> "仓库或分支不存在"
                else -> "GitHub 返回 ${error.code}"
            }
            else -> error.message ?: error.javaClass.simpleName
        }
        toast(text)
    }

    private fun showSettings() {
        val fields = listOf("owner" to settings.owner, "repo" to settings.repo, "branch" to settings.branch, "token" to settings.token)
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
            .setCancelable(!settings.configured)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    // 预留：后续把手动提交接到这个入口
    @Suppress("unused")
    private fun push(engine: SyncEngine) {
        val result = engine.push("phone: 手动同步")
        if (result is PushResult.Conflicts) {
            toast("有冲突：${result.paths.joinToString()}")
        }
    }
}
