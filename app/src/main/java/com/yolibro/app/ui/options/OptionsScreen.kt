package com.yolibro.app.ui.options

import android.content.ActivityNotFoundException
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.runtime.saveable.rememberSaveable
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Switch
import com.yolibro.app.tts.TtsLanguage
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import com.yolibro.app.BuildConfig
import com.yolibro.app.settings.LineSpacing
import com.yolibro.app.settings.ParagraphPause
import com.yolibro.app.settings.ReaderFont
import com.yolibro.app.settings.ReaderTheme
import com.yolibro.app.tts.ProgressScope
import com.yolibro.app.settings.TextZoom
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.yolibro.app.ui.reader.ArticleHtml
import com.yolibro.app.ui.reader.ArticleWebView
import com.yolibro.app.ui.reader.LookUpOption
import com.yolibro.app.ui.reader.openExternal
import kotlin.math.roundToInt

const val REPO_URL = "https://github.com/jorgonzalez/yolibro"

/**
 * Options: book text size (with a live preview drawn exactly like the reader),
 * read-aloud languages, and about the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionsScreen(
    textZoom: Int,
    onSetTextZoom: (Int) -> Unit,
    /** Read-aloud languages this phone has a voice for (null: still checking). */
    voices: List<TtsLanguage>?,
    enabledLanguages: Set<String>,
    onSetLanguage: (id: String, on: Boolean) -> Unit,
    paragraphPause: Int,
    onSetParagraphPause: (Int) -> Unit,
    progressScope: ProgressScope,
    onSetProgressScope: (ProgressScope) -> Unit,
    bookBar: Boolean,
    onSetBookBar: (Boolean) -> Unit,
    coverWhileListening: Boolean,
    onSetCoverWhileListening: (Boolean) -> Unit,
    koboWrite: Boolean,
    onSetKoboWrite: (Boolean) -> Unit,
    readNoteRefs: Boolean,
    onSetReadNoteRefs: (Boolean) -> Unit,
    quoteVoice: Boolean,
    onSetQuoteVoice: (Boolean) -> Unit,
    readerTheme: ReaderTheme,
    onSetReaderTheme: (ReaderTheme) -> Unit,
    readerFont: ReaderFont,
    onSetReaderFont: (ReaderFont) -> Unit,
    lineSpacing: LineSpacing,
    onSetLineSpacing: (LineSpacing) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Options") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SectionTitle("Reading")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 16.dp, end = 8.dp),
            ) {
                Icon(Icons.Default.TextFields, contentDescription = null)
                Text(
                    "Book text size",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 16.dp),
                )
                Text("$textZoom%", style = MaterialTheme.typography.labelLarge)
                TextButton(
                    onClick = { onSetTextZoom(TextZoom.DEFAULT) },
                    enabled = textZoom != TextZoom.DEFAULT,
                ) { Text("Reset") }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Text("A", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = textZoom.toFloat(),
                    onValueChange = { onSetTextZoom(it.roundToInt()) },
                    valueRange = TextZoom.MIN.toFloat()..TextZoom.MAX.toFloat(),
                    steps = TextZoom.STEPS_BETWEEN,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                )
                Text("A", style = MaterialTheme.typography.headlineSmall)
            }
            // The preview is the reader's own page, so it shows the real result.
            val sample = remember { ArticleHtml.sample() }
            Box(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            ) {
                ArticleWebView(html = sample, baseUrl = REPO_URL, onLinkClick = {})
            }
            Text(
                "Used in the reader.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LookChoice("Page", ReaderTheme.entries, readerTheme, { it.label }, onSetReaderTheme)
            LookChoice("Font", ReaderFont.entries, readerFont, { it.label }, onSetReaderFont)
            LookChoice("Line spacing", LineSpacing.entries, lineSpacing, { it.label }, onSetLineSpacing)

            HorizontalDivider(Modifier.padding(top = 16.dp))
            SectionTitle("Read-aloud languages")
            ReadAloudLanguages(voices, enabledLanguages, onSetLanguage)

            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionTitle("Pause between paragraphs")
            Text(
                "A silence after each paragraph when reading aloud (twice as long after a chapter's title).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
            SingleChoiceSegmentedButtonRow(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                ParagraphPause.CHOICES.forEachIndexed { i, ms ->
                    SegmentedButton(
                        selected = ms == paragraphPause,
                        onClick = { onSetParagraphPause(ms) },
                        shape = SegmentedButtonDefaults.itemShape(i, ParagraphPause.CHOICES.size),
                        icon = {},
                        label = { Text(ParagraphPause.label(ms), maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            HorizontalDivider(Modifier.padding(top = 16.dp))
            SectionTitle("Quotes")
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = quoteVoice, role = Role.Switch, onValueChange = onSetQuoteVoice)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Quotes in a higher voice", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "When reading aloud, text between quotation marks (“ ”, « », „ “, ‘ ’) is " +
                            "read a little higher, with a short pause before and after, so quotes and " +
                            "dialogue stand out. Dialogue marked with dashes (—) isn't changed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = quoteVoice, onCheckedChange = null, modifier = Modifier.padding(start = 16.dp))
            }

            HorizontalDivider(Modifier.padding(top = 16.dp))
            SectionTitle("Notes")
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = readNoteRefs, role = Role.Switch, onValueChange = onSetReadNoteRefs)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Read note numbers", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "When off, markers like [1] or ¹ that point to notes are skipped when reading " +
                            "aloud. They stay on the page, and you can still tap them to open the note.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = readNoteRefs, onCheckedChange = null, modifier = Modifier.padding(start = 16.dp))
            }

            HorizontalDivider(Modifier.padding(top = 16.dp))
            SectionTitle("Dictionary")
            LookUpOption()

            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionTitle("Progress bar")
            Text(
                "What the progress bar above the read-aloud controls and on the lock screen measures. " +
                    "While listening, it shows the time left and can be dragged to move.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
            SingleChoiceSegmentedButtonRow(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                ProgressScope.entries.forEachIndexed { i, scope ->
                    SegmentedButton(
                        selected = scope == progressScope,
                        onClick = { onSetProgressScope(scope) },
                        shape = SegmentedButtonDefaults.itemShape(i, ProgressScope.entries.size),
                        icon = {},
                        label = { Text(if (scope == ProgressScope.CHAPTER) "Chapter" else "Book") },
                    )
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = bookBar, role = Role.Switch, onValueChange = onSetBookBar)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Book progress at the bottom", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "A second bar at the very bottom of the reader for the whole book, " +
                            "when the bar above measures the chapter.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = bookBar, onCheckedChange = null, modifier = Modifier.padding(start = 16.dp))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = coverWhileListening, role = Role.Switch, onValueChange = onSetCoverWhileListening)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Cover while listening", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Show the book's cover instead of the page while it is read aloud. " +
                            "The button at the top switches to the text and back.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = coverWhileListening, onCheckedChange = null, modifier = Modifier.padding(start = 16.dp))
            }

            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionTitle("Kobo")
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = koboWrite, role = Role.Switch, onValueChange = onSetKoboWrite)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Write reading places to the Kobo", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "When syncing, yolibro can put your place into the Kobo's own list of books " +
                            "(a backup of it is kept first). When off, places only go from the Kobo to yolibro.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = koboWrite, onCheckedChange = null, modifier = Modifier.padding(start = 16.dp))
            }

            HorizontalDivider(Modifier.padding(top = 8.dp))
            SectionTitle("About")
            OptionRow(
                icon = { Icon(Icons.Default.Info, contentDescription = null) },
                title = "yolibro ${BuildConfig.VERSION_NAME}",
                detail = "Build ${BuildConfig.VERSION_CODE} · ${BuildConfig.GIT_COMMIT} · GPL-3.0 license",
            )
            OptionRow(
                icon = { Icon(Icons.Default.Code, contentDescription = null) },
                title = "Source code on GitHub",
                detail = REPO_URL.removePrefix("https://"),
                trailing = {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, Modifier.size(20.dp))
                },
                onClick = { openExternal(context, REPO_URL) },
            )
        }
    }

}

