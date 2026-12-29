package com.localcore.recorder.playback

import android.media.MediaPlayer
import android.media.PlaybackParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackState(
    val loadedAudioPath: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
)

class AudioPlaybackController(private val scope: CoroutineScope) {
    private var player: MediaPlayer? = null
    private var pollJob: Job? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    fun load(audioPath: String) {
        if (_state.value.loadedAudioPath == audioPath && player != null) return
        release()
        val mp = MediaPlayer()
        runCatching {
            mp.setDataSource(audioPath)
            mp.prepare()
            mp.setOnCompletionListener {
                _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
            }
            player = mp
            _state.value = PlaybackState(
                loadedAudioPath = audioPath,
                isPlaying = false,
                positionMs = 0L,
                durationMs = mp.duration.toLong().coerceAtLeast(1L),
                speed = 1.0f,
            )
        }.onFailure {
            runCatching { mp.release() }
        }
    }

    fun togglePlayPause(audioPath: String) {
        if (_state.value.loadedAudioPath != audioPath || player == null) {
            load(audioPath)
        }
        val mp = player ?: return
        if (mp.isPlaying) {
            mp.pause()
            _state.update { it.copy(isPlaying = false, positionMs = mp.currentPosition.toLong()) }
            pollJob?.cancel()
        } else {
            if (mp.currentPosition >= mp.duration - 100) {
                mp.seekTo(0)
            }
            runCatching { mp.playbackParams = PlaybackParams().setSpeed(_state.value.speed) }
            mp.start()
            _state.update { it.copy(isPlaying = true) }
            startPolling()
        }
    }

    fun seekTo(ms: Long) {
        val mp = player ?: return
        val clamped = ms.coerceIn(0L, mp.duration.toLong())
        mp.seekTo(clamped.toInt())
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekAndPlay(audioPath: String, ms: Long) {
        if (_state.value.loadedAudioPath != audioPath || player == null) {
            load(audioPath)
        }
        val mp = player ?: return
        val clamped = ms.coerceIn(0L, mp.duration.toLong())
        mp.seekTo(clamped.toInt())
        if (!mp.isPlaying) {
            runCatching { mp.playbackParams = PlaybackParams().setSpeed(_state.value.speed) }
            mp.start()
            startPolling()
        }
        _state.update { it.copy(isPlaying = true, positionMs = clamped) }
    }

    fun skipBy(deltaMs: Long) {
        val mp = player ?: return
        seekTo(mp.currentPosition.toLong() + deltaMs)
    }

    fun cycleSpeed() {
        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)
        val cur = _state.value.speed
        val next = speeds[(speeds.indexOfFirst { it == cur } + 1) % speeds.size]
        _state.update { it.copy(speed = next) }
        val mp = player ?: return
        if (mp.isPlaying) {
            runCatching { mp.playbackParams = PlaybackParams().setSpeed(next) }
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                val mp = player ?: break
                if (mp.isPlaying) {
                    _state.update { it.copy(positionMs = mp.currentPosition.toLong(), isPlaying = true) }
                } else {
                    break
                }
                delay(50L)
            }
        }
    }

    fun release() {
        pollJob?.cancel()
        pollJob = null
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        _state.value = PlaybackState()
    }
}
