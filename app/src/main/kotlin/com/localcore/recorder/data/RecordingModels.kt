package com.localcore.recorder.data

import android.content.Context
import com.localcore.sdk.TranscriptionSegment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RecordingEntry(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val durationMs: Long,
    val audioPath: String,
    val waveformPeaks: List<Float> = emptyList(),
    val transcript: String = "",
    val segments: List<TranscriptionSegment> = emptyList(),
    val summary: String = "",
    val summaryStyle: String = "",
    val isStarred: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("createdAtMs", createdAtMs)
        .put("durationMs", durationMs)
        .put("audioPath", audioPath)
        .put("waveformPeaks", JSONArray().apply { waveformPeaks.forEach { put(it.toDouble()) } })
        .put("transcript", transcript)
        .put("segments", JSONArray().apply { segments.forEach { put(it.toJson()) } })
        .put("summary", summary)
        .put("summaryStyle", summaryStyle)
        .put("isStarred", isStarred)

    fun toExportMarkdown(): String = buildString {
        appendLine("# $title")
        val dateStr = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US).format(Date(createdAtMs))
        appendLine("_${dateStr} • ${formatDuration(durationMs)}_")
        if (summary.isNotBlank()) {
            appendLine()
            appendLine("## Summary")
            appendLine(summary.trim())
        }
        if (segments.isNotEmpty()) {
            appendLine()
            appendLine("## Transcript")
            segments.forEach { seg ->
                appendLine("- **[${formatDuration(seg.startMs)}]** ${seg.text}")
            }
        } else if (transcript.isNotBlank()) {
            appendLine()
            appendLine("## Transcript")
            appendLine(transcript.trim())
        }
    }.trimEnd()

    companion object {
        fun fromJson(o: JSONObject): RecordingEntry {
            val peaksArr = o.optJSONArray("waveformPeaks") ?: JSONArray()
            val peaks = buildList {
                for (i in 0 until peaksArr.length()) add(peaksArr.optDouble(i, 0.0).toFloat())
            }
            val segArr = o.optJSONArray("segments") ?: JSONArray()
            val segs = buildList {
                for (i in 0 until segArr.length()) {
                    val s = segArr.getJSONObject(i)
                    add(
                        TranscriptionSegment(
                            startMs = s.optLong("startMs", 0L),
                            endMs = s.optLong("endMs", 0L),
                            text = s.optString("text", ""),
                        ),
                    )
                }
            }
            return RecordingEntry(
                id = o.optString("id"),
                title = o.optString("title", "Recording"),
                createdAtMs = o.optLong("createdAtMs", 0L),
                durationMs = o.optLong("durationMs", 0L),
                audioPath = o.optString("audioPath"),
                waveformPeaks = peaks,
                transcript = o.optString("transcript", ""),
                segments = segs,
                summary = o.optString("summary", ""),
                summaryStyle = o.optString("summaryStyle", ""),
                isStarred = o.optBoolean("isStarred", false),
            )
        }

        fun formatDuration(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val hrs = totalSec / 3600L
            val mins = (totalSec % 3600L) / 60L
            val secs = totalSec % 60L
            return if (hrs > 0) "%d:%02d:%02d".format(hrs, mins, secs) else "%02d:%02d".format(mins, secs)
        }
    }
}

object RecordingSearch {
    fun filter(entries: List<RecordingEntry>, query: String): List<RecordingEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return entries
        return entries.filter { e ->
            e.title.lowercase().contains(q) ||
                e.transcript.lowercase().contains(q) ||
                e.summary.lowercase().contains(q) ||
                e.segments.any { it.text.lowercase().contains(q) }
        }
    }

    fun downsamplePeaks(raw: List<Float>, targetBars: Int = 120): List<Float> {
        if (raw.isEmpty()) return List(targetBars) { 0.08f }
        if (raw.size <= targetBars) return raw
        val bucketSize = raw.size.toDouble() / targetBars.toDouble()
        return List(targetBars) { i ->
            val start = (i * bucketSize).toInt().coerceIn(0, raw.lastIndex)
            val end = (((i + 1) * bucketSize).toInt()).coerceIn(start + 1, raw.size)
            var peak = 0f
            for (j in start until end) {
                if (raw[j] > peak) peak = raw[j]
            }
            peak.coerceIn(0.04f, 1f)
        }
    }
}

object RecordingRepository {
    fun recordingsDir(context: Context): File =
        File(context.applicationContext.filesDir, "recordings").apply { mkdirs() }

    private fun indexFile(context: Context): File = File(recordingsDir(context), "index.json")

    @Synchronized
    fun loadAll(context: Context): List<RecordingEntry> {
        val f = indexFile(context)
        if (!f.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val entry = RecordingEntry.fromJson(arr.getJSONObject(i))
                    if (File(entry.audioPath).exists()) add(entry)
                }
            }.sortedByDescending { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun upsert(context: Context, entry: RecordingEntry): List<RecordingEntry> {
        val current = loadAll(context).filterNot { it.id == entry.id }
        val updated = (listOf(entry) + current).sortedByDescending { it.createdAtMs }
        saveAll(context, updated)
        return updated
    }

    @Synchronized
    fun delete(context: Context, id: String): List<RecordingEntry> {
        val all = loadAll(context)
        all.firstOrNull { it.id == id }?.let { runCatching { File(it.audioPath).delete() } }
        val remaining = all.filterNot { it.id == id }
        saveAll(context, remaining)
        return remaining
    }

    private fun saveAll(context: Context, entries: List<RecordingEntry>) {
        val arr = JSONArray().apply { entries.forEach { put(it.toJson()) } }
        val target = indexFile(context)
        val tmp = File(target.parentFile, "index.json.tmp")
        tmp.writeText(arr.toString(2))
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }
}
