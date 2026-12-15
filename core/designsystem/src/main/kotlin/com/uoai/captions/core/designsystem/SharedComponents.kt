package com.uoai.captions.core.designsystem

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface as ComposeTypeface
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.uoai.captions.core.caption.CaptionFrameRenderer
import com.uoai.captions.core.model.AppError
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            content = content,
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    dotColor: Color,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.semantics { contentDescription = "Status: $label" },
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun ColorSwatchCircle(
    colorArgb: Long,
    size: Dp = 14.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(colorArgb.toInt()))
            .border(1.dp, StudioColors.TextPrimary.copy(alpha = 0.45f), CircleShape),
    )
}

/**
 * Shared asynchronous image thumbnail loader with a bounded in-memory LRU cache so project
 * cards and preflight previews never decode JPEGs synchronously on the UI thread.
 */
private object ThumbnailBitmapCache {
    val lru = LruCache<String, ImageBitmap>(32)
}

@Composable
fun AsyncThumbnailImage(
    thumbnailPath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fallback: @Composable () -> Unit,
) {
    val bitmap by produceState<ImageBitmap?>(
        initialValue = thumbnailPath?.let { ThumbnailBitmapCache.lru.get(it) },
        key1 = thumbnailPath,
    ) {
        if (thumbnailPath.isNullOrBlank()) {
            value = null
            return@produceState
        }
        ThumbnailBitmapCache.lru.get(thumbnailPath)?.let { cached ->
            value = cached
            return@produceState
        }
        val decoded = withContext(Dispatchers.IO) {
            val file = File(thumbnailPath)
            if (file.exists()) {
                runCatching { BitmapFactory.decodeFile(thumbnailPath)?.asImageBitmap() }.getOrNull()
            } else {
                null
            }
        }
        if (decoded != null) {
            ThumbnailBitmapCache.lru.put(thumbnailPath, decoded)
        }
        value = decoded
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize(),
        )
    } else {
        fallback()
    }
}

@Composable
fun rememberCaptionComposeFontFamily(fontFamily: CaptionFontFamily): FontFamily {
    val context = LocalContext.current
    return remember(fontFamily, context) {
        val native = CaptionFrameRenderer.resolveTypeface(fontFamily, context)
        FontFamily(ComposeTypeface(native))
    }
}

/**
 * Forces dark navigation & status bar icons/scrim inside Material 3 ModalBottomSheet dialog windows
 * so system bars stay cohesive with Studio dark mode across OEM themes.
 */
@Composable
fun EnforceDarkSheetSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            @Suppress("DEPRECATION")
            window.navigationBarColor = StudioColors.Background.toArgb()
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.Transparent.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightNavigationBars = false
            controller.isAppearanceLightStatusBars = false
        }
        onDispose {}
    }
}

/**
 * Custom thin timeline scrubber reading [positionProvider] solely during the Canvas draw phase
 * so 30fps video playback never recomposes the scrubber or its parent containers.
 * Pre-normalizes cue marker spans once when [cues] or [durationMs] change.
 */
