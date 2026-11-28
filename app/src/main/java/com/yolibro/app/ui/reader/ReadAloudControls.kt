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
 * speed − / +, stop; then back a sentence (again right after a sentence starts: the
 * one before), play/pause, and next sentence.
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
    onStop: () -> Unit,
) {
    val speaking = state.status == ArticleSpeaker.Status.SPEAKING || state.status == ArticleSpeaker.Status.PREPARING
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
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
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Close, contentDescription = "Stop reading")
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
            }
        }
    }
}
