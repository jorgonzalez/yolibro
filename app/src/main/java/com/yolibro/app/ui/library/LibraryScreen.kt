package com.yolibro.app.ui.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import com.yolibro.app.data.LibrarySort
import com.yolibro.app.data.LibraryFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import android.net.Uri
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yolibro.app.data.Book
import com.yolibro.app.ui.components.ConfirmDialog
import com.yolibro.app.ui.components.EmptyState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * The book collection: covers, titles, authors and how far each book has been read,
 * most recently read first. "Add books" picks EPUB files (several at once); a long
 * press removes a book.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenBook: (Book) -> Unit,
    onOpenBookId: (Long) -> Unit = {},
    onOpenOptions: () -> Unit,
    onOpenKobo: () -> Unit = {},
    /** A Kobo is plugged in: a bar offers to open it. */
    koboConnected: Boolean = false,
    /** Books opened with or shared to yolibro: added here, the single one then opened. */
    incoming: List<Uri> = emptyList(),
    onIncomingTaken: () -> Unit = {},
    vm: LibraryViewModel = viewModel(),
) {
    LaunchedEffect(incoming) {
        if (incoming.isNotEmpty()) {
            vm.add(incoming, open = incoming.size == 1)
            onIncomingTaken()
        }
    }
    val openBook by vm.openBook.collectAsStateWithLifecycle()
    LaunchedEffect(openBook) {
        openBook?.let { id ->
            vm.bookOpened()
            vm.books.value?.firstOrNull { it.id == id }?.let(onOpenBook) ?: onOpenBookId(id)
        }
    }
    val books by vm.books.collectAsStateWithLifecycle()
    val shown by vm.shown.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val importing by vm.importing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var removing by remember { mutableStateOf<Book?>(null) }

    // Some file managers label EPUBs as generic binary files, so those are offered too;
    // anything that isn't a book is refused with a message.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.add(uris)
    }
    val openPicker = { pick.launch(arrayOf("application/epub+zip", "application/octet-stream")) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        TextField(
                            value = query,
                            onValueChange = { vm.query.value = it },
                            placeholder = { Text("Title or author") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focus),
                        )
                    } else {
                        Text("yolibro")
                    }
                },
                navigationIcon = {
                    if (searching) {
                        IconButton(onClick = { searching = false; vm.query.value = "" }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search")
                        }
                    }
                },
                actions = {
                    if (!searching && !books.isNullOrEmpty()) {
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Default.Search, contentDescription = "Search")
                        }
                        Box {
                            IconButton(onClick = { sortMenu = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort: ${sort.label}")
                            }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                LibrarySort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.label) },
                                        trailingIcon = if (s == sort) {
                                            { Icon(Icons.Default.Check, contentDescription = "Current") }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            sortMenu = false
                                            vm.setSort(s)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (!searching) {
                        IconButton(onClick = onOpenKobo) {
                            Icon(Icons.Default.TabletAndroid, contentDescription = "Kobo")
                        }
                        IconButton(onClick = onOpenOptions) {
                            Icon(Icons.Default.Settings, contentDescription = "Options")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = openPicker,
                icon = {
                    if (importing > 0) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Add, contentDescription = null)
                    }
                },
                text = { Text(if (importing > 0) "Adding…" else "Add books") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val all = books
        val list = shown
        Column(Modifier.padding(padding).fillMaxSize()) {
        if (koboConnected) KoboBar(onOpenKobo)
        when {
            all == null || list == null -> Box(Modifier.fillMaxSize())
            all.isEmpty() -> EmptyState(
                "No books yet.\n\nTap “Add books” to pick EPUB files from this phone or from Drive. " +
                    "yolibro keeps its own copy of each one.",
                Modifier,
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(top = 0.dp, bottom = 96.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "filters") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LibraryFilter.entries.forEach { f ->
                            FilterChip(
                                selected = f == filter,
                                onClick = { vm.filter.value = f },
                                label = { Text(f.label) },
                            )
                        }
                    }
                }
                if (list.isEmpty()) {
                    item(key = "none") {
                        Text(
                            "No books match.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                items(list, key = { it.id }) { book ->
                    BookRow(
                        book = book,
                        coverFile = vm.files.coverFile(book),
                        onClick = { onOpenBook(book) },
                        onLongClick = { removing = book },
                    )
                }
            }
        }
        }
    }

    removing?.let { book ->
        ConfirmDialog(
            title = "Remove book?",
            message = "“${book.title}” and where you were in it are removed from yolibro. " +
                "The file you added it from isn't touched.",
            confirmLabel = "Remove",
            onDismiss = { removing = null },
            onConfirm = {
                vm.remove(book)
                removing = null
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(book: Book, coverFile: File?, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(book, coverFile)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                book.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (book.authors.isNotBlank()) {
                Text(
                    book.authors,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            val label = progressLabel(book)
            if (label == NEW) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { book.progress },
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        }
    }
}

private const val NEW = "New"

internal fun progressLabel(book: Book): String = when {
    book.lastOpenedAt == null && book.progress == 0f -> NEW
    book.progress >= 0.995f -> "Finished"
    else -> "${(book.progress * 100).roundToInt()}%"
}

private val COVER_W = 56.dp
private val COVER_H = 84.dp

/** The book's cover, or its title on a plain card when it has none (or it can't be read). */
@Composable
private fun Cover(book: Book, file: File?) {
    val widthPx = with(LocalDensity.current) { COVER_W.roundToPx() }
    val bitmap by produceState<Bitmap?>(null, file) {
        value = file?.let { withContext(Dispatchers.IO) { decodeCover(it, widthPx) } }
    }
    val shape = RoundedCornerShape(4.dp)
    val modifier = Modifier
        .size(COVER_W, COVER_H)
        .clip(shape)
    val b = bitmap
    if (b != null) {
        Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Box(
            modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                book.title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}

/** Decodes [file] scaled down to about [widthPx] wide (covers can be several MB). */
private fun decodeCover(file: File, widthPx: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= widthPx) sample *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
} catch (e: Exception) {
    null
}

/** The Kobo is plugged in: open it (to add books, and later to sync places). */
@Composable
private fun KoboBar(onOpen: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.TabletAndroid, contentDescription = null)
            Text(
                "Your Kobo is connected",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            )
            TextButton(onClick = onOpen) { Text("Open") }
        }
    }
}
