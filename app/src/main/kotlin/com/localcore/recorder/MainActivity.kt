package com.localcore.recorder

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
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
import com.localcore.recorder.ui.MiniWaveformPreview
import com.localcore.recorder.ui.PixelBlue
import com.localcore.recorder.ui.PixelCoral
import com.localcore.recorder.ui.PixelRed
import com.localcore.recorder.ui.RecorderUiState
import com.localcore.recorder.ui.RecorderViewModel
import com.localcore.sdk.Capability
import com.localcore.sdk.FeatureStatus
import com.localcore.sdk.LocalCoreClient
import com.localcore.sdk.SummaryStyle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PixelBg = Color(0xFF121316)
private val PixelSurface = Color(0xFF1E2025)
private val PixelSurfaceAlt = Color(0xFF282B32)
private val PixelBorder = Color(0xFF333740)
private val PixelText = Color(0xFFE8EAED)
private val PixelMuted = Color(0xFF9AA0A6)
private val PixelGreen = Color(0xFF81C995)

private val PixelRecorderColors = darkColorScheme(
    primary = PixelCoral,
    secondary = PixelBlue,
    background = PixelBg,
    surface = PixelSurface,
    onPrimary = Color(0xFF280B09),
    onBackground = PixelText,
    onSurface = PixelText,
)

