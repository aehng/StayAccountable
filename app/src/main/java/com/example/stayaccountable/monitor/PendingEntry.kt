package com.example.stayaccountable.monitor

import android.content.Context
import com.example.stayaccountable.data.Repo
import org.json.JSONArray
import org.json.JSONObject

/** The entry still open, kept so that the app being killed does not lose it. */
object PendingEntry {
    private const val KEY = "entry"

    private fun prefs(context: Context) = context.getSharedPreferences("pending", Context.MODE_PRIVATE)

    fun save(context: Context, uid: String, app: String, severity: Int, fields: Map<String, Any>, request: String?, at: Long) {
        val entry = JSONObject(fields).put("severity", severity)
        val saved = JSONObject().put("uid", uid).put("app", app).put("at", at).put("fields", entry).putOpt("request", request)
        prefs(context).edit().putString(KEY, saved.toString()).apply()
    }

    fun clear(context: Context) = prefs(context).edit().remove(KEY).apply()

    /** Records an entry an earlier run never wrote, if it belongs to [uid]. */
    fun recover(context: Context, uid: String) {
        val saved = prefs(context).getString(KEY, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        clear(context)
        if (saved.optString("uid") != uid) return
        val fields = plain(saved.getJSONObject("fields")).toMutableMap()
        val word = fields.remove("word") as? String ?: return
        val severity = (fields.remove("severity") as? Number)?.toInt() ?: return
        Repo.recordDetection(
            context, word, severity, saved.getString("app"), fields,
            saved.optString("request").ifEmpty { null }, saved.getLong("at"),
        )
    }

    private fun plain(json: JSONObject): Map<String, Any> = json.keys().asSequence().associateWith { value(json.get(it)) }

    private fun value(it: Any): Any = when (it) {
        is JSONObject -> plain(it)
        is JSONArray -> (0 until it.length()).map { i -> value(it.get(i)) }
        else -> it
    }
}
