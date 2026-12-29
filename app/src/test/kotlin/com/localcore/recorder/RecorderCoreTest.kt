package com.localcore.recorder

import com.localcore.recorder.data.RecordingEntry
import com.localcore.recorder.data.RecordingSearch
import com.localcore.recorder.recording.WavWriter
import com.localcore.sdk.TranscriptionSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RecorderCoreTest {
    @Test
    fun searchesAcrossTitlesTranscriptsAndSummaries() {
        val e1 = RecordingEntry(
            id = "1",
            title = "Standup Notes",
            createdAtMs = 1000L,
            durationMs = 45_000L,
            audioPath = "/tmp/1.wav",
            transcript = "We shipped LocalCore with KleidiAI SME acceleration.",
            segments = listOf(TranscriptionSegment(0L, 4000L, "We shipped LocalCore with KleidiAI SME acceleration.")),
            summary = "- KleidiAI boosted decode to 20 tok/s",
        )
        val e2 = RecordingEntry(
            id = "2",
            title = "Grocery List",
            createdAtMs = 2000L,
            durationMs = 12_000L,
            audioPath = "/tmp/2.wav",
            transcript = "Apples, coffee beans, oat milk.",
        )

        assertEquals(2, RecordingSearch.filter(listOf(e1, e2), "").size)
        assertEquals(listOf("1"), RecordingSearch.filter(listOf(e1, e2), "kleidiai").map { it.id })
        assertEquals(listOf("2"), RecordingSearch.filter(listOf(e1, e2), "coffee").map { it.id })
        assertEquals("00:45", RecordingEntry.formatDuration(45_000L))
        assertEquals("1:01:05", RecordingEntry.formatDuration(3_665_000L))
    }

    @Test
    fun downsamplesWaveformPeaksCleanly() {
        val raw = List(360) { i -> (i % 100) / 100f }
        val down = RecordingSearch.downsamplePeaks(raw, targetBars = 120)
        assertEquals(120, down.size)
        assertTrue(down.all { it in 0.04f..1.0f })
    }

    @Test
    fun wavWriterProducesValidRiffHeaderAndDuration() {
        val tmp = File.createTempFile("localrec_test", ".wav")
        try {
            val writer = WavWriter(tmp, sampleRate = 16_000)
            writer.writePcm16(ShortArray(16_000) { 1000 }, 16_000)
            val durMs = writer.finish()
            assertEquals(1000L, durMs)
            val bytes = tmp.readBytes()
            assertEquals(44 + 32_000, bytes.size)
            assertEquals("RIFF", String(bytes, 0, 4))
            assertEquals("WAVE", String(bytes, 8, 4))
        } finally {
            tmp.delete()
        }
    }
}
