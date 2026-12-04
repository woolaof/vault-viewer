package dev.woolaof.vault.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.noties.markwon.Markwon
import java.io.File

class EditorActivity : Activity() {

    private lateinit var file: File
    internal lateinit var editor: EditText
    internal lateinit var preview: TextView
    internal lateinit var previewScroll: ScrollView
    internal lateinit var editorScroll: ScrollView
    private lateinit var markwon: Markwon
    private var dirty = false
    private var previewing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra("path") ?: run { finish(); return }
        file = File(VaultStore.root(this), path)
        markwon = Markdown.renderer(this)
        setContentView(buildLayout())
        title = file.name
        editor.setText(runCatching { file.takeIf { it.isFile }?.readText().orEmpty() }.getOrElse {
            toast("读取失败：${it.message}")
            ""
        })
        dirty = false
    }

    private fun buildLayout(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        bar.addView(Button(this).apply {
            text = "保存"
            setOnClickListener { save() }
        })
        bar.addView(Button(this).apply {
            text = "预览"
            setOnClickListener { togglePreview() }
        })

        editor = EditText(this).apply {
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            setTextIsSelectable(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) = Unit
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    dirty = true
                }
            })
        }
        editorScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(editor, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        preview = TextView(this).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextIsSelectable(true)
        }
        previewScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(preview, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            visibility = android.view.View.GONE
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(editorScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(previewScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun togglePreview() {
        previewing = !previewing
        if (previewing) {
            val index = Markdown.index(VaultStore.root(this))
            val text = Markdown.expand(editor.text.toString(), index)
            markwon.setMarkdown(preview, text)
            preview.visibility = android.view.View.VISIBLE
            previewScroll.visibility = android.view.View.VISIBLE
            editorScroll.visibility = android.view.View.GONE
        } else {
            preview.visibility = android.view.View.GONE
            previewScroll.visibility = android.view.View.GONE
            editorScroll.visibility = android.view.View.VISIBLE
        }
    }

    private fun save(): Boolean {
        return try {
            file.parentFile?.mkdirs()
            file.writeText(editor.text.toString())
            dirty = false
            toast("已保存")
            true
        } catch (e: Throwable) {
            AlertDialog.Builder(this)
                .setTitle("保存失败")
                .setMessage("${e.javaClass.simpleName}: ${e.message}\n\n检查手机剩余空间。")
                .setPositiveButton("知道了", null)
                .show()
            false
        }
    }

    override fun onBackPressed() {
        if (!dirty) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("还没保存")
            .setPositiveButton("保存") { _, _ -> if (save()) finish() }
            .setNegativeButton("放弃") { _, _ -> finish() }
            .setNeutralButton("取消", null)
            .show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
