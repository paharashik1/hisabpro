package com.hisabpro.app

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class RemoteAppConfig(
    val announcementEnabled: Boolean = false,
    val announcementText: String = "",
    val homeSubtitle: String = "Business hisaab, aasaan"
)

object RemoteAppConfigLoader {
    private const val CONFIG_URL =
        "https://raw.githubusercontent.com/paharashik1/hisabpro/main/remote-config.json"
    private const val PREFS = "hisabpro_remote_config"
    private const val CONFIG_KEY = "config_json"

    fun load(context: Context): RemoteAppConfig {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cached = parse(preferences.getString(CONFIG_KEY, null))
        val downloaded = runCatching {
            val connection = URL(CONFIG_URL).openConnection() as HttpURLConnection
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("Cache-Control", "no-cache")
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    error("Remote configuration unavailable")
                }
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()

        if (downloaded != null) {
            val parsed = parse(downloaded)
            if (parsed != null) {
                preferences.edit().putString(CONFIG_KEY, downloaded).apply()
                return parsed
            }
        }
        return cached ?: RemoteAppConfig()
    }

    private fun parse(raw: String?): RemoteAppConfig? = runCatching {
        val json = JSONObject(raw ?: error("No cached configuration"))
        RemoteAppConfig(
            announcementEnabled = json.optBoolean("announcement_enabled", false),
            announcementText = json.optString("announcement_text", ""),
            homeSubtitle = json.optString("home_subtitle", "Business hisaab, aasaan")
        )
    }.getOrNull()
}
