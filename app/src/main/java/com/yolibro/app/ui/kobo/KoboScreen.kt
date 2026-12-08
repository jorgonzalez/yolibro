package com.yolibro.app.ui.kobo

import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.TextButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yolibro.app.data.Book
import com.yolibro.app.kobo.KoboPlaces
import com.yolibro.app.text.Percent
import com.yolibro.app.text.SearchText

/**
 * The user's Kobo: allowing yolibro to reach it (once), and its books, to add the
 * chosen ones to yolibro as the very same files, linked to them on the Kobo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KoboScreen(onBack: () -> Unit, vm: KoboViewModel = viewModel()) {
    val status by vm.status.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val adding by vm.adding.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val plugged by vm.plugged.collectAsStateWithLifecycle()
    val yours by vm.yours.collectAsStateWithLifecycle()
    val toSend by vm.toSend.collectAsStateWithLifecycle()
    val differences by vm.differences.collectAsStateWithLifecycle()
    val choices by vm.choices.collectAsStateWithLifecycle()
    val writeToKobo by vm.writeToKobo.collectAsStateWithLifecycle()
    val toSync = differences.count { (choices[it.book.id] ?: it.suggested) != KoboViewModel.Direction.LEAVE }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    // The folder picker: right at the Kobo when Android can (then it's only "Use this
    // folder" and "Allow"), else the plain one.
    val pickAtKobo = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let(vm::choose)
    }
    val pickAnywhere = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let(vm::choose)
    }
    val pickFolder = { vm.pickerAtKobo()?.let { pickAtKobo.launch(it) } ?: pickAnywhere.launch(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kobo") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (selected.isNotEmpty() || toSend.isNotEmpty() || toSync > 0) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (adding) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        if (toSync > 0) {
                            Button(onClick = vm::sync, enabled = !adding) {
                                Text(if (toSync == 1) "Sync 1 book" else "Sync $toSync books")
                            }
                        }
                        if (selected.isNotEmpty()) {
                            Button(onClick = vm::addSelected, enabled = !adding) {
                                val n = selected.size
                                Text(if (n == 1) "Add 1 to yolibro" else "Add $n to yolibro")
                            }
                        }
                        if (toSend.isNotEmpty()) {
                            Button(onClick = vm::sendSelected, enabled = !adding) {
                                val n = toSend.size
                                Text(if (n == 1) "Send 1 to the Kobo" else "Send $n to the Kobo")
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val s = status) {
                KoboViewModel.Status.NoFolder -> Explain(
                    if (plugged) {
                        "Your Kobo is connected. yolibro needs your permission, once, to use it: " +
                            "tap the button, then \"Use this folder\" and \"Allow\".\n\n" +
                            "yolibro then shows the books on your Kobo and copies the ones you choose, " +
                            "the very same files, so both keep them in step. Nothing is installed on the Kobo."
                    } else {
                        "Plug your Kobo into the phone with a USB cable and tap Connect on the Kobo.\n\n" +
                            "yolibro then shows the books on your Kobo and copies the ones you choose, " +
                            "the very same files, so both keep them in step. Nothing is installed on the Kobo."
                    },
                    button = "Allow yolibro to use the Kobo",
                    onClick = pickFolder,
                    outlined = !plugged,
                )
                KoboViewModel.Status.NotPlugged -> Explain(
                    "Plug your Kobo into the phone with a USB cable and tap Connect on the Kobo.",
                    button = if (plugged) "Allow yolibro to use the Kobo" else "Choose the Kobo again",
                    onClick = pickFolder,
                    outlined = !plugged,
                )
                KoboViewModel.Status.Unreadable -> Explain(
                    "yolibro can see your Kobo but couldn't read its list of books. " +
                        "Unplug it, plug it in again and tap Connect.",
                    button = "Try again",
                    onClick = vm::refresh,
                )
                KoboViewModel.Status.Reading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is KoboViewModel.Status.Ready -> Books(
                    rows, selected, vm::toggle, onMerge = vm::merge, busy = adding,
                    yours = yours, toSend = toSend, onToggleSend = vm::toggleSend, onSendAgain = vm::sendAgain,
                    differences = differences, choices = choices, onChoose = vm::choose, writeToKobo = writeToKobo,
                )
            }
        }
    }
}

@Composable
private fun Explain(text: String, button: String, onClick: () -> Unit, outlined: Boolean = false) {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (outlined) OutlinedButton(onClick = onClick) { Text(button) } else Button(onClick = onClick) { Text(button) }
    }
}

@Composable
private fun Books(
    rows: List<KoboViewModel.Row>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onMerge: (KoboViewModel.Row) -> Unit,
    busy: Boolean,
    yours: KoboViewModel.Yours,
    toSend: Set<Long>,
    onToggleSend: (Long) -> Unit,
    onSendAgain: (Book) -> Unit,
    differences: List<KoboViewModel.Difference>,
    choices: Map<Long, KoboViewModel.Direction>,
    onChoose: (Long, KoboViewModel.Direction) -> Unit,
    writeToKobo: Boolean,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    // Every word typed, in the title or the author, in any order ("dick sheep").
    val words = SearchText.normalize(filter).split(' ').filter { it.isNotBlank() }
    val shown = if (words.isEmpty()) rows else rows.filter { row ->
        val text = SearchText.normalize(row.kobo.title + " " + row.kobo.author)
        words.all { it in text }
    }
    val wanted = words.joinToString(" ")
    fun matches(b: Book) = words.isEmpty() || SearchText.normalize(b.title + " " + b.authors).let { t -> words.all { it in t } }
    val sendable = yours.toSend.filter(::matches)
    val waiting = yours.waiting.filter(::matches)
    val (linked, others) = shown.partition { it.linked != null }
    Column(Modifier.fillMaxSize()) {
    // Stays above the list while it scrolls.
    OutlinedTextField(
        value = filter,
        onValueChange = { filter = it },
        placeholder = { Text("Search the books on your Kobo") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = if (filter.isNotEmpty()) {
            { IconButton(onClick = { filter = "" }) { Icon(Icons.Default.Close, contentDescription = "Clear") } }
        } else {
            null
        },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
    LazyColumn(Modifier.fillMaxSize()) {
        if (shown.isEmpty() && sendable.isEmpty() && waiting.isEmpty()) {
            item { Heading("No book matches") }
        }
        val differing = differences.filter { matches(it.book) }
        if (differing.isNotEmpty()) {
            item { Heading("At different places") }
            items(differing, key = { "d:" + it.book.id }) { d ->
                DifferenceRow(d, choices[d.book.id] ?: d.suggested, { onChoose(d.book.id, it) }, writeToKobo)
            }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        }
        if (waiting.isNotEmpty()) {
            item { Heading("Sent: the Kobo adds them when you unplug it") }
            items(waiting, key = { "w:" + it.id }) { book ->
                YoursRow(book, checked = false, onToggle = null, onSendAgain = { onSendAgain(book) }.takeIf { !busy })
            }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        }
        if (linked.isNotEmpty()) {
            item { Heading("In yolibro, linked") }
            items(linked, key = { "l:" + it.kobo.path }) { row ->
                BookRow(row, checked = false, onToggle = null, onMerge = { onMerge(row) }.takeIf { row.otherCopy != null && !busy })
            }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        }
        if (others.isNotEmpty() || wanted.isEmpty()) {
            item { Heading(if (others.isEmpty()) "Every book on the Kobo is in yolibro" else "On your Kobo") }
        }
        items(others, key = { "k:" + it.kobo.path }) { row ->
            BookRow(row, checked = row.kobo.path in selected, onToggle = { onToggle(row.kobo.path) })
        }
        if (sendable.isNotEmpty()) {
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            item { Heading("In yolibro, not on your Kobo") }
            items(sendable, key = { "y:" + it.id }) { book ->
                YoursRow(book, checked = book.id in toSend, onToggle = { onToggleSend(book.id) })
            }
        }
    }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun BookRow(row: KoboViewModel.Row, checked: Boolean, onToggle: (() -> Unit)?, onMerge: (() -> Unit)? = null) {
    val k = row.kobo
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onToggle != null) {
                    Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onToggle != null) {
            Checkbox(checked = checked, onCheckedChange = null)
        } else {
            Icon(Icons.Default.Link, contentDescription = "Linked", tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(k.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (k.author.isNotBlank()) {
                Text(
                    k.author,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                listOfNotNull(
                    when {
                        k.finished -> "Finished on the Kobo"
                        k.lastRead == null -> "Not opened on the Kobo"
                        else -> "${k.percentRead}% on the Kobo"
                    },
                    row.otherCopy?.let {
                        if (row.linked == null) "your copy in yolibro will use this file, at the place read last"
                        else "an earlier copy is also in yolibro"
                    },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onMerge != null) {
                TextButton(onClick = onMerge, contentPadding = PaddingValues(0.dp)) {
                    Text("Merge with the earlier copy")
                }
            }
        }
    }
}

/** One of yolibro's books: to tick for sending to the Kobo ([onToggle]), or already sent (null). */
@Composable
private fun YoursRow(book: Book, checked: Boolean, onToggle: (() -> Unit)?, onSendAgain: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onToggle != null) {
                    Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onToggle != null) {
            Checkbox(checked = checked, onCheckedChange = null)
        } else {
            Icon(Icons.Default.Schedule, contentDescription = "Waiting for the Kobo", tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (book.authors.isNotBlank()) {
                Text(
                    book.authors,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onSendAgain != null) {
                Text(
                    "Not on the Kobo after unplugging it?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onSendAgain, contentPadding = PaddingValues(0.dp)) { Text("Send again") }
            }
        }
    }
}

/** A linked book at different places on each side: both places, and which way to sync it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DifferenceRow(
    d: KoboViewModel.Difference,
    direction: KoboViewModel.Direction,
    onChoose: (KoboViewModel.Direction) -> Unit,
    writeToKobo: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(d.book.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Place("Kobo", d.koboSpot?.let(::spotText) ?: "not opened", d.koboAt, if (d.kobo.finished) "finished" else "${d.kobo.percentRead}%")
        Place("yolibro", d.yolibroSpot?.let(::spotText) ?: "the beginning", d.yolibroAt, Percent.label(d.book.progress))
        val options = buildList {
            if (d.koboPlace != null) add(KoboViewModel.Direction.TO_YOLIBRO to "Kobo → yolibro")
            if (writeToKobo) add(KoboViewModel.Direction.TO_KOBO to "yolibro → Kobo")
            add(KoboViewModel.Direction.LEAVE to "Leave")
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            options.forEachIndexed { i, (value, label) ->
                SegmentedButton(
                    selected = value == direction,
                    onClick = { onChoose(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    icon = {},
                    label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
    }
}

/** "Chapter · “first words…”", or "the end of Chapter" past its last paragraph. */
private fun spotText(s: KoboPlaces.Spot) = if (s.words.isBlank()) "the end of ${s.chapter}" else "${s.chapter} · “${s.words}”"

@Composable
private fun Place(side: String, where: String, at: Long?, percent: String) {
    val whenRead = at?.let {
        DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    }
    Text(
        "$side: $where",
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 4.dp),
    )
    Text(
        listOfNotNull(percent, whenRead).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