class MainActivity : ComponentActivity() {
    private val viewModel: RecorderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = PixelRecorderColors) {
                val state by viewModel.state.collectAsStateWithLifecycle()
                LocalRecorderApp(state = state, vm = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshLocalCoreStatus()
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
// 1. HOME SCREEN — Pixel Recorder Library + Search + Centered Red Record Button
// -----------------------------------------------------------------------------
@Composable
private fun RecordingsHomeScreen(
    state: RecorderUiState,
    vm: RecorderViewModel,
    onStartRecord: () -> Unit,
) {
    val context = LocalContext.current
    Scaffold(
        containerColor = PixelBg,
    ) { padding ->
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
                        color = PixelSurfaceAlt,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = null, tint = PixelMuted)
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = { vm.updateSearch(it) },
                                placeholder = { Text("Search recordings & transcripts", color = PixelMuted, fontSize = 14.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedTextColor = PixelText,
                                    unfocusedTextColor = PixelText,
                                ),
                            )
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { vm.updateSearch("") }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear", tint = PixelMuted)
                                }
                            }
                        }
                    }
                }

                // LocalCore Offline AI Status Banner
                item {
                    LocalCoreStatusPill(
                        speechStatus = state.speechStatus,
                        textStatus = state.textStatus,
                        onOpenSetup = { cap ->
                            runCatching { context.startActivity(LocalCoreClient.createSetupIntent(cap)) }
                                .onFailure {
                                    Toast.makeText(context, "Install LocalCore first to enable offline AI", Toast.LENGTH_LONG).show()
                                }
                        },
                    )
                }

                // Section Title
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "Recorder",
                            color = PixelText,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${state.recordings.size} saved • Offline",
                            color = PixelMuted,
                            fontSize = 12.sp,
                        )
                    }
                }

                val list = state.filteredRecordings
                if (list.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 64.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Outlined.GraphicEq,
                                    contentDescription = null,
                                    tint = PixelCoral.copy(alpha = 0.55f),
                                    modifier = Modifier.size(56.dp),
                                )
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = if (state.searchQuery.isNotBlank()) "No matching recordings" else "Tap the red button to record",
                                    color = PixelText,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "100% offline • Zero network permission • Powered by LocalCore",
                                    color = PixelMuted,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                } else {
                    items(list, key = { it.id }) { entry ->
                        RecordingListCard(
                            entry = entry,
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
                    color = PixelRed,
                    shadowElevation = 8.dp,
                    border = BorderStroke(4.dp, PixelCoral.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .size(74.dp)
                        .clickable { onStartRecord() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Mic,
                            contentDescription = "Start Recording",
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
private fun LocalCoreStatusPill(
    speechStatus: FeatureStatus,
    textStatus: FeatureStatus,
    onOpenSetup: (Capability) -> Unit,
) {
    val speechReady = speechStatus == FeatureStatus.AVAILABLE
    val textReady = textStatus == FeatureStatus.AVAILABLE
    val allReady = speechReady && textReady

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = PixelSurface,
        border = BorderStroke(1.dp, if (allReady) PixelGreen.copy(alpha = 0.35f) else PixelBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (allReady) PixelGreen else PixelCoral),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (allReady) "LocalCore Offline AI Ready" else "LocalCore Setup Needed",
                    color = PixelText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "Speech: ${speechStatus.name} • Summary LLM: ${textStatus.name}",
                    color = PixelMuted,
                    fontSize = 11.sp,
                )
            }
            if (!speechReady) {
                TextButton(onClick = { onOpenSetup(Capability.SPEECH) }) {
                    Text("Setup Speech", color = PixelBlue, fontSize = 12.sp)
                }
            } else if (!textReady) {
                TextButton(onClick = { onOpenSetup(Capability.TEXT) }) {
                    Text("Setup LLM", color = PixelBlue, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun RecordingListCard(
    entry: RecordingEntry,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
) {
    val dateStr = remember(entry.createdAtMs) {
        SimpleDateFormat("MMM d • HH:mm", Locale.US).format(Date(entry.createdAtMs))
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = PixelSurface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        color = PixelText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "$dateStr  •  ${RecordingEntry.formatDuration(entry.durationMs)}",
                        color = PixelMuted,
                        fontSize = 12.sp,
                    )
                }
                IconButton(onClick = onToggleStar, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (entry.isStarred) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                        contentDescription = "Star",
                        tint = if (entry.isStarred) PixelCoral else PixelMuted,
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
                    color = PixelMuted,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 18.sp,
                )
            }

            if (entry.transcript.isNotBlank() || entry.summary.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (entry.transcript.isNotBlank()) {
                        SmallTag("Transcript", PixelBlue)
                    }
                    if (entry.summary.isNotBlank()) {
                        SmallTag("AI Summary", PixelGreen)
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 2. LIVE RECORDING SCREEN — Pixel Recorder Audio | Transcript + Scrolling Bars
// -----------------------------------------------------------------------------
@Composable
private fun LiveRecordingScreen(state: RecorderUiState, vm: RecorderViewModel) {
    var activeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Audio, 1 = Transcript
    val live = state.live

    Scaffold(containerColor = PixelBg) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Pixel Recorder Top Segmented Toggle: Audio | Transcript
            SegmentedPillBar(
                tabs = listOf("Audio", "Transcript"),
                selectedIndex = activeTab,
                onSelect = { activeTab = it },
            )

            Spacer(Modifier.height(24.dp))

            // Big crisp Pixel Recorder timer
            val mins = (live.elapsedMs / 1000L) / 60L
            val secs = (live.elapsedMs / 1000L) % 60L
            val tenths = (live.elapsedMs % 1000L) / 100L
            Text(
                text = "%02d:%02d.%d".format(mins, secs, tenths),
                color = PixelText,
                fontSize = 44.sp,
                fontWeight = FontWeight.Light,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = live.statusNote.ifBlank { if (live.isPaused) "Paused" else "Recording offline" },
                color = if (live.isPaused) PixelMuted else PixelCoral,
                fontSize = 13.sp,
            )

            Spacer(Modifier.height(24.dp))

            // Main Stage: Live Coral Waveform OR Live Streaming Transcript
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                if (live.isFinalizing) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = PixelCoral)
                        Spacer(Modifier.height(14.dp))
                        Text("Finalizing offline transcript…", color = PixelText, fontSize = 14.sp)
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
                        color = PixelSurface,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(18.dp),
                        ) {
                            Text(
                                text = live.liveTranscript.ifBlank { "Speak clearly—live offline transcript appears here via LocalCore…" },
                                color = if (live.liveTranscript.isBlank()) PixelMuted else PixelText,
                                fontSize = 17.sp,
                                lineHeight = 26.sp,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // Pixel Recorder Bottom Transport Dock: Cancel • Pause/Resume • Save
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
                    border = BorderStroke(1.dp, PixelBorder),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, null, tint = PixelMuted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete", color = PixelMuted, fontSize = 14.sp)
                }

                // Pause / Resume center pill
                Surface(
                    shape = CircleShape,
                    color = if (live.isPaused) PixelRed else PixelSurfaceAlt,
                    border = BorderStroke(2.dp, PixelCoral),
                    modifier = Modifier
                        .size(72.dp)
                        .clickable(enabled = !live.isFinalizing) { vm.togglePauseRecording() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (live.isPaused) Icons.Outlined.Mic else Icons.Outlined.Pause,
                            contentDescription = if (live.isPaused) "Resume" else "Pause",
                            tint = if (live.isPaused) Color.White else PixelCoral,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }

                Button(
                    onClick = { vm.saveRecording() },
                    enabled = !live.isFinalizing,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PixelBlue, contentColor = Color(0xFF062E6F)),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Outlined.Check, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 3. DETAIL & PLAYBACK SCREEN — Audio Scrubber | Synced Transcript | AI Summary
// -----------------------------------------------------------------------------
@Composable
private fun RecordingDetailScreen(
    entry: RecordingEntry,
    state: RecorderUiState,
    vm: RecorderViewModel,
) {
    val context = LocalContext.current
    var detailTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Audio, 1 = Transcript, 2 = Summary
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember(entry.id, entry.title) { mutableStateOf(entry.title) }
    var showShareDialog by remember { mutableStateOf(false) }
    var selectedSummaryStyle by remember { mutableStateOf(SummaryStyle.THREE_BULLETS) }

    val pb = state.playback
    val durationMs = pb.durationMs.coerceAtLeast(entry.durationMs).coerceAtLeast(1L)
    val progress = (pb.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = PixelSurface,
            title = { Text("Rename Recording", color = PixelText) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PixelBlue,
                        unfocusedBorderColor = PixelBorder,
                        focusedTextColor = PixelText,
                        unfocusedTextColor = PixelText,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameRecording(entry.id, renameDraft)
                    showRenameDialog = false
                }) {
                    Text("Save", color = PixelBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel", color = PixelMuted)
                }
            },
        )
    }

    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            containerColor = PixelSurface,
            title = { Text("Export / Share", color = PixelText) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            showShareDialog = false
                            shareText(context, entry.title, entry.toExportMarkdown())
                        },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, PixelBorder),
                    ) {
                        Text("Share Summary & Transcript (Markdown)", color = PixelText)
                    }
                    OutlinedButton(
                        onClick = {
                            showShareDialog = false
                            shareAudioFile(context, entry)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, PixelBorder),
                    ) {
                        Text("Share Audio File (.wav)", color = PixelText)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareDialog = false }) {
                    Text("Close", color = PixelMuted)
                }
            },
        )
    }

    Scaffold(containerColor = PixelBg) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Top App Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                IconButton(onClick = { vm.closeDetail() }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = PixelText)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showRenameDialog = true },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = entry.title,
                            color = PixelText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Outlined.Edit, contentDescription = "Rename", tint = PixelMuted, modifier = Modifier.size(14.dp))
                    }
                    Text(
                        text = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date(entry.createdAtMs)),
                        color = PixelMuted,
                        fontSize = 12.sp,
                    )
                }
                if (entry.transcript.isNotBlank()) {
                    IconButton(
                        onClick = { vm.generateSmartTitle() },
                        enabled = !state.isSummarizing,
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = "Auto-title", tint = PixelBlue)
                    }
                }
                IconButton(onClick = { showShareDialog = true }) {
                    Icon(Icons.Outlined.Share, contentDescription = "Share", tint = PixelText)
                }
                IconButton(onClick = { vm.deleteRecording(entry.id) }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = PixelCoral)
                }
            }

            // Segmented Pill Tabs: Audio | Transcript | Summary
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                SegmentedPillBar(
                    tabs = listOf("Audio", "Transcript", "Summary"),
                    selectedIndex = detailTab,
                    onSelect = { detailTab = it },
                )
            }

            if (state.aiStatusMessage.isNotBlank()) {
                Text(
                    text = state.aiStatusMessage,
                    color = PixelBlue,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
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
                        // AUDIO SCRUBBER VIEW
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
                                    color = PixelBlue,
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(
                                    RecordingEntry.formatDuration(durationMs),
                                    color = PixelMuted,
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                            if (entry.summary.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = PixelSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { detailTab = 2 },
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text("AI SUMMARY", color = PixelGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                        Spacer(Modifier.height(4.dp))
                                        Text(entry.summary, color = PixelText, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        // SYNCED TRANSCRIPT VIEW (Tap any segment to seek playback!)
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                Text(
                                    text = if (entry.segments.isNotEmpty()) "Tap any line to jump audio" else "Offline Transcript",
                                    color = PixelMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(
                                    onClick = { vm.retranscribeSelected() },
                                    enabled = !state.isRetranscribing,
                                    border = BorderStroke(1.dp, PixelBorder),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Icon(Icons.Outlined.Refresh, null, tint = PixelBlue, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (state.isRetranscribing) "Transcribing…" else "Re-transcribe", color = PixelBlue, fontSize = 12.sp)
                                }
                            }

                            if (entry.segments.isNotEmpty()) {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(bottom = 16.dp),
                                ) {
                                    items(entry.segments) { seg ->
                                        val isCurrent = pb.positionMs in seg.startMs..seg.endMs.coerceAtLeast(seg.startMs + 500L)
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (isCurrent) PixelBlue.copy(alpha = 0.16f) else PixelSurface,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { vm.seekAndPlaySegment(seg.startMs) },
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.Top,
                                            ) {
                                                Text(
                                                    text = RecordingEntry.formatDuration(seg.startMs),
                                                    color = if (isCurrent) PixelBlue else PixelCoral,
                                                    fontSize = 12.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.width(52.dp),
                                                )
                                                Text(
                                                    text = seg.text,
                                                    color = PixelText,
                                                    fontSize = 15.sp,
                                                    lineHeight = 22.sp,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (entry.transcript.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = PixelSurface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = entry.transcript,
                                        color = PixelText,
                                        fontSize = 15.sp,
                                        lineHeight = 23.sp,
                                        modifier = Modifier
                                            .verticalScroll(rememberScrollState())
                                            .padding(16.dp),
                                    )
                                }
                            } else {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("No transcript yet", color = PixelMuted, fontSize = 15.sp)
                                        Spacer(Modifier.height(10.dp))
                                        Button(
                                            onClick = { vm.retranscribeSelected() },
                                            enabled = !state.isRetranscribing,
                                            colors = ButtonDefaults.buttonColors(containerColor = PixelBlue, contentColor = Color(0xFF062E6F)),
                                        ) {
                                            Text("Transcribe Offline with LocalCore")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        // PIXEL AI SUMMARY VIEW
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 8.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            ) {
                                SummaryStyle.entries.forEach { st ->
                                    FilterChip(
                                        selected = selectedSummaryStyle == st,
                                        onClick = { selectedSummaryStyle = st },
                                        label = { Text(st.wireName.replace('_', ' '), fontSize = 12.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = PixelBlue.copy(alpha = 0.2f),
                                            selectedLabelColor = PixelBlue,
                                        ),
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { vm.summarizeSelected(selectedSummaryStyle) },
                                enabled = !state.isSummarizing && entry.transcript.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = PixelBlue, contentColor = Color(0xFF062E6F)),
                                shape = RoundedCornerShape(20.dp),
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (state.isSummarizing) "Summarizing…" else "Summarize Offline with LocalCore")
                            }
                            Spacer(Modifier.height(14.dp))
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = PixelSurface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("SUMMARY", color = PixelGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp, modifier = Modifier.weight(1f))
                                        if (entry.summary.isNotBlank()) {
                                            IconButton(
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    cm.setPrimaryClip(ClipData.newPlainText("Summary", entry.summary))
                                                    Toast.makeText(context, "Summary copied", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(Icons.Outlined.ContentCopy, null, tint = PixelMuted, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = entry.summary.ifBlank { "Tap Summarize above to generate key takeaways locally on your Pixel via LocalCore." },
                                        color = if (entry.summary.isBlank()) PixelMuted else PixelText,
                                        fontSize = 15.sp,
                                        lineHeight = 23.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Pixel Recorder Persistent Playback Dock
            HorizontalDivider(color = PixelBorder)
            Surface(color = PixelSurface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { vm.cycleSpeed() }) {
                        Text("${pb.speed}x", color = PixelText, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                    }
                    IconButton(onClick = { vm.skipBy(-5_000L) }) {
                        Icon(Icons.Outlined.Replay5, contentDescription = "-5s", tint = PixelText, modifier = Modifier.size(26.dp))
                    }
                    Surface(
                        shape = CircleShape,
                        color = PixelCoral,
                        modifier = Modifier
                            .size(58.dp)
                            .clickable { vm.togglePlayPause() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (pb.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = if (pb.isPlaying) "Pause" else "Play",
                                tint = Color(0xFF280B09),
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    IconButton(onClick = { vm.skipBy(10_000L) }) {
                        Icon(Icons.Outlined.Forward10, contentDescription = "+10s", tint = PixelText, modifier = Modifier.size(26.dp))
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
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", tint = PixelMuted, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentedPillBar(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = PixelSurfaceAlt,
    ) {
        Row(modifier = Modifier.padding(4.dp)) {
            tabs.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (selected) PixelBlue.copy(alpha = 0.24f) else Color.Transparent,
                    modifier = Modifier.clickable { onSelect(idx) },
                ) {
                    Text(
                        text = label,
                        color = if (selected) PixelBlue else PixelMuted,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallTag(label: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f),
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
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
    val uri = FileProvider.getUriForFile(context, "com.localcore.recorder.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "audio/wav"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share audio recording"))
}
