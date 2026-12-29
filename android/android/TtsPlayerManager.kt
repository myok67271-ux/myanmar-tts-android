package com.example.myanmartts

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

class TtsPlayerManager(context: Context) {
    private val player: ExoPlayer = ExoPlayer.Builder(context).build()

    fun startNewSession(firstFile: File) {
        val item = MediaItem.fromUri(firstFile.toURI().toString())
        player.stop()
        player.clearMediaItems()
        player.setMediaItem(item)
        player.prepare()
        player.play()
    }

    fun enqueueFile(file: File) {
        if (player.mediaItemCount == 0) {
            startNewSession(file)
            return
        }
        val item = MediaItem.fromUri(file.toURI().toString())
        player.addMediaItem(item)
        if (!player.isPlaying) {
            player.play()
        }
    }

    fun currentFilePath(): String? {
        return player.currentMediaItem?.localConfiguration?.uri?.path
    }

    fun stop() {
        player.stop()
        player.clearMediaItems()
    }

    fun release() {
        player.release()
    }
}
