package com.localcore.recorder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val PixelCoral = Color(0xFFF28B82)
val PixelRed = Color(0xFFEA4335)
val PixelBlue = Color(0xFFA8C7FA)
val PixelBarMuted = Color(0xFF3C4043)

/**
 * Pixel-Recorder-style symmetrical vertical pill waveform (live recording).
 */
@Composable
fun LiveWaveformCanvas(
    amplitudes: List<Float>,
    isPaused: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h / 2f

        // Subtle horizontal centerline
        drawLine(
            color = PixelBarMuted.copy(alpha = 0.6f),
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 1.5f,
        )

        val maxBars = 64
        val step = w / maxBars
        val barWidth = (step * 0.52f).coerceAtLeast(3f)
        val visible = amplitudes.takeLast(maxBars)
        val startOffset = maxBars - visible.size

        visible.forEachIndexed { idx, amp ->
            val x = (startOffset + idx) * step + (step - barWidth) / 2f
            val barH = (amp.coerceIn(0.05f, 1f) * (h * 0.84f)).coerceAtLeast(8f)
            val color = if (isPaused) PixelBarMuted else PixelCoral
            drawRoundRect(
                color = color,
                topLeft = Offset(x, midY - barH / 2f),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

/**
 * Interactive Pixel-Recorder-style playback scrubbing waveform.
 * Tap or drag horizontally anywhere along the waveform to seek.
 */
@Composable
fun InteractiveWaveformScrubber(
    peaks: List<Float>,
    progress: Float,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 156.dp,
) {
    val bars = if (peaks.isEmpty()) List(80) { 0.12f } else peaks
    val clampedProgress = progress.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(bars.size) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            }
            .pointerInput(bars.size) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val midY = h / 2f
        val count = bars.size.coerceAtLeast(1)
        val step = w / count
        val barW = (step * 0.55f).coerceAtLeast(2.5f)
        val playheadX = w * clampedProgress

        bars.forEachIndexed { i, amp ->
            val x = i * step + (step - barW) / 2f
            val barH = (amp.coerceIn(0.06f, 1f) * (h * 0.82f)).coerceAtLeast(6f)
            val isPlayed = x <= playheadX
            drawRoundRect(
                color = if (isPlayed) PixelCoral else PixelBarMuted,
                topLeft = Offset(x, midY - barH / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }

        // Crisp vertical playhead needle
        drawLine(
            color = PixelBlue,
            start = Offset(playheadX, 6f),
            end = Offset(playheadX, h - 6f),
            strokeWidth = 3.5f,
        )
        drawCircle(
            color = PixelBlue,
            radius = 7f,
            center = Offset(playheadX, 10f),
        )
    }
}

/**
 * Compact waveform silhouette shown inside each recording card on the Home screen.
 */
@Composable
fun MiniWaveformPreview(
    peaks: List<Float>,
    modifier: Modifier = Modifier,
) {
    val bars = if (peaks.isEmpty()) List(36) { 0.15f } else peaks.filterIndexed { i, _ -> i % ((peaks.size / 36).coerceAtLeast(1)) == 0 }.take(36)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h / 2f
        val count = bars.size.coerceAtLeast(1)
        val step = w / count
        val barW = (step * 0.55f).coerceAtLeast(2f)
        bars.forEachIndexed { i, amp ->
            val x = i * step + (step - barW) / 2f
            val barH = (amp.coerceIn(0.08f, 1f) * (h * 0.9f)).coerceAtLeast(3f)
            drawRoundRect(
                color = PixelCoral.copy(alpha = 0.65f),
                topLeft = Offset(x, midY - barH / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}
