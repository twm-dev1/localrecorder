package com.localcore.recorder.ui

import android.app.Application
import android.content.Intent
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

data class RecorderUiState(
    val recordings: List<RecordingEntry> = emptyList(),
    val searchQuery: String = "",
    val selectedRecordingId: String? = null,
    val live: LiveRecordingState = LiveRecordingState(),
    val playback: PlaybackState = PlaybackState(),
    val speechStatus: FeatureStatus = FeatureStatus.UNAVAILABLE,
    val textStatus: FeatureStatus = FeatureStatus.UNAVAILABLE,
    val isSummarizing: Boolean = false,
    val isRetranscribing: Boolean = false,
    val aiStatusMessage: String = "",
) {
    val filteredRecordings: List<RecordingEntry>
        get() = RecordingSearch.filter(recordings, searchQuery)

    val selectedRecording: RecordingEntry?
        get() = recordings.firstOrNull { it.id == selectedRecordingId }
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
            val all = withContext(Dispatchers.IO) { RecordingRepository.loadAll(getApplication()) }
            _state.update { it.copy(recordings = all) }
        }
    }

    fun refreshLocalCoreStatus() {
        viewModelScope.launch {
            val speech = runCatching { localCore.checkStatus(Capability.SPEECH) }.getOrDefault(FeatureStatus.UNAVAILABLE)
            val text = runCatching { localCore.checkStatus(Capability.TEXT) }.getOrDefault(FeatureStatus.UNAVAILABLE)
            _state.update { it.copy(speechStatus = speech, textStatus = text) }
        }
    }

    fun updateSearch(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun openRecording(id: String) {
        val entry = _state.value.recordings.firstOrNull { it.id == id } ?: return
        playback.load(entry.audioPath)
        _state.update { it.copy(selectedRecordingId = id, aiStatusMessage = "") }
    }

    fun closeDetail() {
        playback.release()
        aiJob?.cancel()
        _state.update { it.copy(selectedRecordingId = null, isSummarizing = false, isRetranscribing = false, aiStatusMessage = "") }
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
            _state.update { it.copy(recordings = updated) }
        }
    }

    fun deleteRecording(id: String) {
        if (_state.value.selectedRecordingId == id) {
            playback.release()
        }
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { RecordingRepository.delete(getApplication(), id) }
            _state.update {
                it.copy(
                    recordings = updated,
                    selectedRecordingId = if (it.selectedRecordingId == id) null else it.selectedRecordingId,
                )
            }
        }
    }

    // --- LocalCore Offline AI Actions ---
    fun summarizeSelected(style: SummaryStyle = SummaryStyle.THREE_BULLETS) {
        val entry = _state.value.selectedRecording ?: return
        if (entry.transcript.isBlank()) {
            _state.update { it.copy(aiStatusMessage = "Transcribe the recording first before summarizing.") }
            return
        }
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(isSummarizing = true, aiStatusMessage = "Summarizing offline via LocalCore…") }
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
                        _state.update {
                            it.copy(
                                recordings = saved,
                                isSummarizing = false,
                                aiStatusMessage = "Summarized locally (${"%.1f".format(ev.metrics.decodeTokPerSec)} tok/s)",
                            )
                        }
                    }
                    is StreamEvent.Error -> {
                        _state.update {
                            it.copy(isSummarizing = false, aiStatusMessage = "LocalCore error: ${ev.message}")
                        }
                    }
                }
            }
        }
    }

    fun generateSmartTitle() {
        val entry = _state.value.selectedRecording ?: return
        if (entry.transcript.isBlank()) return
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            _state.update { it.copy(isSummarizing = true, aiStatusMessage = "Generating title offline…") }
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
                        _state.update { it.copy(isSummarizing = false, aiStatusMessage = "Title updated offline") }
                    }
                    is StreamEvent.Error -> {
                        _state.update { it.copy(isSummarizing = false, aiStatusMessage = "Title error: ${ev.message}") }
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
            _state.update { it.copy(isRetranscribing = true, aiStatusMessage = "Transcribing offline via LocalCore…") }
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
                                aiStatusMessage = "Transcribed offline in ${"%.1f".format(ev.durationMs / 1000.0)}s",
                            )
                        }
                    }
                    is TranscriptionEvent.Error -> {
                        _state.update { it.copy(isRetranscribing = false, aiStatusMessage = "Speech error: ${ev.message}") }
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
