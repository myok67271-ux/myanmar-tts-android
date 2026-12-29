package com.example.myanmartts

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class TtsAudioRepository(
    private val context: Context,
    private val baseUrl: String,
    private val cacheManager: TtsCacheManager
) {
    private val cacheDir = File(context.filesDir, "tts_cache").apply { mkdirs() }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun cacheKey(text: String, voiceId: String = "mms_mya", rate: Float = 1.0f, seed: Int = 42): String {
        return sha256("mms-tts-mya-v2|$voiceId|$rate|$seed|${text.trim()}")
    }

    fun getCachedFile(key: String): File? {
        val file = File(cacheDir, "$key.mp3")
        return if (file.exists() && file.length() > 0L) {
            cacheManager.touchFile(file)
            file
        } else {
            null
        }
    }

    suspend fun fetchOrLoadMp3(
        text: String,
        voiceId: String = "mms_mya",
        speakingRate: Float = 1.0f,
        seed: Int = 42
    ): File = withContext(Dispatchers.IO) {
        val key = cacheKey(text, voiceId, speakingRate, seed)
        getCachedFile(key)?.let { return@withContext it }

        val targetFile = File(cacheDir, "$key.mp3")
        val tmpFile = File(cacheDir, "$key.tmp")

        val url = URL("$baseUrl/tts")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }

        val payload = JSONObject().apply {
            put("text", text)
            put("voice_id", voiceId)
            put("speaking_rate", speakingRate)
            put("seed", seed)
        }.toString()

        try {
            conn.outputStream.use { os ->
                os.write(payload.toByteArray(Charsets.UTF_8))
            }
            if (conn.responseCode !in 200..299) {
                error("TTS API error: HTTP ${conn.responseCode}")
            }
            conn.inputStream.use { input ->
                tmpFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (!tmpFile.exists() || tmpFile.length() == 0L) {
                error("Received empty MP3")
            }
            tmpFile.renameTo(targetFile)
            cacheManager.touchFile(targetFile)
            targetFile
        } finally {
            conn.disconnect()
            if (tmpFile.exists()) tmpFile.delete()
        }
    }
}
