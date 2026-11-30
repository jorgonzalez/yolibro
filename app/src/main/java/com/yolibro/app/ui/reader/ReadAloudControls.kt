package com.yolibro.app.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.yolibro.app.tts.SleepTimer
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yolibro.app.tts.ArticleSpeaker
import com.yolibro.app.tts.SpeechRate
import com.yolibro.app.tts.TtsLanguage
import com.yolibro.app.ui.shell.LanguageButton

/**
 * Read-aloud controls in the reader, while the book is being read: voice language,
 * speed − / +, sleep timer, stop; then back a paragraph, back a sentence (again right
 * after one starts: the one before), play/pause, next sentence and next paragraph.
 */
@Composable
internal fun ReadAloudControls(
    state: ArticleSpeaker.State,
    rate: Float,
    languages: List<TtsLanguage>,
    onSetLanguage: (String) -> Unit,
    onSlower: () -> Unit,
    onFaster: () -> Unit,
    onPreviousSentence: () -> Unit,
    onPlayPause: () -> Unit,
    onNextSentence: () -> Unit,
    onPreviousParagraph: () -> Unit,
    onNextParagraph: () -> Unit,
    onStop: () -> Unit,
    /** Shown on the timer button when a sleep timer is set ("2 ch", "12 min"). */
    timerLabel: String?,
    onStopAfterChapters: (Int) -> Unit,
    onStopAfterMinutes: (Int) -> Unit,
    onCancelTimer: () -> Unit,
    /** False when something is shown below these controls (it keeps clear of the navigation bar instead). */
    atBottom: Boolean = true,
) {
    val speaking = state.status == ArticleSpeaker.Status.SPEAKING || state.status == ArticleSpeaker.Status.PREPARING
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (atBottom) Modifier.navigationBarsPadding() else Modifier)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LanguageButton(state.language, languages, onSetLanguage)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onSlower, enabled = !SpeechRate.isSlowest(rate)) {
                    Icon(Icons.Default.Remove, contentDescription = "Slower")
                }
                Text(
                    SpeechRate.label(rate),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .widthIn(min = 48.dp)
                        .semantics { contentDescription = "Speed ${SpeechRate.label(rate)}" },
                )
                IconButton(onClick = onFaster, enabled = !SpeechRate.isFastest(rate)) {
                    Icon(Icons.Default.Add, contentDescription = "Faster")
                }
                Spacer(Modifier.weight(1f))
                SleepTimerButton(timerLabel, onStopAfterChapters, onStopAfterMinutes, onCancelTimer)
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Close, contentDescription = "Stop reading")
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPreviousParagraph, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.KeyboardDoubleArrowLeft, contentDescription = "Back a paragraph", Modifier.size(30.dp))
                }
                IconButton(onClick = onPreviousSentence, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Back a sentence", Modifier.size(32.dp))
                }
                FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (speaking) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (speaking) "Pause" else "Resume",
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = onNextSentence, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next sentence", Modifier.size(32.dp))
                }
                IconButton(onClick = onNextParagraph, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.KeyboardDoubleArrowRight, contentDescription = "Next paragraph", Modifier.size(30.dp))
                }
            }
        }
    }
}

/** Bedtime icon (with what's left, when set) opening the timer choices. */
@Composable
private fun SleepTimerButton(
    label: String?,
    onChapters: (Int) -> Unit,
    onMinutes: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { open = true },
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.semantics {
                contentDescription = if (label == null) "Sleep timer" else "Sleep timer: $label. Change"
            },
        ) {
            Icon(Icons.Default.Bedtime, contentDescription = null, Modifier.size(20.dp))
            if (label != null) Text(label, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Stop reading after…",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            SleepTimer.CHAPTER_CHOICES.forEach { n ->
                DropdownMenuItem(
                    text = { Text(if (n == 1) "This chapter" else "$n chapters") },
                    onClick = { open = false; onChapters(n) },
                )
            }
            HorizontalDivider()
            SleepTimer.MINUTE_CHOICES.forEach { m ->
                DropdownMenuItem(
                    text = { Text(if (m < 60) "$m minutes" else if (m == 60) "1 hour" else "${m / 60} h ${m % 60} min") },
                    onClick = { open = false; onMinutes(m) },
                )
            }
            if (label != null) {
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Turn timer off") }, onClick = { open = false; onCancel() })
            }
        }
    }
}
