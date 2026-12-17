package de.kairos.tv

import android.content.Context
import org.json.JSONObject

internal class TvSettings(context: Context) {
    private val preferences = context.getSharedPreferences("kairos-settings", Context.MODE_PRIVATE)

    var autoPlay: Boolean
        get() = preferences.getBoolean("autoplay", true)
        set(value) { preferences.edit().putBoolean("autoplay", value).apply() }

    var nightMode: Boolean
        get() = preferences.getBoolean("night_mode", false)
        set(value) { preferences.edit().putBoolean("night_mode", value).apply() }

    fun export(): String = JSONObject().put("version", 1).put("autoplay", autoPlay).put("night_mode", nightMode).toString(2)

    fun import(settings: String) {
        val document = JSONObject(settings)
        require(document.optInt("version") == 1 && document.opt("autoplay") is Boolean)
        require(!document.has("night_mode") || document.opt("night_mode") is Boolean)
        preferences.edit().putBoolean("autoplay", document.getBoolean("autoplay"))
            .putBoolean("night_mode", document.optBoolean("night_mode", nightMode)).apply()
    }
}
