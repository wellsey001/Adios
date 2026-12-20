package com.wellsey.adios

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.wellsey.adios.data.HistoryStore

/** What this app adds to its link with Knock-Off. Suite.java checks who's asking. */
object SuiteHooks : SuiteBase() {
    override fun searches() = true

    override fun search(ctx: Context, text: String): List<Suite.Hit> =
        HistoryStore(ctx).entries.value.values
            .filter { it.title.contains(text, ignoreCase = true) || it.channelName.contains(text, ignoreCase = true) }
            .sortedByDescending { it.watchedAt }.take(20)
            .map { Suite.Hit(it.title, it.channelName, it.watchedAt, Intent(Intent.ACTION_VIEW, Uri.parse("https://youtu.be/${it.videoId}")).setClass(ctx, MainActivity::class.java)) }
}
