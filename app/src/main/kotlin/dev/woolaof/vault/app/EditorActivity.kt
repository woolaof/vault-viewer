package dev.woolaof.vault.app

import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.noties.markwon.Markwon
import java.io.File

class EditorActivity : ThemedActivity() {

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
        bar.addView(barButton("保存") { save() })
        bar.addView(barButton("预览") { togglePreview() })
        bar.addView(barButton("缩进") { indent() })
        bar.addView(barButton("反缩进") { outdent() })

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

    /** 顶栏文字按钮，和主页面同一种做法，省出 360dp 上的横向空间。 */
    private fun barButton(label: String, action: () -> Unit): TextView {
        val ripple = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        val color = TypedValue()
        theme.resolveAttribute(android.R.attr.colorAccent, color, true)
        return TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            minimumHeight = dp(44)
            setTextColor(color.data)
            isClickable = true
            isFocusable = true
            if (ripple.resourceId != 0) setBackgroundResource(ripple.resourceId)
            setOnClickListener { action() }
        }
    }

    /**
     * 没有选中时在光标处插两个空格；选中多行时给每行行首加两个空格。
     * 2 个空格是 `- ` 列表的子项缩进宽度，和电脑上按一次 Tab 对齐。
     * 空行不加，避免留下只有空格的尾行。
     */
    private fun indent() {
        val text = editor.text
        val lo = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val hi = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        if (lo == hi) {
            text.insert(lo, "  ")
            editor.setSelection(lo + 2)
            return
        }
        val starts = selectedLineStarts(text, lo, hi)
        val firstAdded = if (isNonEmptyLine(text, starts.first())) 2 else 0
        var total = 0
        for (start in starts.asReversed()) {
            if (isNonEmptyLine(text, start)) {
                text.insert(start, "  ")
                total += 2
            }
        }
        editor.setSelection(lo + firstAdded, hi + total)
    }

    /** 去掉选中行（或光标所在行）行首的两个空格；用 Tab 缩进过的去掉一个 Tab。 */
    private fun outdent() {
        val text = editor.text
        val lo = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val hi = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val starts = selectedLineStarts(text, lo, hi)
        val firstStart = starts.first()
        var firstRemoved = 0
        var total = 0
        for (start in starts.asReversed()) {
            var n = 0
            while (n < 2 && start + n < text.length && text[start + n] == ' ') n++
            if (n == 0 && start < text.length && text[start] == '\t') n = 1
            if (n > 0) text.delete(start, start + n)
            if (start == firstStart) firstRemoved = n
            total += n
        }
        editor.setSelection(
            if (lo <= firstStart) firstStart else lo - firstRemoved,
            (hi - total).coerceAtLeast(firstStart),
        )
    }

    private fun selectedLineStarts(text: Editable, lo: Int, hi: Int): List<Int> {
        val starts = mutableListOf(lineStartOf(text, lo))
        while (true) {
            val nl = text.indexOf('\n', starts.last())
            if (nl < 0 || nl >= hi) break
            starts += nl + 1
        }
        return starts
    }

    private fun lineStartOf(text: CharSequence, offset: Int): Int {
        var i = offset - 1
        while (i >= 0 && text[i] != '\n') i--
        return i + 1
    }

    private fun isNonEmptyLine(text: CharSequence, start: Int): Boolean =
        start < text.length && text[start] != '\n'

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
