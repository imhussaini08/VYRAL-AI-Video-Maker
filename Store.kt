package com.vyral.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Store(c: Context) {
    private val p = c.getSharedPreferences("vyral", Context.MODE_PRIVATE)
    fun list(key: String): MutableList<JSONObject> {
        val a = JSONArray(p.getString(key, "[]"))
        return MutableList(a.length()) { a.getJSONObject(it) }
    }
    fun save(key: String, items: List<JSONObject>) = p.edit().putString(key, JSONArray(items).toString()).apply()
    var channel: String
        get() = p.getString("current", "") ?: ""
        set(v) = p.edit().putString("current", v).apply()
}
