package dev.woolaof.vault.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors

/** 出问题时先看这里：设置、本地状态、最近一次同步的错误。 */
class DiagnosticsActivity : ThemedActivity() {

    internal lateinit var body: TextView
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var remote = "未查询"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildLayout())
        render()
    }

    private fun buildLayout(): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.addView(Button(this).apply {
            text = "查远端"
            setOnClickListener { checkRemote() }
        })
        bar.addView(Button(this).apply {
            text = "复制"
            setOnClickListener { copyAll() }
        })
        bar.addView(Button(this).apply {
            text = "关闭"
            setOnClickListener { finish() }
        })
        body = TextView(this).apply {
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(24, 24, 24, 24)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(body) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun render() {
        val settings = Settings(this)
        val root = VaultStore.root(this)
        val stateFile = VaultStore.stateFile(this)
        val localCount = if (root.exists()) root.walkTopDown().count { it.isFile } else 0
        val state = stateFile.takeIf { it.isFile }?.readText()?.take(400) ?: "（没有状态文件）"
        val text = buildString {
            appendLine("版本：${versionName()}")
            appendLine("仓库：${settings.owner}/${settings.repo}@${settings.branch}")
            appendLine("token：${if (settings.token.isBlank()) "未填" else "已填，长度 ${settings.token.length}"}")
            appendLine("本地文件：$localCount")
            appendLine("外观：${appearance(settings)}")
            appendLine("远端最新：$remote")
            appendLine("状态文件：${stateFile.absolutePath}")
            appendLine(state)
            appendLine()
            appendLine("=== 同步记录 ===")
            append(SyncLog(this@DiagnosticsActivity).asText())
        }
        body.text = text
    }

    private fun checkRemote() {
        body.append("\n查询远端…")
        executor.execute {
            val result = runCatching {
                val settings = Settings(this)
                VaultStore.engine(this, settings).remoteHead().take(7)
            }
            handler.post {
                remote = result.getOrElse { "失败：${it.javaClass.simpleName} ${it.message}" }
                if (result.isSuccess) toast("远端 ${remote}") else toast("查询失败")
                render()
            }
        }
    }

    private fun copyAll() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("vault-viewer 诊断", body.text))
        toast("已复制")
    }

    private fun appearance(settings: Settings): String = when (settings.theme) {
        ThemedActivity.DARK -> "深色"
        ThemedActivity.LIGHT -> "浅色"
        else -> "跟随系统"
    }

    private fun versionName(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    }.getOrElse { "?" }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
