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
    private lateinit var editor: EditText
    private lateinit var preview: TextView
    private lateinit var scroller: ScrollView
    private var dirty = false
    private var previewing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra("path") ?: run { finish(); return }
        file = File(VaultStore.root(this), path)
        setContentView(buildLayout())
        title = file.name
        editor.setText(file.takeIf { it.isFile }?.readText().orEmpty())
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
        scroller = ScrollView(this).apply { addView(editor) }
        preview = TextView(this).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = android.view.View.GONE
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun togglePreview() {
        previewing = !previewing
        if (previewing) {
            Markwon.create(this).setMarkdown(preview, editor.text.toString())
            preview.visibility = android.view.View.VISIBLE
            scroller.visibility = android.view.View.GONE
        } else {
            preview.visibility = android.view.View.GONE
            scroller.visibility = android.view.View.VISIBLE
        }
    }

    private fun save() {
        file.parentFile?.mkdirs()
        file.writeText(editor.text.toString())
        dirty = false
        Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
    }

    override fun onBackPressed() {
        if (!dirty) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("还没保存")
            .setPositiveButton("保存") { _, _ -> save(); finish() }
            .setNegativeButton("放弃") { _, _ -> finish() }
            .setNeutralButton("取消", null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