@Composable
fun VideoTimelineScrubber(
    positionProvider: () -> Long,
    durationMs: Long,
    cues: List<CaptionCue>,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }

    // Precompute [startFrac, endFrac, isHighlightedFlag] triples off draw frames
    val precomputedSpans = remember(cues, safeDuration) {
        FloatArray(cues.size * 3).also { arr ->
            var idx = 0
            cues.forEach { cue ->
                val s = (cue.startMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                val e = (cue.endMs.toFloat() / safeDuration.toFloat()).coerceIn(s, 1f)
                arr[idx++] = s
                arr[idx++] = e
                arr[idx++] = if (cue.highlightedWordIndices.isNotEmpty()) 1f else 0f
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .semantics {
                contentDescription = "Video timeline scrubber"
                val frac = (positionProvider().toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                progressBarRangeInfo = ProgressBarRangeInfo(frac, 0f..1f)
            }
            .pointerInput(safeDuration) {
                detectTapGestures { offset ->
                    val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeekTo((ratio * safeDuration).toLong())
                }
            }
            .pointerInput(safeDuration) {
                detectHorizontalDragGestures(
                    onDragStart = { isDragging = true },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onSeekTo((ratio * safeDuration).toLong())
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
        ) {
            val horizontalPad = 8.dp.toPx()
            val trackW = (size.width - horizontalPad * 2f).coerceAtLeast(1f)
            val trackH = 4.dp.toPx()
            val minSpanPx = 2.dp.toPx()
            val cy = size.height / 2f
            val top = cy - trackH / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            // Base track
            drawRoundRect(
                color = StudioColors.Border,
                topLeft = Offset(horizontalPad, top),
                size = Size(trackW, trackH),
                cornerRadius = corner,
            )

            // Precomputed cue span markers
            val highlightColor = StudioColors.Amber.copy(alpha = 0.55f)
            val regularColor = StudioColors.TextSecondary.copy(alpha = 0.42f)
            var i = 0
            while (i < precomputedSpans.size) {
                val startFrac = precomputedSpans[i]
                val endFrac = precomputedSpans[i + 1]
                val isHighlighted = precomputedSpans[i + 2] > 0.5f
                val segLeft = horizontalPad + trackW * startFrac
                val segWidth = ((endFrac - startFrac) * trackW).coerceAtLeast(minSpanPx)
                drawRoundRect(
                    color = if (isHighlighted) highlightColor else regularColor,
                    topLeft = Offset(segLeft, top),
                    size = Size(segWidth, trackH),
                    cornerRadius = corner,
                )
                i += 3
            }

            // Active progress bar & thumb read at draw phase
            val fraction = (positionProvider().toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
            val playedW = trackW * fraction
            if (playedW > 0f) {
                drawRoundRect(
                    color = StudioColors.Accent,
                    topLeft = Offset(horizontalPad, top),
                    size = Size(playedW, trackH),
                    cornerRadius = corner,
                )
            }

            val thumbCenter = Offset(horizontalPad + playedW, cy)
            val thumbRadius = if (isDragging) 9.dp.toPx() else 7.dp.toPx()
            drawCircle(
                color = StudioColors.Accent.copy(alpha = 0.28f),
                radius = thumbRadius + 4.dp.toPx(),
                center = thumbCenter,
            )
            drawCircle(
                color = StudioColors.TextPrimary,
                radius = thumbRadius,
                center = thumbCenter,
            )
            drawCircle(
                color = StudioColors.Accent,
                radius = thumbRadius - 2.dp.toPx(),
                center = thumbCenter,
            )
        }
    }
}

@Composable
fun ErrorRecoveryCard(
    error: AppError,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    StudioCard(
        modifier = modifier,
        containerColor = StudioColors.CoralContainer,
        borderColor = StudioColors.Coral.copy(alpha = 0.55f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = "Error",
                tint = StudioColors.Coral,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = error.title,
                style = MaterialTheme.typography.titleMedium,
                color = StudioColors.TextPrimary,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = error.message,
            style = MaterialTheme.typography.bodyMedium,
            color = StudioColors.TextPrimary.copy(alpha = 0.92f),
        )
        error.recoveryHint?.let { hint ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioColors.OnCoralContainer,
            )
        }
        if (onPrimaryAction != null || onSecondaryAction != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onPrimaryAction != null && error.recoveryActionLabel != null) {
                    Button(
                        onClick = onPrimaryAction,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioColors.Coral,
                            contentColor = Color(0xFF1F0607),
                        ),
                    ) {
                        Text(error.recoveryActionLabel!!)
                    }
                }
                if (onSecondaryAction != null && secondaryActionLabel != null) {
                    OutlinedButton(
                        onClick = onSecondaryAction,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(secondaryActionLabel)
                    }
                }
            }
        }
    }
}

object FormatUtils {
    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }
}
