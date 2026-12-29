package com.localcore.recorder

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localcore.recorder.data.RecordingEntry
import com.localcore.recorder.ui.InteractiveWaveformScrubber
import com.localcore.recorder.ui.LiveWaveformCanvas
import com.localcore.recorder.ui.LocalRecorderTheme
import com.localcore.recorder.ui.MiniWaveformPreview
import com.localcore.recorder.ui.RecorderRed
import com.localcore.recorder.ui.RecorderUiState
import com.localcore.recorder.ui.RecorderViewModel
import com.localcore.recorder.ui.recorderCoralColor
import com.localcore.sdk.Capability
import com.localcore.sdk.FeatureStatus
import com.localcore.sdk.LocalCoreClient
import com.localcore.sdk.SummaryStyle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: RecorderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        setContent {
            LocalRecorderTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                LocalRecorderApp(state = state, vm = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshLocalCoreStatus()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppStopped()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) {
            viewModel.importAudioUri(uri)
        }
    }
}

@Composable
private fun LocalRecorderApp(state: RecorderUiState, vm: RecorderViewModel) {
    val context = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results[Manifest.permission.RECORD_AUDIO] == true) {
            vm.startRecording()
        } else {
            Toast.makeText(context, "Microphone permission is required to record", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestAndStartRecording() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed += Manifest.permission.RECORD_AUDIO
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isEmpty()) {
            vm.startRecording()
        } else {
            permLauncher.launch(needed.toTypedArray())
        }
    }

    when {
        state.live.isActive || state.live.isFinalizing -> {
            LiveRecordingScreen(state = state, vm = vm)
        }
        state.selectedRecording != null -> {
            BackHandler { vm.closeDetail() }
            RecordingDetailScreen(
                entry = state.selectedRecording!!,
                state = state,
                vm = vm,
            )
        }
        else -> {
            RecordingsHomeScreen(
                state = state,
                vm = vm,
                onStartRecord = { requestAndStartRecording() },
            )
        }
    }
}

