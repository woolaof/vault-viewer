package dev.woolaof.vault.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 记最近 50 次同步，出问题时能翻回来。 */
class SyncLog(context: Context) {
    private val prefs = context.getSharedPreferences("sync-log", Context.MODE_PRIVATE)
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())

    data class Entry(val time: String, val action: String, val ok: Boolean, val detail: String)

    fun ok(action: String, detail: String) = add(action, true, detail)

    fun fail(action: String, detail: String) = add(action, false, detail)

    private fun add(action: String, ok: Boolean, detail: String) {
        val list = entries().toMutableList()
        list.add(0, Entry(stamp.format(Date()), action, ok, detail.take(500)))
        val trimmed = list.take(50)
        val array = JSONArray()
        trimmed.forEach {
            array.put(
                JSONObject()
                    .put("t", it.time)
                    .put("a", it.action)
                    .put("ok", it.ok)
                    .put("d", it.detail),
            )
        }
        prefs.edit().putString("entries", array.toString()).apply()
    }

    fun entries(): List<Entry> {
        val raw = prefs.getString("entries", "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Entry(o.optString("t"), o.optString("a"), o.optBoolean("ok"), o.optString("d"))
            }
        }.getOrElse { emptyList() }
    }

    fun asText(): String = buildString {
        if (entries().isEmpty()) append("还没有同步记录\n")
        entries().forEach {
            append(if (it.ok) "[OK] " else "[失败] ")
            append(it.time).append(' ').append(it.action).append('\n')
            if (it.detail.isNotBlank()) append("    ").append(it.detail).append('\n')
        }
    }
}