/**
 * A switch per language with a voice on this phone, sorted by name. The languages
 * turned on are the ones books are detected in and read with; the last one can't be
 * turned off.
 */
@Composable
private fun ReadAloudLanguages(
    voices: List<TtsLanguage>?,
    enabled: Set<String>,
    onSet: (id: String, on: Boolean) -> Unit,
) {
    val context = LocalContext.current
    Text(
        "Books are read in the language they're written in, among the ones turned on " +
            "here. Only languages with a voice on this phone are listed.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
    )
    when {
        voices == null -> Text(
            "Checking the phone's voices…",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(16.dp),
        )
        voices.isEmpty() -> Text(
            "No voices found. Install a text-to-speech engine or voices in Android Settings.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(16.dp),
        )
        else -> {
            val active = voices.filter { it.id in enabled }
            val inactive = voices.filter { it.id !in enabled }
            active.forEach { lang ->
                LanguageSwitch(lang, on = true, locked = active.size == 1, onSet = onSet)
            }
            if (inactive.isNotEmpty()) {
                var open by rememberSaveable { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { open = !open }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        "More languages (${inactive.size})",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (open) "Hide" else "Show",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                AnimatedVisibility(visible = open) {
                    Column {
                        inactive.forEach { lang ->
                            LanguageSwitch(lang, on = false, locked = false, onSet = onSet)
                        }
                    }
                }
            }
        }
    }
    TextButton(
        onClick = { openTtsSettings(context) },
        modifier = Modifier.padding(horizontal = 8.dp),
    ) {
        Icon(Icons.Default.RecordVoiceOver, contentDescription = null, Modifier.size(18.dp))
        Text("Add voices in Android settings", modifier = Modifier.padding(start = 8.dp))
    }
}

/** One read-aloud language with its switch; [locked]: the last one on can't go off. */
@Composable
private fun LanguageSwitch(
    lang: TtsLanguage,
    on: Boolean,
    locked: Boolean,
    onSet: (id: String, on: Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = on, enabled = !locked, role = Role.Switch) { onSet(lang.id, it) }
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(
            lang.name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = on, onCheckedChange = null, enabled = !locked)
    }
}

/** Android's text-to-speech settings (engine, voice downloads), or general settings. */
private fun openTtsSettings(context: Context) {
    for (action in listOf("com.android.settings.TTS_SETTINGS", Settings.ACTION_SETTINGS)) {
        try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: ActivityNotFoundException) {
            // try the next one
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
internal fun OptionRow(
    icon: @Composable () -> Unit,
    title: String,
    detail: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        icon()
        Column(
            Modifier
                .weight(1f)
                .padding(start = 16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing?.invoke()
    }
}

/** A labelled row of segmented choices for the reading look (shown live in the preview above). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> LookChoice(title: String, values: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
    )
    SingleChoiceSegmentedButtonRow(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        values.forEachIndexed { i, v ->
            SegmentedButton(
                selected = v == selected,
                onClick = { onPick(v) },
                shape = SegmentedButtonDefaults.itemShape(i, values.size),
                icon = {},
                label = { Text(label(v), maxLines = 1, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}
