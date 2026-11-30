package com.yolibro.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A thin progress bar above the reader's bottom bar: how far through the chapter or
 * book ([fraction]) with a short [label] ("35% · 12 min left"). When [onSeek] is given
 * (while listening), tapping or dragging it moves reading there. [atBottom]: it's the
 * last thing on screen, so it keeps clear of the system's navigation bar.
 */
@Composable
internal fun ReaderProgressBar(fraction: Float, label: String, onSeek: ((Float) -> Unit)?, atBottom: Boolean = false) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = (dragging ?: fraction).coerceIn(0f, 1f)
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (atBottom) Modifier.navigationBarsPadding() else Modifier)
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = if (atBottom) 4.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            var width by remember { mutableStateOf(1) }
            Box(
                Modifier
                    .weight(1f)
                    .height(24.dp)
                    .semantics { contentDescription = "Progress: $label" }
                    .then(
                        if (onSeek == null) {
                            Modifier
                        } else {
                            Modifier
                                .pointerInput(onSeek) {
                                    width = size.width
                                    detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) }
                                }
                                .pointerInput(onSeek) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                                        onDragEnd = {
                                            dragging?.let(onSeek)
                                            dragging = null
                                        },
                                        onDragCancel = { dragging = null },
                                    ) { change, _ ->
                                        dragging = (change.position.x / size.width).coerceIn(0f, 1f)
                                    }
                                }
                        },
                    ),
                contentAlignment = Alignment.CenterStart,
            ) {
                val track = Modifier
                    .fillMaxWidth()
                    .height(if (dragging != null) 6.dp else 4.dp)
                    .clip(RoundedCornerShape(3.dp))
                Box(track.background(MaterialTheme.colorScheme.outlineVariant)) {
                    Box(
                        Modifier
                            .fillMaxWidth(shown)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}
