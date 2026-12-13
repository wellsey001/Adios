package com.wellsey.adios.data

import android.content.Context
import com.wellsey.adios.BuildConfig
import com.wellsey.adios.net.AdiosDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("adios", Context.MODE_PRIVATE)

    var maxHeight: Int
        get() = prefs.getInt("max_height", 1080)
        set(v) = prefs.edit().putInt("max_height", v).apply()

    var sponsorBlockEnabled: Boolean
        get() = prefs.getBoolean("sb_enabled", true)
        set(v) = prefs.edit().putBoolean("sb_enabled", v).apply()

    var hideShorts: Boolean
        get() = prefs.getBoolean("hide_shorts", false)
        set(v) = prefs.edit().putBoolean("hide_shorts", v).apply()

    var hideWatched: Boolean
        get() = prefs.getBoolean("hide_watched", false)
        set(v) = prefs.edit().putBoolean("hide_watched", v).apply()

    var resumePlayback: Boolean
        get() = prefs.getBoolean("resume", true)
        set(v) = prefs.edit().putBoolean("resume", v).apply()

    var downloadHeight: Int
        get() = prefs.getInt("download_height", 720)
        set(v) = prefs.edit().putInt("download_height", v).apply()

    var sponsorBlockCategories: Set<String>
        get() = prefs.getStringSet("sb_categories", setOf("sponsor", "selfpromo", "interaction"))!!.toSet()
        set(v) = prefs.edit().putStringSet("sb_categories", v).apply()
}

/** Checks the GitHub releases page that the build workflow publishes to. */
object UpdateChecker {
    const val REPO = "wellsey001/Adios"

    data class Update(val version: String, val apkUrl: String?, val pageUrl: String)

    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        AdiosDownloader.instance.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("GitHub returned ${resp.code}")
            val json = JSONObject(resp.body?.string().orEmpty())
            val tag = json.optString("tag_name").removePrefix("v")
            val latestBuild = tag.substringAfterLast('.').toIntOrNull() ?: return@use null
            if (latestBuild <= BuildConfig.VERSION_CODE) return@use null
            val assets = json.optJSONArray("assets")
            var apk: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) apk = a.optString("browser_download_url")
                }
            }
            Update(tag, apk, json.optString("html_url"))
        }
    }
}
