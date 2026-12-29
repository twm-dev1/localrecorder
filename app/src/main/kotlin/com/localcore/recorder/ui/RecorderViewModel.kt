package com.localcore.recorder.ui

import android.app.Application
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.localcore.recorder.data.RecordingEntry
import com.localcore.recorder.data.RecordingRepository
import com.localcore.recorder.data.RecordingSearch
import com.localcore.recorder.playback.AudioPlaybackController
import com.localcore.recorder.playback.PlaybackState
import com.localcore.recorder.recording.LiveRecordingState
import com.localcore.recorder.recording.RecordingForegroundService
import com.localcore.sdk.Capability
import com.localcore.sdk.ChatMessage
import com.localcore.sdk.FeatureStatus
import com.localcore.sdk.GenerationOptions
import com.localcore.sdk.LocalCoreClient
import com.localcore.sdk.StreamEvent
import com.localcore.sdk.SummaryStyle
import com.localcore.sdk.TranscriptionEvent
import com.localcore.sdk.TranscriptionSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class RecorderUiState(
    val recordings: List<RecordingEntry> = emptyList(),
    val totalStorageBytes: Long = 0L,
    val searchQuery: String = "",
    val starredOnly: Boolean = false,
    val selectedRecordingId: String? = null,
    val live: LiveRecordingState = LiveRecordingState(),
    val playback: PlaybackState = PlaybackState(),
    val statusChecked: Boolean = false,
    val speechStatus: FeatureStatus = FeatureStatus.UNAVAILABLE,
    val textStatus: FeatureStatus = FeatureStatus.UNAVAILABLE,
    val isSummarizing: Boolean = false,
    val isRetranscribing: Boolean = false,
    val isGeneratingTitle: Boolean = false,
    val snackbarMessage: String = "",
    val lastRunDetails: String = "",
) {
    val filteredRecordings: List<RecordingEntry>
        get() {
            val base = if (starredOnly) recordings.filter { it.isStarred } else recordings
            return RecordingSearch.filter(base, searchQuery)
        }

    val selectedRecording: RecordingEntry?
        get() = recordings.firstOrNull { it.id == selectedRecordingId }

    val hasAnyStarred: Boolean
        get() = recordings.any { it.isStarred }

    val isBusyWithAi: Boolean
        get() = isSummarizing || isRetranscribing || isGeneratingTitle
}

class RecorderViewModel(application: Application) : AndroidViewModel(application) {
    private val localCore = LocalCoreClient(application)
    private val playback = AudioPlaybackController(viewModelScope)
    private val _state = MutableStateFlow(RecorderUiState())
    val state: StateFlow<RecorderUiState> = _state.asStateFlow()

    private var aiJob: Job? = null

    init {
        refreshRecordings()
        refreshLocalCoreStatus()

        viewModelScope.launch {
            RecordingForegroundService.state.collect { live ->
                _state.update { it.copy(live = live) }
                if (live.lastSavedEntryId != null) {
                    val savedId = live.lastSavedEntryId
                    RecordingForegroundService.consumeLastSavedId()
                    refreshRecordings()
                    openRecording(savedId)
                }
            }
        }

        viewModelScope.launch {
            playback.state.collect { pb ->
                _state.update { it.copy(playback = pb) }
            }
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            val (all, totalBytes) = withContext(Dispatchers.IO) {
                val list = RecordingRepository.loadAll(getApplication())
                val bytes = list.sumOf { entry ->
                    val f = File(entry.audioPath)
                    if (f.isFile) f.length() else 0L
                }
                list to bytes
            }
            _state.update {
                it.copy(
                    recordings = all,
                    totalStorageBytes = totalBytes,
                    starredOnly = if (all.none { r -> r.isStarred }) false else it.starredOnly,
                )
            }
        }
    }

    fun refreshLocalCoreStatus() {
        viewModelScope.launch {
            val speech = runCatching { localCore.checkStatus(Capability.SPEECH) }.getOrDefault(FeatureStatus.UNAVAILABLE)
            val text = runCatching { localCore.checkStatus(Capability.TEXT) }.getOrDefault(FeatureStatus.UNAVAILABLE)
            _state.update { it.copy(statusChecked = true, speechStatus = speech, textStatus = text) }
        }
    }

