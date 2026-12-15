package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.AudioMeterState
import com.example.core.model.TrackedSubject
import com.example.ui.theme.CineAmber
import com.example.ui.theme.CineBorder
import com.example.ui.theme.CineCrimson
import com.example.ui.theme.CineCyan
import com.example.ui.theme.CineEmerald
import com.example.ui.theme.CineObsidian
import com.example.ui.theme.CineSilver
import com.example.ui.theme.CineSlate
import com.example.ui.theme.CineSurface
import com.example.ui.theme.CineSurfaceElevated
import com.example.ui.theme.CineWhite

@Composable
fun CineChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    accentColor: Color = CineAmber,
    testTag: String,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> CineSurface.copy(alpha = 0.4f)
        selected -> accentColor.copy(alpha = 0.2f)
        else -> CineSurfaceElevated.copy(alpha = 0.85f)
    }
    val border = when {
        !enabled -> CineBorder.copy(alpha = 0.3f)
        selected -> accentColor
        else -> CineBorder
    }
    val textColor = when {
        !enabled -> CineSlate.copy(alpha = 0.45f)
        selected -> accentColor
        else -> CineWhite
    }

    Box(
        modifier = Modifier
            .testTag(testTag)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ProSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    accentColor: Color = CineAmber,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) CineSilver else CineSlate.copy(alpha = 0.5f)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) accentColor else CineSlate.copy(alpha = 0.5f)
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = if (enabled) accentColor else CineSlate,
                activeTrackColor = if (enabled) accentColor else CineSlate.copy(alpha = 0.3f),
                inactiveTrackColor = CineBorder
            )
        )
    }
}

@Composable
fun AudioLevelMeterBar(
    meter: AudioMeterState,
    modifier: Modifier = Modifier
) {
    val normRms = ((meter.rmsDb + 60f) / 60f).coerceIn(0f, 1f)
    val normPeak = ((meter.peakDb + 60f) / 60f).coerceIn(0f, 1f)
    val animatedLevel by animateFloatAsState(targetValue = normRms, label = "audio_level")

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CineObsidian.copy(alpha = 0.72f))
            .border(1.dp, CineBorder.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "AUD",
            style = MaterialTheme.typography.labelSmall,
            color = if (meter.isClipping) CineCrimson else CineSilver
        )
        Spacer(Modifier.width(6.dp))
        Canvas(
            modifier = Modifier
                .width(56.dp)
                .height(8.dp)
        ) {
            drawRoundRect(
                color = CineSurfaceElevated,
                cornerRadius = CornerRadius(4f, 4f)
            )
            val fillW = size.width * animatedLevel
            val barColor = when {
                meter.isClipping || normPeak > 0.92f -> CineCrimson
                normPeak > 0.72f -> CineAmber
                else -> CineEmerald
            }
            drawRoundRect(
                color = barColor,
                size = Size(fillW, size.height),
                cornerRadius = CornerRadius(4f, 4f)
            )
            // Peak marker
            val peakX = (size.width * normPeak).coerceIn(2f, size.width - 2f)
            drawLine(
                color = CineWhite,
                start = Offset(peakX, 0f),
                end = Offset(peakX, size.height),
                strokeWidth = 2f
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = "${meter.peakDb.toInt()}dB",
            style = MaterialTheme.typography.labelSmall,
            color = if (meter.isClipping) CineCrimson else CineSlate
        )
    }
}

@Composable
fun LiveHistogramOverlay(
    bins: FloatArray,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CineObsidian.copy(alpha = 0.65f))
            .border(1.dp, CineBorder.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(6.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (bins.isEmpty()) return@Canvas
            val barW = size.width / bins.size
            val path = Path()
            path.moveTo(0f, size.height)
            bins.forEachIndexed { index, v ->
                val x = index * barW + barW * 0.5f
                val y = size.height * (1f - v.coerceIn(0f, 1f))
                path.lineTo(x, y)
            }
            path.lineTo(size.width, size.height)
            path.close()
            drawPath(path = path, color = CineWhite.copy(alpha = 0.25f))
            drawPath(path = path, color = CineWhite.copy(alpha = 0.75f), style = Stroke(width = 1.5f))
        }
    }
}

@Composable
fun ViewfinderOverlayCanvas(
    showGrid: Boolean,
    tapFocusPoint: Pair<Float, Float>?,
    trackedSubjects: List<TrackedSubject>,
    portraitEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (showGrid) {
            val lineColor = CineWhite.copy(alpha = 0.16f)
            val w1 = size.width / 3f
            val w2 = w1 * 2f
            val h1 = size.height / 3f
            val h2 = h1 * 2f
            drawLine(lineColor, Offset(w1, 0f), Offset(w1, size.height), strokeWidth = 1.2f)
            drawLine(lineColor, Offset(w2, 0f), Offset(w2, size.height), strokeWidth = 1.2f)
            drawLine(lineColor, Offset(0f, h1), Offset(size.width, h1), strokeWidth = 1.2f)
            drawLine(lineColor, Offset(0f, h2), Offset(size.width, h2), strokeWidth = 1.2f)
        }

        if (portraitEnabled) {
            trackedSubjects.forEach { subject ->
                val b = subject.normalizedBounds
                val left = b.left * size.width
                val top = b.top * size.height
                val w = (b.right - b.left) * size.width
                val h = (b.bottom - b.top) * size.height
                val boxColor = if (subject.isLocked) CineAmber else CineCyan.copy(alpha = 0.85f)
                drawRoundRect(
                    color = boxColor,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(12f, 12f),
                    style = Stroke(width = if (subject.isLocked) 3.5f else 2f)
                )
            }
        }

        tapFocusPoint?.let { (nx, ny) ->
            val cx = nx * size.width
            val cy = ny * size.height
            val half = 34.dp.toPx()
            drawRect(
                color = CineAmber,
                topLeft = Offset(cx - half, cy - half),
                size = Size(half * 2, half * 2),
                style = Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                color = CineAmber,
                radius = 4.dp.toPx(),
                center = Offset(cx, cy)
            )
        }
    }
}

@Composable
fun CinemaRecordButton(
    isVideoMode: Boolean,
    isRecording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val outerColor = if (isVideoMode) CineWhite else CineSilver
    val innerColor = when {
        !enabled -> CineSlate
        isVideoMode -> CineCrimson
        else -> CineWhite
    }
    val innerSize by animateFloatAsState(
        targetValue = if (isRecording) 26f else 52f,
        label = "rec_morph"
    )
    val innerCorner by animateFloatAsState(
        targetValue = if (isRecording) 8f else 26f,
        label = "rec_corner"
    )

    Box(
        modifier = Modifier
            .testTag("shutter_record_button")
            .size(74.dp)
            .clip(CircleShape)
            .border(3.dp, outerColor, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize.dp)
                .clip(RoundedCornerShape(innerCorner.dp))
                .background(innerColor)
        )
    }
}

fun formatTimecodeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    val cs = (ms % 1000L) / 10L
    return String.format("%02d:%02d:%02d.%02d", h, m, s, cs)
}

fun formatShutterSpeed(ns: Long): String {
    if (ns <= 0L) return "AUTO"
    val denom = (1_000_000_000.0 / ns).toInt().coerceAtLeast(1)
    return if (denom >= 2) "1/${denom}" else "${(ns / 1_000_000_000.0).toInt()}s"
}
