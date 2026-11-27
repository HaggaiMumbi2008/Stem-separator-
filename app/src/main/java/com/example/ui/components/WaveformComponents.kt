package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ConsoleBorder
import com.example.ui.theme.ConsoleSurfaceLowest
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.DrumsAmber
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MelodyViolet
import com.example.ui.theme.TextMuted
import com.example.ui.theme.VocalsCyan
import kotlin.math.max

@Composable
fun InteractiveWaveformTimeline(
    peaks: List<Float>,
    playheadFraction: Float,
    beatPositionsSec: List<Float>,
    durationMs: Long,
    accentColor: Color,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val safePeaks = if (peaks.isEmpty()) List(120) { 0.08f } else peaks
    val durationSec = (durationMs / 1000f).coerceAtLeast(0.1f)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        onSeekFraction((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (size.width > 0) {
                        onSeekFraction((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp)) {
            val w = size.width
            val h = size.height
            val midY = h / 2f

            // Subtle beat-grid tick marks
            if (beatPositionsSec.isNotEmpty() && durationMs > 0L) {
                for (beatSec in beatPositionsSec) {
                    val x = (beatSec / durationSec).coerceIn(0f, 1f) * w
                    drawLine(
                        color = ConsoleBorder.copy(alpha = 0.7f),
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }

            // Center zero-crossing reference line
            drawLine(
                color = ConsoleBorder.copy(alpha = 0.55f),
                start = Offset(0f, midY),
                end = Offset(w, midY),
                strokeWidth = 1f
            )

            val barCount = safePeaks.size
            val slotW = w / barCount.toFloat()
            val barW = max(1.5f, slotW * 0.62f)
            val playX = playheadFraction.coerceIn(0f, 1f) * w

            for (i in 0 until barCount) {
                val amp = safePeaks[i].coerceIn(0.03f, 1f)
                val barH = max(3f, amp * h * 0.88f)
                val x = i * slotW + (slotW - barW) * 0.5f
                val isPlayed = x <= playX
                drawRoundRect(
                    color = if (isPlayed) accentColor else accentColor.copy(alpha = 0.30f),
                    topLeft = Offset(x, midY - barH * 0.5f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(2f, 2f)
                )
            }

            // Bright playhead needle
            drawLine(
                color = Color.White,
                start = Offset(playX, 0f),
                end = Offset(playX, h),
                strokeWidth = 2.dp.toPx()
            )
            drawCircle(
                color = Color.White,
                radius = 4.dp.toPx(),
                center = Offset(playX, 4.dp.toPx())
            )
        }
    }
}

@Composable
fun SegmentedLedMeter(
    level: Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val segments = 14
    val clamped = level.coerceIn(0f, 1f)
    Row(
        modifier = modifier
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(ConsoleSurfaceLowest)
            .padding(horizontal = 3.dp, vertical = 1.5.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until segments) {
            val threshold = (i + 1).toFloat() / segments.toFloat()
            val lit = clamped >= threshold * 0.85f
            val segColor = when {
                !lit -> TextMuted.copy(alpha = 0.18f)
                i >= segments - 2 -> DrumsAmber
                else -> accentColor
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(segColor)
            )
        }
    }
}

@Composable
fun ChromagramVisualizer(
    bins: List<Float>,
    rootNote: String,
    modifier: Modifier = Modifier
) {
    val noteNames = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val safeBins = if (bins.size == 12) bins else List(12) { 0f }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(ConsoleSurfaceLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        val w = size.width
        val h = size.height
        val slot = w / 12f
        val barW = slot * 0.56f

        for (i in 0 until 12) {
            val v = safeBins[i].coerceIn(0.04f, 1f)
            val barH = v * (h - 8.dp.toPx())
            val x = i * slot + (slot - barW) * 0.5f
            val isRoot = noteNames[i] == rootNote
            val brush = if (isRoot) {
                Brush.verticalGradient(listOf(VocalsCyan, EmeraldSuccess))
            } else {
                Brush.verticalGradient(listOf(MelodyViolet, CyanPrimary.copy(alpha = 0.55f)))
            }
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, h - barH),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(6f, 6f)
            )
        }
    }
}

fun formatTimecodeMs(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val totalSec = clamped / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val tenths = (clamped % 1000L) / 100L
    return "%02d:%02d.%d".format(mins, secs, tenths)
}
