package com.example.myanmartts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File

class TtsPlaybackQueue(
    private val repository: TtsAudioRepository,
    private val cacheManager: TtsCacheManager,
    private val playerManager: TtsPlayerManager,
    private val onProgress: (index: Int, total: Int, file: File) -> Unit,
    private val onError: (index: Int, error: Throwable) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    fun playText(
        text: String,
        voiceId: String = "mms_mya",
        speakingRate: Float = 1.0f,
        seed: Int = 42,
        maxChunkChars: Int = 160
    ) {
        activeJob?.cancel()
        playerManager.stop()

        val chunks = MyanmarChunkSplitter.split(text, maxChunkChars)
        if (chunks.isEmpty()) return

        activeJob = scope.launch(Dispatchers.IO) {
            val readyChannel = Channel<Pair<Int, File>>(capacity = Channel.UNLIMITED)

            val producer = launch {
                chunks.forEachIndexed { idx, chunk ->
                    try {
                        val file = repository.fetchOrLoadMp3(
                            text = chunk,
                            voiceId = voiceId,
                            speakingRate = speakingRate,
                            seed = seed + idx
                        )
                        val protectedPaths = buildSet {
                            add(file.absolutePath)
                            playerManager.currentFilePath()?.let { add(it) }
                        }
                        cacheManager.enforceLimit(protectedPaths)
                        readyChannel.send(idx to file)
                    } catch (e: Throwable) {
                        scope.launch(Dispatchers.Main.immediate) {
                            onError(idx, e)
                        }
                        if (idx == 0) {
                            readyChannel.close(e)
                            return@forEachIndexed
                        }
                    }
                }
                readyChannel.close()
            }

            var nextExpectedIndex = 0
            val pendingMap = mutableMapOf<Int, File>()

            try {
                for ((idx, file) in readyChannel) {
                    pendingMap[idx] = file
                    while (pendingMap.containsKey(nextExpectedIndex)) {
                        val readyFile = pendingMap.remove(nextExpectedIndex)!!
                        val currentIndex = nextExpectedIndex
                        nextExpectedIndex++
                        cacheManager.touchFile(readyFile)
                        scope.launch(Dispatchers.Main.immediate) {
                            if (currentIndex == 0) {
                                playerManager.startNewSession(readyFile)
                            } else {
                                playerManager.enqueueFile(readyFile)
                            }
                            onProgress(currentIndex, chunks.size, readyFile)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Handled via onError
            } finally {
                producer.join()
            }
        }
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        playerManager.stop()
    }

    fun release() {
        stop()
        playerManager.release()
        scope.cancel()
    }
}
