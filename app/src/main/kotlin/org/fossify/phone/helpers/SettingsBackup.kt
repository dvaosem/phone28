package org.fossify.phone.helpers

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Everything the user has set in the app, as one readable file. Contacts and calls are not in it. */
object SettingsBackup {
    private const val APP = "phone28"
    private const val VERSION = 1

    // belongs to this one installation
    private val skipped = setOf("last_update_check", "skipped_update", "missed_calls_seen", "call_reminders", "offered_numbers", "missed_calls_announced", "app_run_count", "app_id", "last_version", "had_thank_you_installed")

    private fun isSkipped(key: String) = key in skipped || key.contains("uri", true) || key.contains("path", true)

    fun export(prefs: SharedPreferences): String {
        val values = JSONObject()
        prefs.all.filterKeys { !isSkipped(it) }.toSortedMap().forEach { (key, value) ->
            val (type, stored) = when (value) {
                is Boolean -> "boolean" to value
                is Int -> "int" to value
                is Long -> "long" to value
                is Float -> "float" to value.toDouble()
                is String -> "string" to value
                is Set<*> -> "set" to JSONArray(value.map { it.toString() }.sorted())
                else -> return@forEach
            }
            values.put(key, JSONObject().put("type", type).put("value", stored))
        }
        return JSONObject().put("app", APP).put("version", VERSION).put("settings", values).toString(2)
    }

    fun isBackup(text: String) = runCatching { JSONObject(text).let { it.getString("app") == APP && it.has("settings") } }.getOrDefault(false)

    /** Returns false and changes nothing when the text is not a backup of this app. */
    fun import(prefs: SharedPreferences, text: String): Boolean {
        val loaded = try {
            val json = JSONObject(text)
            if (json.getString("app") != APP || json.getInt("version") > VERSION) return false
            val settings = json.getJSONObject("settings")
            settings.keys().asSequence().filterNot { isSkipped(it) }.associateWith { read(settings.getJSONObject(it)) }
        } catch (_: JSONException) {
            return false
        }

        val current = prefs.all
        prefs.edit(commit = true) {
            loaded.forEach { (key, value) ->
                // a value of another type would crash the app on every start
                val known = current[key]
                if (known != null && !isSameType(known, value)) return@forEach
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    is String -> putString(key, value)
                    is Set<*> -> putStringSet(key, value.map { it.toString() }.toSet())
                }
            }
        }
        return true
    }

    private fun isSameType(a: Any, b: Any) = if (a is Set<*>) b is Set<*> else a.javaClass == b.javaClass

    private fun read(entry: JSONObject): Any = when (entry.getString("type")) {
        "boolean" -> entry.getBoolean("value")
        "int" -> entry.getInt("value")
        "long" -> entry.getLong("value")
        "float" -> entry.getDouble("value").toFloat()
        "string" -> entry.getString("value")
        "set" -> entry.getJSONArray("value").let { array -> (0 until array.length()).map { array.getString(it) }.toSet() }
        else -> throw JSONException("unknown type")
    }
}
