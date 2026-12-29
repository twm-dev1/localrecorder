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

/**
 * Lazy-allocating MediaPlayer wrapper so viewing a recording detail screen without playing
 * holds zero native audio resources, and backgrounding while paused releases MediaPlayer cleanly.
 */
class AudioPlaybackController(private val scope: CoroutineScope) {
    private var player: MediaPlayer? = null
    private var pollJob: Job? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    fun prepareMetadata(audioPath: String, knownDurationMs: Long) {
        if (_state.value.loadedAudioPath == audioPath) return
        release()
        _state.value = PlaybackState(
            loadedAudioPath = audioPath,
            isPlaying = false,
            positionMs = 0L,
            durationMs = knownDurationMs.coerceAtLeast(1L),
            speed = 1.0f,
        )
    }

    private fun ensurePlayer(audioPath: String): MediaPlayer? {
        if (_state.value.loadedAudioPath == audioPath && player != null) return player
        releasePlayerOnly()
        val mp = MediaPlayer()
        return runCatching {
            mp.setDataSource(audioPath)
            mp.prepare()
            mp.setOnCompletionListener {
                pollJob?.cancel()
                pollJob = null
                _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
            }
            player = mp
            val dur = mp.duration.toLong().coerceAtLeast(1L)
            val savedPos = _state.value.positionMs.coerceIn(0L, dur)
            if (savedPos > 0L) {
                mp.seekTo(savedPos.toInt())
            }
            _state.update {
                it.copy(
                    loadedAudioPath = audioPath,
                    durationMs = dur,
                    positionMs = savedPos,
                )
            }
            mp
        }.getOrElse {
            runCatching { mp.release() }
            null
        }
    }

    fun togglePlayPause(audioPath: String) {
        val mp = ensurePlayer(audioPath) ?: return
        if (mp.isPlaying) {
            mp.pause()
            pollJob?.cancel()
            pollJob = null
            _state.update { it.copy(isPlaying = false, positionMs = mp.currentPosition.toLong()) }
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
        val dur = _state.value.durationMs.coerceAtLeast(1L)
        val clamped = ms.coerceIn(0L, dur)
        player?.seekTo(clamped.toInt())
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekAndPlay(audioPath: String, ms: Long) {
        val mp = ensurePlayer(audioPath) ?: return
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
        val cur = player?.currentPosition?.toLong() ?: _state.value.positionMs
        seekTo(cur + deltaMs)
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

    /**
     * Releases native MediaPlayer when the UI goes to background and audio isn't actively playing,
     * preserving position and speed for instant resume.
     */
    fun releaseIfNotPlaying() {
        if (!_state.value.isPlaying) {
            releasePlayerOnly()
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

    private fun releasePlayerOnly() {
        pollJob?.cancel()
        pollJob = null
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
    }

    fun release() {
        releasePlayerOnly()
        _state.value = PlaybackState()
    }
}
