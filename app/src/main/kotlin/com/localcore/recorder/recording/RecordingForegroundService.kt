package com.localcore.recorder.recording

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.localcore.recorder.MainActivity
import com.localcore.recorder.data.RecordingEntry
import com.localcore.recorder.data.RecordingRepository
import com.localcore.recorder.data.RecordingSearch
import com.localcore.sdk.LocalCoreClient
import com.localcore.sdk.TranscriptionSegment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

data class LiveRecordingState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val isFinalizing: Boolean = false,
    val elapsedMs: Long = 0L,
    val liveWaveform: List<Float> = emptyList(),
    val liveTranscript: String = "",
    val liveSegments: List<TranscriptionSegment> = emptyList(),
    val localCoreConnected: Boolean = false,
    val statusNote: String = "",
    val lastSavedEntryId: String? = null,
)

/**
 * Foreground microphone service so recording + live LocalCore offline transcription keep running
 * cleanly even when the screen locks or you switch apps.
 */
class RecordingForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var localCoreClient: LocalCoreClient

    private val isPausedFlag = AtomicBoolean(false)
    private val isStoppingFlag = AtomicBoolean(false)
    private var captureJob: Job? = null
    private var currentRecordingId: String? = null
    private var currentAudioFile: File? = null
    private var currentCreatedAtMs: Long = 0L
    private var liveSessionId: String? = null
    private val allAmplitudes = ArrayList<Float>(1024)
    private var finalTranscriptDeferred: CompletableDeferred<Pair<String, List<TranscriptionSegment>>>? = null

    override fun onCreate() {
        super.onCreate()
        localCoreClient = LocalCoreClient(applicationContext)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecordingSession()
            ACTION_PAUSE -> {
                isPausedFlag.set(true)
                _state.update { it.copy(isPaused = true, statusNote = "Paused") }
                updateNotification("Recording paused")
            }
            ACTION_RESUME -> {
                isPausedFlag.set(false)
                _state.update { it.copy(isPaused = false, statusNote = "") }
                updateNotification("Recording")
            }
            ACTION_SAVE -> finishRecordingSession(save = true)
            ACTION_CANCEL -> finishRecordingSession(save = false)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startRecordingSession() {
        if (captureJob?.isActive == true) return

        val id = UUID.randomUUID().toString()
        val file = File(RecordingRepository.recordingsDir(applicationContext), "$id.wav")
        currentRecordingId = id
        currentAudioFile = file
        currentCreatedAtMs = System.currentTimeMillis()
        isPausedFlag.set(false)
        isStoppingFlag.set(false)
        allAmplitudes.clear()
        finalTranscriptDeferred = CompletableDeferred()

        _state.value = LiveRecordingState(
            isActive = true,
            isPaused = false,
            elapsedMs = 0L,
            liveWaveform = emptyList(),
            liveTranscript = "",
            liveSegments = emptyList(),
            statusNote = "",
        )

        val notification = buildNotification("Recording")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        captureJob = serviceScope.launch {
            // Try starting live LocalCore offline transcription (recording still succeeds even if Speech model isn't installed yet)
            val sid = runCatching {
                localCoreClient.startLiveTranscription(
                    onPartial = { partial ->
                        _state.update { it.copy(liveTranscript = partial, localCoreConnected = true, statusNote = "") }
                    },
                    onSegment = { seg ->
                        _state.update { st ->
                            val nextSegs = st.liveSegments + seg
                            st.copy(liveSegments = nextSegs, liveTranscript = nextSegs.joinToString(" ") { it.text })
                        }
                    },
                    onCompleted = { full, segs, _ ->
                        finalTranscriptDeferred?.complete(full to segs)
                    },
                    onError = { _, _ ->
                        _state.update { it.copy(localCoreConnected = false, statusNote = "Audio only") }
                        finalTranscriptDeferred?.complete("" to emptyList())
                    },
                )
            }.getOrElse {
                _state.update { it.copy(localCoreConnected = false, statusNote = "Audio only") }
                finalTranscriptDeferred?.complete("" to emptyList())
                null
            }
            liveSessionId = sid
            if (sid != null) {
                _state.update { it.copy(localCoreConnected = true, statusNote = "") }
            }

            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(sampleRate / 2)

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                _state.update { it.copy(isActive = false, statusNote = "Microphone failed to initialize") }
                stopSelf()
                return@launch
            }

            val writer = WavWriter(file, sampleRate = sampleRate)
            val readBuf = ShortArray(1600) // 100ms chunks @ 16 kHz (responsive 10Hz waveform + smooth IPC)
            var totalSamplesWritten = 0L

            try {
                recorder.startRecording()
                var hwPaused = false
                while (isActive && !isStoppingFlag.get()) {
                    if (isPausedFlag.get()) {
                        if (!hwPaused) {
                            runCatching { recorder.stop() }
                            hwPaused = true
                        }
                        delay(120L)
                        continue
                    } else if (hwPaused) {
                        runCatching { recorder.startRecording() }
                        hwPaused = false
                    }

                    val read = recorder.read(readBuf, 0, readBuf.size)
                    if (read <= 0) continue

                    writer.writePcm16(readBuf, read)
                    totalSamplesWritten += read

                    // Compute normalized RMS amplitude for the Pixel-style live waveform
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val v = readBuf[i] / 32768.0
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    // Perceptual boost so normal speech fills the waveform bars naturally
                    val barHeight = (rms * 5.5f).coerceIn(0.05f, 1.0f)
                    synchronized(allAmplitudes) { allAmplitudes.add(barHeight) }

                    val elapsedMs = (totalSamplesWritten * 1000L) / sampleRate
                    _state.update { st ->
                        val tail = (st.liveWaveform + barHeight).takeLast(72)
                        st.copy(elapsedMs = elapsedMs, liveWaveform = tail)
                    }

                    // Stream live PCM16 audio chunk to LocalCore for offline speech-to-text
                    val activeSid = liveSessionId
                    if (activeSid != null) {
                        val slice = if (read == readBuf.size) readBuf.copyOf() else readBuf.copyOf(read)
                        runCatching { localCoreClient.feedLiveAudio(activeSid, slice, sampleRate) }
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                val finalDurationMs = runCatching { writer.finish() }.getOrDefault(0L)
                _state.update { it.copy(elapsedMs = finalDurationMs) }
            }
        }
    }

    private fun finishRecordingSession(save: Boolean) {
        if (isStoppingFlag.getAndSet(true)) return
        val job = captureJob
        val file = currentAudioFile
        val id = currentRecordingId
        val createdAt = currentCreatedAtMs
        val sid = liveSessionId

        _state.update {
            it.copy(
                isFinalizing = save,
                isPaused = false,
                statusNote = if (save) "Saving…" else "Cancelling…",
            )
        }

        serviceScope.launch {
            runCatching { job?.join() }

            if (!save) {
                if (sid != null) runCatching { localCoreClient.cancelRequest(sid) }
                runCatching { file?.delete() }
                _state.value = LiveRecordingState()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }

            // Finalize LocalCore offline transcription and wait briefly for timestamped segments
            if (sid != null) {
                runCatching { localCoreClient.finishLiveTranscription(sid) }
            }
            val resultPair = withTimeoutOrNull(25_000L) { finalTranscriptDeferred?.await() }
            val fallbackText = _state.value.liveTranscript
            val finalText = resultPair?.first?.takeIf { it.isNotBlank() } ?: fallbackText
            val finalSegs = resultPair?.second?.takeIf { it.isNotEmpty() } ?: _state.value.liveSegments

            if (file != null && id != null && file.exists()) {
                val peaks = synchronized(allAmplitudes) { RecordingSearch.downsamplePeaks(allAmplitudes.toList(), 120) }
                val defaultTitle = SimpleDateFormat("MMM d • HH:mm", Locale.US).format(Date(createdAt))
                val entry = RecordingEntry(
                    id = id,
                    title = defaultTitle,
                    createdAtMs = createdAt,
                    durationMs = _state.value.elapsedMs,
                    audioPath = file.absolutePath,
                    waveformPeaks = peaks,
                    transcript = finalText,
                    segments = finalSegs,
                )
                RecordingRepository.upsert(applicationContext, entry)
                _state.value = LiveRecordingState(lastSavedEntryId = entry.id)
            } else {
                _state.value = LiveRecordingState()
            }

            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        localCoreClient.disconnect()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Audio Recording",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Active offline audio recording & transcription"
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("LocalRecorder")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    companion object {
        const val ACTION_START = "com.localcore.recorder.ACTION_START"
        const val ACTION_PAUSE = "com.localcore.recorder.ACTION_PAUSE"
        const val ACTION_RESUME = "com.localcore.recorder.ACTION_RESUME"
        const val ACTION_SAVE = "com.localcore.recorder.ACTION_SAVE"
        const val ACTION_CANCEL = "com.localcore.recorder.ACTION_CANCEL"

        private const val CHANNEL_ID = "localrecorder_active"
        private const val NOTIF_ID = 1042

        private val _state = MutableStateFlow(LiveRecordingState())
        val state: StateFlow<LiveRecordingState> = _state.asStateFlow()

        fun consumeLastSavedId() {
            _state.update { it.copy(lastSavedEntryId = null) }
        }
    }
}
