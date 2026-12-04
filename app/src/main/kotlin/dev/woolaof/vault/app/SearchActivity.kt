package dev.woolaof.vault.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.concurrent.Executors

/** 搜文件名和正文，点结果打开编辑。 */
class SearchActivity : ThemedActivity() {

    internal lateinit var input: EditText
    internal lateinit var status: TextView
    internal lateinit var list: ListView
    internal lateinit var adapter: HitAdapter

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val pending = Runnable { startSearch() }
    @Volatile
    private var generation = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildLayout())
        title = "搜索"
        show(emptyList(), "")
    }

    private fun buildLayout(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(4))
        }
        input = EditText(this).apply {
            hint = "文件名或正文"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    handler.removeCallbacks(pending)
                    startSearch()
                    true
                } else {
                    false
                }
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) = Unit
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    handler.removeCallbacks(pending)
                    if (s.isNullOrBlank()) {
                        generation++
                        show(emptyList(), "")
                    } else {
                        handler.postDelayed(pending, 300)
                    }
                }
            })
        }
        bar.addView(input)
        bar.addView(Button(this).apply {
            text = "关闭"
            setOnClickListener { finish() }
        })

        status = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF8A8A8A.toInt())
            setPadding(dp(12), 0, dp(12), dp(6))
        }

        adapter = HitAdapter(this)
        list = ListView(this).apply {
            adapter = this@SearchActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                val hit = this@SearchActivity.adapter.items[position]
                startActivity(Intent(this@SearchActivity, EditorActivity::class.java).putExtra("path", hit.path))
            }
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun startSearch() {
        val query = input.text.toString().trim()
        if (query.isEmpty()) {
            show(emptyList(), "")
            return
        }
        val gen = ++generation
        status.text = "搜索中…"
        executor.execute {
            val found = runCatching {
                Search.run(VaultStore.root(this), query) { gen != generation }
            }
            handler.post {
                // 输入又变了，丢掉这次结果
                if (gen != generation) return@post
                found
                    .onSuccess { show(it, query) }
                    .onFailure { status.text = "搜索出错：${it.javaClass.simpleName} ${it.message}" }
            }
        }
    }

    /** 测试用：同步跑一次。 */
    internal fun searchNow(query: String) {
        input.setText(query)
        show(Search.run(VaultStore.root(this), query), query)
    }

    private fun show(hits: List<Search.Hit>, query: String) {
        adapter.items = hits
        adapter.lastQuery = query
        adapter.notifyDataSetChanged()
        status.text = when {
            query.isEmpty() -> "输入关键字，文件名和正文都会搜"
            hits.isEmpty() -> "没有找到「$query」"
            hits.size >= Search.LIMIT -> "结果太多，只显示前 ${Search.LIMIT} 条"
            else -> "找到 ${hits.size} 条"
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        super.onDestroy()
    }

    internal class HitAdapter(private val context: Context) : BaseAdapter() {

        internal var items: List<Search.Hit> = emptyList()

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): Any = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? LinearLayout ?: newRow(parent)
            val hit = items[position]
            (row.getChildAt(0) as TextView).text = hit.name
            val dir = hit.path.substringBeforeLast('/', "")
            val detail = if (dir.isEmpty()) hit.snippet else "$dir · ${hit.snippet}"
            (row.getChildAt(1) as TextView).text = highlight(detail, lastQuery)
            return row
        }

        /** 由 Activity 在展示结果时同步进来，用于把关键字加粗。 */
        internal var lastQuery: String = ""

        private fun newRow(parent: ViewGroup): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (12 * context.resources.displayMetrics.density).toInt()
            setPadding(pad, pad * 2 / 3, pad, pad * 2 / 3)
            addView(TextView(context).apply { textSize = 15f })
            addView(
                TextView(context).apply {
                    textSize = 12f
                    setTextColor(0xFF8A8A8A.toInt())
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }

        private fun highlight(text: String, query: String): CharSequence {
            if (query.isBlank()) return text
            val index = text.lowercase().indexOf(query.lowercase())
            if (index < 0) return text
            val span = SpannableString(text)
            span.setSpan(
                StyleSpan(android.graphics.Typeface.BOLD),
                index,
                index + query.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            return span
        }
    }
}