// -----------------------------------------------------------------------------
// 1. HOME SCREEN — Clean Pixel Recorder Library + Search + Centered Red Record Button
// -----------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordingsHomeScreen(
    state: RecorderUiState,
    vm: RecorderViewModel,
    onStartRecord: () -> Unit,
) {
    val context = LocalContext.current
    var showSettingsSheet by remember { mutableStateOf(false) }
    var dismissedSetupPrompt by rememberSaveable { mutableStateOf(false) }
    val coral = recorderCoralColor()
    val audioImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.importAudioUri(uri)
    }

    fun openLocalCoreSetup(cap: Capability) {
        runCatching { context.startActivity(LocalCoreClient.createSetupIntent(cap)) }
            .onFailure {
                Toast.makeText(context, "Install LocalCore to manage on-device models", Toast.LENGTH_LONG).show()
            }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
            ) {
                Text(
                    "Recorder",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(8.dp))

                ListItem(
                    headlineContent = { Text("Import audio") },
                    supportingContent = { Text("Transcribe a call recording, voicemail, or audio file") },
                    leadingContent = { Icon(Icons.Outlined.AudioFile, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        audioImporter.launch(arrayOf("audio/*"))
                    },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                ListItem(
                    headlineContent = { Text("Transcription") },
                    supportingContent = {
                        Text(if (state.speechStatus == FeatureStatus.AVAILABLE) "Ready" else "Set up speech model in LocalCore")
                    },
                    leadingContent = { Icon(Icons.Outlined.Mic, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        openLocalCoreSetup(Capability.SPEECH)
                    },
                )
                ListItem(
                    headlineContent = { Text("Summaries & titles") },
                    supportingContent = {
                        Text(if (state.textStatus == FeatureStatus.AVAILABLE) "Ready" else "Set up text model in LocalCore")
                    },
                    leadingContent = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        showSettingsSheet = false
                        openLocalCoreSetup(Capability.TEXT)
                    },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                ListItem(
                    headlineContent = { Text("Storage") },
                    supportingContent = {
                        val count = state.recordings.size
                        val label = if (count == 1) "1 recording" else "$count recordings"
                        Text("$label • ${formatBytes(state.totalStorageBytes)}")
                    },
                    leadingContent = { Icon(Icons.Outlined.Storage, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                ListItem(
                    headlineContent = { Text("On-device privacy") },
                    supportingContent = { Text("No network permission. Audio and transcripts never leave your phone.") },
                    leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }

    Scaffold { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 124.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Pixel Recorder Pill Search Bar
                item {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = { vm.updateSearch(it) },
                                placeholder = {
                                    Text(
                                        "Search recordings",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                ),
                            )
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { vm.updateSearch("") }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                                }
                            } else {
                                IconButton(onClick = { showSettingsSheet = true }) {
                                    Icon(
                                        Icons.Outlined.Tune,
                                        contentDescription = "Recorder settings",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                // Only show a calm setup card when speech transcription isn't set up yet
                if (state.statusChecked && state.speechStatus != FeatureStatus.AVAILABLE && !dismissedSetupPrompt) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Set up live transcription",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        "Download a speech model in LocalCore to transcribe recordings.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                    )
                                }
                                TextButton(onClick = { openLocalCoreSetup(Capability.SPEECH) }) {
                                    Text("Set up")
                                }
                                IconButton(onClick = { dismissedSetupPrompt = true }) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "Dismiss",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Clean header & optional Starred filter when starred items exist
                if (state.recordings.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "Recordings",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.hasAnyStarred) {
                                FilterChip(
                                    selected = state.starredOnly,
                                    onClick = { vm.setStarredOnly(!state.starredOnly) },
                                    label = { Text("Starred") },
                                    leadingIcon = {
                                        Icon(
                                            if (state.starredOnly) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                val list = state.filteredRecordings
                if (list.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 84.dp, start = 24.dp, end = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Outlined.GraphicEq,
                                    contentDescription = null,
                                    tint = coral.copy(alpha = 0.65f),
                                    modifier = Modifier.size(56.dp),
                                )
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    text = if (state.searchQuery.isNotBlank()) "No matching recordings" else "Tap the record button to start",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = if (state.searchQuery.isNotBlank()) {
                                        "Try searching by title or words spoken."
                                    } else {
                                        "Your recordings and transcripts stay on this device."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(list, key = { it.id }) { entry ->
                        RecordingListCard(
                            entry = entry,
                            coralColor = coral,
                            onClick = { vm.openRecording(entry.id) },
                            onToggleStar = { vm.toggleStar(entry.id) },
                        )
                    }
                }
            }

            // Iconic Pixel Recorder Centered Red Record Button
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 26.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = RecorderRed,
                    shadowElevation = 6.dp,
                    border = BorderStroke(4.dp, coral.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .size(74.dp)
                        .clickable { onStartRecord() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Mic,
                            contentDescription = "Start recording",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingListCard(
    entry: RecordingEntry,
    coralColor: Color,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
) {
    val dateStr = remember(entry.createdAtMs) {
        SimpleDateFormat("MMM d • HH:mm", Locale.US).format(Date(entry.createdAtMs))
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "$dateStr  •  ${RecordingEntry.formatDuration(entry.durationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onToggleStar, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (entry.isStarred) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                        contentDescription = if (entry.isStarred) "Remove star" else "Star",
                        tint = if (entry.isStarred) coralColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            MiniWaveformPreview(
                peaks = entry.waveformPeaks,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
            )

            val preview = entry.summary.ifBlank { entry.transcript }
            if (preview.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 2. LIVE RECORDING SCREEN — Pixel Recorder Audio | Transcript + Scrolling Bars
// -----------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LiveRecordingScreen(state: RecorderUiState, vm: RecorderViewModel) {
    var activeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Audio, 1 = Transcript
    val live = state.live
    val coral = recorderCoralColor()

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SingleChoiceSegmentedButtonRow {
                SegmentedButton(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    label = { Text("Audio") },
                )
                SegmentedButton(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    label = { Text("Transcript") },
                )
            }

            Spacer(Modifier.height(28.dp))

            val mins = (live.elapsedMs / 1000L) / 60L
            val secs = (live.elapsedMs / 1000L) % 60L
            val tenths = (live.elapsedMs % 1000L) / 100L
            Text(
                text = "%02d:%02d.%d".format(mins, secs, tenths),
                style = MaterialTheme.typography.displayMedium.copy(
                    fontWeight = FontWeight.Light,
                    fontFeatureSettings = "tnum",
                ),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    live.isFinalizing -> "Saving…"
                    live.isPaused -> "Paused"
                    live.statusNote.isNotBlank() -> live.statusNote
                    else -> "Recording"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (live.isPaused || live.isFinalizing) MaterialTheme.colorScheme.onSurfaceVariant else coral,
            )

            Spacer(Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                if (live.isFinalizing) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = coral)
                        Spacer(Modifier.height(14.dp))
                        Text("Saving recording…", style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (activeTab == 0) {
                    LiveWaveformCanvas(
                        amplitudes = live.liveWaveform,
                        isPaused = live.isPaused,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(20.dp),
                        ) {
                            Text(
                                text = live.liveTranscript.ifBlank {
                                    if (live.statusNote == "Audio only") {
                                        "Live transcription isn't set up. Your audio is still being recorded."
                                    } else {
                                        "Start speaking to see a live transcript…"
                                    }
                                },
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                                color = if (live.liveTranscript.isBlank()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { vm.cancelRecording() },
                    enabled = !live.isFinalizing,
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete")
                }

                Surface(
                    shape = CircleShape,
                    color = if (live.isPaused) RecorderRed else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(2.dp, coral),
                    modifier = Modifier
                        .size(72.dp)
                        .clickable(enabled = !live.isFinalizing) { vm.togglePauseRecording() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (live.isPaused) Icons.Outlined.Mic else Icons.Outlined.Pause,
                            contentDescription = if (live.isPaused) "Resume" else "Pause",
                            tint = if (live.isPaused) Color.White else coral,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }

                Button(
                    onClick = { vm.saveRecording() },
                    enabled = !live.isFinalizing,
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save")
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 3. DETAIL & PLAYBACK SCREEN — Audio Scrubber | Synced Transcript | Summary
// -----------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordingDetailScreen(
    entry: RecordingEntry,
    state: RecorderUiState,
    vm: RecorderViewModel,
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coral = recorderCoralColor()

    var detailTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Audio, 1 = Transcript, 2 = Summary
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember(entry.id, entry.title) { mutableStateOf(entry.title) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var selectedSummaryStyle by remember { mutableStateOf(SummaryStyle.THREE_BULLETS) }

    val pb = state.playback
    val durationMs = pb.durationMs.coerceAtLeast(entry.durationMs).coerceAtLeast(1L)
    val progress = (pb.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    LaunchedEffect(state.snackbarMessage) {
        if (state.snackbarMessage.isNotBlank()) {
            snackbarHostState.showSnackbar(state.snackbarMessage)
            vm.clearSnackbar()
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename recording") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.renameRecording(entry.id, renameDraft)
                        showRenameDialog = false
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete recording?") },
            text = { Text("This will permanently delete \"${entry.title}\" and its transcript from your device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        vm.deleteRecording(entry.id)
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text("Share") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            showShareDialog = false
                            shareText(context, entry.title, entry.toExportMarkdown())
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Transcript & summary (text)")
                    }
                    OutlinedButton(
                        onClick = {
                            showShareDialog = false
                            shareAudioFile(context, entry)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val ext = File(entry.audioPath).extension.lowercase().ifBlank { "wav" }
                        Text("Audio file (.$ext)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareDialog = false }) { Text("Close") }
            },
        )
    }

    if (showDetailsSheet) {
        val audioFile = remember(entry.audioPath) { File(entry.audioPath) }
        val fileSize = remember(entry.audioPath) { if (audioFile.isFile) formatBytes(audioFile.length()) else "Unknown" }
        val wordCount = remember(entry.transcript) {
            entry.transcript.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        }
        val recordedAt = remember(entry.createdAtMs) {
            SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date(entry.createdAtMs))
        }
        ModalBottomSheet(onDismissRequest = { showDetailsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Recording details", style = MaterialTheme.typography.headlineSmall)
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                InfoRow("Recorded", recordedAt)
                InfoRow("Duration", RecordingEntry.formatDuration(durationMs))
                InfoRow("Audio size", fileSize)
                val extLabel = File(entry.audioPath).extension.uppercase().ifBlank { "WAV" }
                InfoRow("Format", if (extLabel == "WAV") "16 kHz Mono WAV" else "$extLabel audio")
                InfoRow("Transcript words", "$wordCount")
                if (state.lastRunDetails.isNotBlank()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    InfoRow("Last processing", state.lastRunDetails)
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.closeDetail() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column(modifier = Modifier.clickable { showRenameDialog = true }) {
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date(entry.createdAtMs)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showShareDialog = true }) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share")
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showRenameDialog = true
                                },
                            )
                            if (entry.transcript.isNotBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Suggest title") },
                                    leadingIcon = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
                                    enabled = !state.isBusyWithAi,
                                    onClick = {
                                        showOverflowMenu = false
                                        vm.generateSmartTitle()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Re-transcribe") },
                                leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                enabled = !state.isBusyWithAi,
                                onClick = {
                                    showOverflowMenu = false
                                    vm.retranscribeSelected()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Details") },
                                leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showDetailsSheet = true
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showDeleteConfirm = true
                                },
                            )
                        }
                    }
                },
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("Audio", "Transcript", "Summary").forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = detailTab == idx,
                            onClick = { detailTab = idx },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                            label = { Text(label) },
                        )
                    }
                }
            }

            if (state.isBusyWithAi) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            // Content Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
            ) {
                when (detailTab) {
                    0 -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            InteractiveWaveformScrubber(
                                peaks = entry.waveformPeaks,
                                progress = progress,
                                onSeekFraction = { frac -> vm.seekTo((frac * durationMs).toLong()) },
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    RecordingEntry.formatDuration(pb.positionMs),
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    RecordingEntry.formatDuration(durationMs),
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(20.dp))
                            if (entry.summary.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { detailTab = 2 },
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Text(
                                            "Summary",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            entry.summary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        if (entry.segments.isNotEmpty()) {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 12.dp),
                            ) {
                                items(entry.segments) { seg ->
                                    val isCurrent = pb.positionMs in seg.startMs..seg.endMs.coerceAtLeast(seg.startMs + 500L)
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLow
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { vm.seekAndPlaySegment(seg.startMs) },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Text(
                                                text = RecordingEntry.formatDuration(seg.startMs),
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                color = if (isCurrent) MaterialTheme.colorScheme.onSecondaryContainer else coral,
                                                modifier = Modifier
                                                    .width(52.dp)
                                                    .padding(top = 2.dp),
                                            )
                                            Text(
                                                text = seg.text,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = if (isCurrent) {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (entry.transcript.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                            ) {
                                Text(
                                    text = entry.transcript,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(18.dp),
                                )
                            }
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "No transcript yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    FilledTonalButton(
                                        onClick = { vm.retranscribeSelected() },
                                        enabled = !state.isBusyWithAi,
                                    ) {
                                        Text("Transcribe")
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 12.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            ) {
                                SummaryStyle.entries.forEach { st ->
                                    FilterChip(
                                        selected = selectedSummaryStyle == st,
                                        onClick = { selectedSummaryStyle = st },
                                        label = { Text(summaryStyleLabel(st)) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            FilledTonalButton(
                                onClick = { vm.summarizeSelected(selectedSummaryStyle) },
                                enabled = !state.isBusyWithAi && entry.transcript.isNotBlank(),
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    when {
                                        state.isSummarizing -> "Summarizing…"
                                        entry.summary.isNotBlank() -> "Regenerate summary"
                                        else -> "Summarize"
                                    },
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(18.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "Summary",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (entry.summary.isNotBlank()) {
                                            IconButton(
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    cm.setPrimaryClip(ClipData.newPlainText("Summary", entry.summary))
                                                    Toast.makeText(context, "Summary copied", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier.size(32.dp),
                                            ) {
                                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy summary", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = entry.summary.ifBlank { "Generate a concise summary of this recording." },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (entry.summary.isBlank()) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Persistent Playback Dock
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { vm.cycleSpeed() }) {
                        Text(
                            "${pb.speed}x",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                    IconButton(onClick = { vm.skipBy(-5_000L) }) {
                        Icon(Icons.Outlined.Replay5, contentDescription = "Back 5 seconds", modifier = Modifier.size(26.dp))
                    }
                    Surface(
                        shape = CircleShape,
                        color = coral,
                        modifier = Modifier
                            .size(58.dp)
                            .clickable { vm.togglePlayPause() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (pb.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = if (pb.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    IconButton(onClick = { vm.skipBy(10_000L) }) {
                        Icon(Icons.Outlined.Forward10, contentDescription = "Forward 10 seconds", modifier = Modifier.size(26.dp))
                    }
                    IconButton(
                        onClick = {
                            val txt = entry.transcript.ifBlank { entry.summary }
                            if (txt.isNotBlank()) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Transcript", txt))
                                Toast.makeText(context, "Transcript copied", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy transcript", modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.6f),
        )
    }
}

private fun summaryStyleLabel(style: SummaryStyle): String = when (style) {
    SummaryStyle.THREE_BULLETS -> "Key points"
    SummaryStyle.ACTION_ITEMS -> "Action items"
    SummaryStyle.PARAGRAPH -> "Paragraph"
    SummaryStyle.ONE_BULLET -> "One-liner"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "%.2f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000L -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}

private fun shareText(context: Context, title: String, content: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, content)
    }
    context.startActivity(Intent.createChooser(intent, "Share recording notes"))
}

private fun shareAudioFile(context: Context, entry: RecordingEntry) {
    val file = File(entry.audioPath)
    if (!file.isFile) return
    val mime = when (file.extension.lowercase()) {
        "ogg", "opus" -> "audio/ogg"
        "m4a", "mp4", "aac" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        else -> "audio/wav"
    }
    val uri = FileProvider.getUriForFile(context, "com.localcore.recorder.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share audio recording"))
}
