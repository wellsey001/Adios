package com.wellsey.adios.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.util.zip.ZipInputStream

/**
 * Reads subscriptions from:
 *  - Google Takeout's subscriptions.csv (or the whole Takeout .zip)
 *  - a NewPipe / PipePipe / Adios JSON export
 */
object SubscriptionImport {

    fun read(context: Context, uri: Uri): List<Channel> {
        val resolver = context.contentResolver
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Couldn't open that file")

        // A .zip from Takeout: find the subscriptions CSV inside it.
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            ZipInputStream(bytes.inputStream()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name.lowercase()
                    if (!entry.isDirectory && name.endsWith(".csv") && name.contains("subscri")) {
                        return parseCsv(zip.readBytes().toString(Charsets.UTF_8))
                    }
                    entry = zip.nextEntry
                }
            }
            throw IllegalArgumentException("No subscriptions file found in that zip")
        }

        val text = bytes.toString(Charsets.UTF_8).trimStart('﻿')
        return if (text.trimStart().startsWith("{")) parseNewPipeJson(text) else parseCsv(text)
    }

    /** Takeout CSV: "Channel Id,Channel Url,Channel Title" (header text is localised, so go by column). */
    private fun parseCsv(text: String): List<Channel> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val cols = splitCsvLine(line)
                val id = cols.getOrNull(0)?.trim().orEmpty()
                if (!id.startsWith("UC") || id.length != 24) return@mapNotNull null
                Channel(id = id, name = cols.getOrNull(2)?.trim().orEmpty().ifBlank { id })
            }
            .distinctBy { it.id }
            .toList()
            .also { if (it.isEmpty()) throw IllegalArgumentException("No channels found in that file") }

    private fun splitCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out.add(cur.toString()); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out.add(cur.toString())
        return out
    }

    private fun parseNewPipeJson(text: String): List<Channel> {
        val arr = JSONObject(text).getJSONArray("subscriptions")
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            if (o.optInt("service_id", 0) != 0) return@mapNotNull null
            val id = YtIds.channelIdFromUrl(o.optString("url")) ?: return@mapNotNull null
            Channel(id = id, name = o.optString("name", id))
        }.distinctBy { it.id }
            .also { if (it.isEmpty()) throw IllegalArgumentException("No YouTube channels found in that file") }
    }
}