    fun updateSearch(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setStarredOnly(starredOnly: Boolean) {
        _state.update { it.copy(starredOnly = starredOnly) }
    }

    fun clearSnackbar() {
        _state.update { it.copy(snackbarMessage = "") }
    }

    fun openRecording(id: String) {
        val entry = _state.value.recordings.firstOrNull { it.id == id } ?: return
        playback.prepareMetadata(entry.audioPath, entry.durationMs)
        _state.update { it.copy(selectedRecordingId = id, snackbarMessage = "", lastRunDetails = "") }
    }

    fun onAppStopped() {
        playback.releaseIfNotPlaying()
    }

    /**
     * Imports an external audio file (e.g. GrapheneOS call recording, voicemail, or audio note)
     * into LocalRecorder's private storage, opens it immediately, and starts offline transcription.
     */
    fun importAudioUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = resolveDisplayName(ctx, uri)
                    val ext = resolveAudioExtension(ctx, uri, displayName)
                    val id = UUID.randomUUID().toString()
                    val dest = File(RecordingRepository.recordingsDir(ctx), "$id.$ext")
                    ctx.contentResolver.openInputStream(uri)?.use { inp ->
                        dest.outputStream().use { out -> inp.copyTo(out, 64 * 1024) }
                    } ?: error("Couldn't read selected audio file")

                    val durationMs = extractDurationMs(dest)
                    val cleanTitle = displayName
                        ?.substringBeforeLast('.')
                        ?.replace('_', ' ')
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: ("Imported " + SimpleDateFormat("MMM d • HH:mm", Locale.US).format(Date()))

                    val entry = RecordingEntry(
                        id = id,
                        title = cleanTitle,
                        createdAtMs = System.currentTimeMillis(),
                        durationMs = durationMs,
                        audioPath = dest.absolutePath,
                        waveformPeaks = syntheticWaveform(id, 96),
                    )
                    val updated = RecordingRepository.upsert(ctx, entry)
                    val totalBytes = updated.sumOf { r -> File(r.audioPath).takeIf { it.isFile }?.length() ?: 0L }
                    Triple(entry, updated, totalBytes)
                }
            }

            imported.onSuccess { (entry, updated, totalBytes) ->
                playback.prepareMetadata(entry.audioPath, entry.durationMs)
                _state.update {
                    it.copy(
                        recordings = updated,
                        totalStorageBytes = totalBytes,
                        selectedRecordingId = entry.id,
                        snackbarMessage = "Imported \"${entry.title}\"",
                        lastRunDetails = "",
                    )
                }
                val speechReady = _state.value.speechStatus == FeatureStatus.AVAILABLE ||
                    runCatching { localCore.checkStatus(Capability.SPEECH) }.getOrDefault(FeatureStatus.UNAVAILABLE) == FeatureStatus.AVAILABLE
                if (speechReady) {
                    retranscribeSelected()
                }
            }.onFailure { e ->
                _state.update { it.copy(snackbarMessage = "Couldn't import audio: ${e.message}") }
            }
        }
    }

    private fun resolveDisplayName(ctx: Application, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun resolveAudioExtension(ctx: Application, uri: Uri, displayName: String?): String {
        val fromName = displayName?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.length in 2..5 }
        if (fromName != null) return fromName
        val mime = ctx.contentResolver.getType(uri)?.lowercase().orEmpty()
        return when {
            "ogg" in mime || "opus" in mime -> "ogg"
            "mp4" in mime || "m4a" in mime || "aac" in mime -> "m4a"
            "mpeg" in mime || "mp3" in mime -> "mp3"
            "amr" in mime -> "amr"
            "flac" in mime -> "flac"
            else -> "wav"
        }
    }

    private fun extractDurationMs(file: File): Long = runCatching {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 1_000L
        } finally {
            runCatching { mmr.release() }
        }
    }.getOrDefault(1_000L)

    private fun syntheticWaveform(seed: String, bars: Int): List<Float> {
        var h = seed.hashCode().toLong()
        return List(bars) { idx ->
            h = h * 6364136223846793005L + 1442695040888963407L + idx
            val norm = ((h ushr 33) and 0xFFFFL).toFloat() / 65535f
            (0.18f + norm * 0.58f).coerceIn(0.12f, 0.85f)
        }
    }

    fun closeDetail() {
        playback.release()
        aiJob?.cancel()
        _state.update {
            it.copy(
                selectedRecordingId = null,
                isSummarizing = false,
                isRetranscribing = false,
                isGeneratingTitle = false,
                snackbarMessage = "",
                lastRunDetails = "",
            )
        }
    }

    // --- Recording Service Controls ---
    fun startRecording() {
        playback.release()
        _state.update { it.copy(selectedRecordingId = null) }
        val intent = Intent(getApplication(), RecordingForegroundService::class.java).setAction(RecordingForegroundService.ACTION_START)
        ContextCompat.startForegroundService(getApplication(), intent)
    }

    fun togglePauseRecording() {
        val action = if (_state.value.live.isPaused) {
            RecordingForegroundService.ACTION_RESUME
        } else {
            RecordingForegroundService.ACTION_PAUSE
        }
        val intent = Intent(getApplication(), RecordingForegroundService::class.java).setAction(action)
        getApplication<Application>().startService(intent)
    }

    fun saveRecording() {
        val intent = Intent(getApplication(), RecordingForegroundService::class.java).setAction(RecordingForegroundService.ACTION_SAVE)
        getApplication<Application>().startService(intent)
    }

    fun cancelRecording() {
        val intent = Intent(getApplication(), RecordingForegroundService::class.java).setAction(RecordingForegroundService.ACTION_CANCEL)
        getApplication<Application>().startService(intent)
    }

    // --- Playback Controls ---
    fun togglePlayPause() {
        val entry = _state.value.selectedRecording ?: return
        playback.togglePlayPause(entry.audioPath)
    }

    fun seekTo(ms: Long) = playback.seekTo(ms)

    fun seekAndPlaySegment(startMs: Long) {
        val entry = _state.value.selectedRecording ?: return
        playback.seekAndPlay(entry.audioPath, startMs)
    }

    fun skipBy(deltaMs: Long) = playback.skipBy(deltaMs)
    fun cycleSpeed() = playback.cycleSpeed()

    // --- Metadata Mutations ---
    fun renameRecording(id: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        val current = _state.value.recordings.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                RecordingRepository.upsert(getApplication(), current.copy(title = trimmed))
            }
            _state.update { it.copy(recordings = updated) }
        }
    }

    fun toggleStar(id: String) {
        val current = _state.value.recordings.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                RecordingRepository.upsert(getApplication(), current.copy(isStarred = !current.isStarred))
            }
            _state.update {
                it.copy(
                    recordings = updated,
                    starredOnly = if (updated.none { r -> r.isStarred }) false else it.starredOnly,
                )
            }
        }
    }

    fun deleteRecording(id: String) {
        if (_state.value.selectedRecordingId == id) {
            playback.release()
        }
        viewModelScope.launch {
            val (updated, totalBytes) = withContext(Dispatchers.IO) {
                val list = RecordingRepository.delete(getApplication(), id)
                val bytes = list.sumOf { entry ->
                    val f = File(entry.audioPath)
                    if (f.isFile) f.length() else 0L
                }
                list to bytes
            }
            _state.update {
                it.copy(
                    recordings = updated,
                    totalStorageBytes = totalBytes,
                    selectedRecordingId = if (it.selectedRecordingId == id) null else it.selectedRecordingId,
                    starredOnly = if (updated.none { r -> r.isStarred }) false else it.starredOnly,
                )
            }
        }
    }

    // --- On-Device AI Actions ---
    fun summarizeSelected(style: SummaryStyle = SummaryStyle.THREE_BULLETS) {
        val entry = _state.value.selectedRecording ?: return
        if (entry.transcript.isBlank()) {
            _state.update { it.copy(snackbarMessage = "Transcribe the recording first to generate a summary.") }
            return
        }
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(isSummarizing = true, snackbarMessage = "") }
            val sb = StringBuilder()
            localCore.summarize(entry.transcript, style = style).collect { ev ->
                when (ev) {
                    is StreamEvent.Token -> {
                        sb.append(ev.piece)
                        val partialSummary = sb.toString()
                        _state.update { st ->
                            st.copy(
                                recordings = st.recordings.map {
                                    if (it.id == entry.id) it.copy(summary = partialSummary, summaryStyle = style.wireName) else it
                                },
                            )
                        }
                    }
                    is StreamEvent.Completed -> {
                        val finalSummary = ev.fullText.ifBlank { sb.toString() }.trim()
                        val latest = _state.value.recordings.firstOrNull { it.id == entry.id } ?: entry
                        val saved = withContext(Dispatchers.IO) {
                            RecordingRepository.upsert(
                                getApplication(),
                                latest.copy(summary = finalSummary, summaryStyle = style.wireName),
                            )
                        }
                        val details = "Summary: ${ev.metrics.generatedTokens} tokens • " +
                            "${"%.1f".format(ev.metrics.decodeTokPerSec)} tok/s (${"%.1f".format(ev.metrics.totalMs / 1000.0)}s)"
                        _state.update {
                            it.copy(
                                recordings = saved,
                                isSummarizing = false,
                                lastRunDetails = details,
                            )
                        }
                    }
                    is StreamEvent.Error -> {
                        _state.update {
                            it.copy(
                                isSummarizing = false,
                                snackbarMessage = "Couldn't generate summary: ${ev.message}",
                            )
                        }
                    }
                }
            }
        }
    }

    fun generateSmartTitle() {
        val entry = _state.value.selectedRecording ?: return
        if (entry.transcript.isBlank()) {
            _state.update { it.copy(snackbarMessage = "Transcribe the recording first to suggest a title.") }
            return
        }
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(isGeneratingTitle = true, snackbarMessage = "") }
            val prompt = listOf(
                ChatMessage("system", "Generate a concise 3 to 6 word title for this voice recording transcript. Output only the title, no quotes or punctuation."),
                ChatMessage("user", entry.transcript.take(1500)),
            )
            var titleOut = ""
            localCore.generateStream(prompt, GenerationOptions(maxTokens = 24, temperature = 0.25f)).collect { ev ->
                when (ev) {
                    is StreamEvent.Token -> titleOut += ev.piece
                    is StreamEvent.Completed -> {
                        val clean = (ev.fullText.ifBlank { titleOut })
                            .lineSequence().firstOrNull().orEmpty()
                            .trim().trim('"', '\'', '.', '*')
                            .take(64)
                        if (clean.isNotBlank()) {
                            renameRecording(entry.id, clean)
                        }
                        _state.update {
                            it.copy(
                                isGeneratingTitle = false,
                                snackbarMessage = if (clean.isNotBlank()) "Title updated" else "",
                                lastRunDetails = "Title generated in ${"%.1f".format(ev.metrics.totalMs / 1000.0)}s",
                            )
                        }
                    }
                    is StreamEvent.Error -> {
                        _state.update {
                            it.copy(
                                isGeneratingTitle = false,
                                snackbarMessage = "Couldn't suggest title: ${ev.message}",
                            )
                        }
                    }
                }
            }
        }
    }

    fun retranscribeSelected() {
        val entry = _state.value.selectedRecording ?: return
        val file = File(entry.audioPath)
        if (!file.isFile) return
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(isRetranscribing = true, snackbarMessage = "") }
            val segs = mutableListOf<TranscriptionSegment>()
            localCore.transcribeAudioFile(file, useVad = true).collect { ev ->
                when (ev) {
                    is TranscriptionEvent.Partial -> Unit
                    is TranscriptionEvent.Segment -> {
                        segs += ev.segment
                        _state.update { st ->
                            st.copy(
                                recordings = st.recordings.map {
                                    if (it.id == entry.id) {
                                        it.copy(segments = segs.toList(), transcript = segs.joinToString(" ") { s -> s.text })
                                    } else {
                                        it
                                    }
                                },
                            )
                        }
                    }
                    is TranscriptionEvent.Completed -> {
                        val latest = _state.value.recordings.firstOrNull { it.id == entry.id } ?: entry
                        val saved = withContext(Dispatchers.IO) {
                            RecordingRepository.upsert(
                                getApplication(),
                                latest.copy(transcript = ev.fullText, segments = ev.segments),
                            )
                        }
                        _state.update {
                            it.copy(
                                recordings = saved,
                                isRetranscribing = false,
                                lastRunDetails = "Transcribed in ${"%.1f".format(ev.durationMs / 1000.0)}s (${ev.segments.size} segments)",
                            )
                        }
                    }
                    is TranscriptionEvent.Error -> {
                        _state.update {
                            it.copy(
                                isRetranscribing = false,
                                snackbarMessage = "Couldn't transcribe audio: ${ev.message}",
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onCleared() {
        aiJob?.cancel()
        playback.release()
        localCore.disconnect()
        super.onCleared()
    }
}
