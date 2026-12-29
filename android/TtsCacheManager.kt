package com.example.myanmartts

import android.content.Context
import org.json.JSONObject
import java.io.File

class TtsCacheManager(
    context: Context,
    private val maxCacheBytes: Long = 300L * 1024L * 1024L
) {
    private val cacheDir = File(context.filesDir, "tts_cache").apply { mkdirs() }
    private val pendingFlagsFile = File(context.filesDir, "pending_flags.jsonl")

    fun touchFile(file: File) {
        if (file.exists()) {
            file.setLastModified(System.currentTimeMillis())
        }
    }

    fun enforceLimit(protectedPaths: Set<String> = emptySet()) {
        val files = cacheDir.listFiles()
            ?.filter { it.isFile && it.extension == "mp3" && it.absolutePath !in protectedPaths }
            ?.sortedBy { it.lastModified() }
            ?: return

        var total = cacheDir.listFiles()
            ?.filter { it.isFile && it.extension == "mp3" }
            ?.sumOf { it.length() } ?: 0L

        for (file in files) {
            if (total <= maxCacheBytes) break
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    fun queueBadAudioFlag(cacheKey: String, rawText: String, note: String = "") {
        val obj = JSONObject().apply {
            put("ts", System.currentTimeMillis() / 1000L)
            put("device", "redmi_note_14_5g")
            put("cache_key", cacheKey)
            put("raw_text", rawText)
            put("note", note)
        }
        pendingFlagsFile.appendText(obj.toString() + "\n", Charsets.UTF_8)
    }

    fun readAndClearPendingFlags(): List<String> {
        if (!pendingFlagsFile.exists()) return emptyList()
        val lines = pendingFlagsFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        pendingFlagsFile.delete()
        return lines
    }
}
