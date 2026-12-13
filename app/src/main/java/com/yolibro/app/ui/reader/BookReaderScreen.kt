package com.yolibro.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.yolibro.app.data.decodeCover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import com.yolibro.app.tts.ProgressScope
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.imePadding
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.Bookmark
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.yolibro.app.tts.SleepTimer
import androidx.compose.runtime.produceState
import com.yolibro.app.tts.TtsLanguages
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yolibro.app.epub.BookUrls
import com.yolibro.app.epub.TocEntry
import com.yolibro.app.ui.components.EmptyState

/**
 * Reading a book, one chapter at a time, in the same page style as the Options
 * preview. Contents (top bar) jumps anywhere; the bottom bar goes to the previous or
 * next chapter. Links inside the book open the chapter they point to; links to the
 * web open in the browser.
 *
 * Listen reads aloud from the paragraph at the top of the screen, and tapping a paragraph
 * reads from that one (or jumps there while listening); while listening, the
 * paragraph being read is highlighted and followed (scrolling stops that until Follow),
 * the page turns with the chapters, and the read-aloud controls replace the chapter bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookReaderScreen(onBack: () -> Unit, vm: BookReaderViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val speech by vm.speech.collectAsStateWithLifecycle()
    val rate by vm.rate.collectAsStateWithLifecycle()
    val listening = speech.isActive && speech.articleId == vm.bookId
    val follow = rememberFollowState(
        speech = speech,
        readingHere = listening && speech.contentKey == state.chapter.toString() && !state.loading,
        pageKey = state.html,
    )
    // Off screen (screen off, app in the background), the reader stops following the
    // voice; it catches up when shown again.
    LifecycleStartEffect(vm) {
        vm.setVisible(true)
        onStopOrDispose { vm.setVisible(false) }
    }
    val timer by vm.sleepTimer.collectAsStateWithLifecycle()
    val progressScope by vm.progressScope.collectAsStateWithLifecycle()
    val bookBarOn by vm.bookBar.collectAsStateWithLifecycle()
    val coverOn by vm.coverWhileListening.collectAsStateWithLifecycle()
    // The cover stands in for the page while listening (Options); the top-bar button
    // switches to the text and back for this listening session.
    var textInstead by remember(listening) { mutableStateOf(false) }
    val coverShown = coverOn && listening && !textInstead && state.error == null && state.html != null
    // What's left on the timer, updated every few seconds for a minutes timer.
    val timerLabel by produceState<String?>(null, timer) {
        while (true) {
            value = SleepTimer.label(timer, vm.sleepTimerRemaining())
            if (timer !is SleepTimer.Setting.Until) break
            delay(5_000)
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(speech.error) {
        speech.error?.let {
            snackbar.showSnackbar(it)
            vm.clearSpeechError()
        }
    }
    val context = LocalContext.current
    var showContents by remember { mutableStateOf(false) }
    // Where the top bar ends (px from the window's top): the contents sheet stops there.
    var topBarBottom by remember { mutableStateOf(0f) }
    var showSearch by remember { mutableStateOf(false) }
    BackHandler(enabled = state.canGoBack) { vm.back() }

    Scaffold(
        topBar = {
            TopAppBar(
                modifier = Modifier.onGloballyPositioned { topBarBottom = it.boundsInWindow().bottom },
                title = {
                    Column {
                        Text(state.bookTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        state.chapterTitle?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (coverOn && listening && state.error == null && state.html != null) {
                        IconButton(onClick = { textInstead = !textInstead }) {
                            if (textInstead) {
                                Icon(Icons.Default.Image, contentDescription = "Show the cover")
                            } else {
                                Icon(Icons.AutoMirrored.Filled.Article, contentDescription = "Show the text")
                            }
                        }
                    }
                    if (state.error == null && state.chapterCount > 0) {
                        IconButton(onClick = { showSearch = true }) {
                            Icon(Icons.Default.Search, contentDescription = "Search in the book")
                        }
                    }
                    if (state.toc.isNotEmpty() || state.bookmark != null) {
                        IconButton(onClick = { showContents = true }) {
                            Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Contents")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            when {
                follow.offerFollow -> FollowButton(onClick = follow.resume)
                !listening && state.error == null && state.html != null -> ExtendedFloatingActionButton(
                    onClick = vm::playPause,
                    icon = { Icon(Icons.Default.Headphones, contentDescription = null) },
                    text = { Text("Listen") },
                )
            }
        },
        bottomBar = {
            // The whole book's bar under everything, when the one above measures the chapter.
            val bookBar = bookBarOn && progressScope == ProgressScope.CHAPTER && state.error == null && state.html != null
            Column {
                if (state.error == null && state.html != null) {
                    val (fraction, label) = remember(speech, rate, progressScope, state.topParagraph, state.chapter) {
                        vm.progressBar(progressScope, speech, rate)
                    }
                    ReaderProgressBar(
                        fraction = fraction,
                        label = label,
                        onSeek = if (listening) { f -> vm.seekTo(progressScope, f) } else null,
                    )
                }
                if (listening) {
                    val languages = remember(speech.language) {
                        vm.readingLanguages().mapNotNull { TtsLanguages.byId(it) }
                    }
                    ReadAloudControls(
                        state = speech,
                        rate = rate,
                        languages = languages,
                        onSetLanguage = vm::setLanguage,
                        onSlower = vm::slower,
                        onFaster = vm::faster,
                        onPreviousSentence = vm::previousSentence,
                        onPlayPause = vm::playPause,
                        onNextSentence = vm::nextSentence,
                        onPreviousParagraph = vm::previousParagraph,
                        onNextParagraph = vm::nextParagraph,
                        onStop = vm::stopReading,
                        timerLabel = timerLabel,
                        onStopAfterChapters = vm::stopAfterChapters,
                        onStopAfterMinutes = vm::stopAfterMinutes,
                        onCancelTimer = vm::cancelSleepTimer,
                        atBottom = !bookBar,
                    )
                } else if (state.error == null && state.chapterCount > 0) {
                    BottomAppBar(windowInsets = if (bookBar) WindowInsets(0) else BottomAppBarDefaults.windowInsets) {
                        TextButton(onClick = vm::previous, enabled = state.hasPrevious) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
                            Text("Previous")
                        }
                        Text(
                            "${state.chapterNumber} / ${state.chapterCount}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = vm::next, enabled = state.hasNext) {
                            Text("Next")
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        }
                    }
                }
                if (bookBar) {
                    val (fraction, label) = remember(speech, rate, state.topParagraph, state.chapter) {
                        vm.progressBar(ProgressScope.BOOK, speech, rate)
                    }
                    ReaderProgressBar(
                        fraction = fraction,
                        label = "Book $label",
                        onSeek = if (listening) { f -> vm.seekTo(ProgressScope.BOOK, f) } else null,
                        atBottom = true,
                    )
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            val html = state.html
            when {
                state.error != null -> EmptyState(state.error!!)
                html != null -> ArticleWebView(
                    html = html,
                    baseUrl = state.baseUrl,
                    onLinkClick = { url ->
                        val tapped = ArticleHtml.tappedParagraph(url)
                        val target = BookUrls.target(url)
                        when {
                            tapped != null -> vm.readFromParagraph(tapped)
                            target != null -> vm.goTo(target.path, target.fragment)
                            else -> openExternal(context, url)
                        }
                    },
                    onTopParagraph = vm::onTopParagraph,
                    reading = follow.reading,
                    follow = follow.following,
                    onUserScroll = follow.stop,
                    resources = { request ->
                        // The page itself (a data: URL) and inline data load as usual.
                        val scheme = request.url.scheme
                        if (request.isForMainFrame || (scheme != "http" && scheme != "https")) null
                        else vm.resource(request.url.toString())
                    },
                )
            }
            if (coverShown) {
                ListeningCover(vm.coverFile, state.bookTitle, state.chapterTitle)
            } else if (html != null && state.error == null) {
                DogEar(
                    folded = state.onBookmarkedPage,
                    onToggle = {
                        val removed = vm.toggleBookmark()
                        scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            if (removed != null) {
                                val undo = snackbar.showSnackbar("Bookmark removed", actionLabel = "Undo", duration = SnackbarDuration.Short)
                                if (undo == SnackbarResult.ActionPerformed) vm.restoreBookmark(removed)
                            } else {
                                snackbar.showSnackbar("Page bookmarked", duration = SnackbarDuration.Short)
                            }
                        }
                    },
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
            if (state.loading && state.error == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }

    if (showSearch) {
        ModalBottomSheet(onDismissRequest = { showSearch = false }) {
            BookSearch(vm) { hit ->
                showSearch = false
                vm.openHit(hit)
            }
        }
    }

    if (showContents) {
        // Opened full height, so the list's middle is the middle of what's on screen.
        // Never taller than the space below the top bar, so the book's title stays in view.
        val barHeight = with(LocalDensity.current) { topBarBottom.toDp() }
        ModalBottomSheet(
            onDismissRequest = { showContents = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            modifier = Modifier.padding(top = barHeight),
        ) {
            Contents(
                bookmarkTitle = state.bookmark?.let { state.bookmarkTitle ?: "Bookmarked page" },
                onBookmark = {
                    showContents = false
                    vm.goToBookmark()
                },
                onRemoveBookmark = {
                    showContents = false
                    val removed = vm.removeBookmark()
                    if (removed != null) scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val undo = snackbar.showSnackbar("Bookmark removed", actionLabel = "Undo", duration = SnackbarDuration.Short)
                        if (undo == SnackbarResult.ActionPerformed) vm.restoreBookmark(removed)
                    }
                },
                toc = state.toc,
                currentPath = state.chapterPath,
                currentStartId = state.chapterStartId,
                onPick = { entry ->
                    showContents = false
                    vm.goTo(entry.path, entry.fragment)
                },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Contents(
    bookmarkTitle: String?,
    onBookmark: () -> Unit,
    onRemoveBookmark: () -> Unit,
    toc: List<TocEntry>,
    currentPath: String,
    currentStartId: String?,
    onPick: (TocEntry) -> Unit,
) {
    // The entry for the chapter shown: the one pointing at its start, or else the first
    // one pointing into its file.
    val current = toc.indexOfFirst { it.path == currentPath && it.fragment == currentStartId && currentStartId != null }
        .takeIf { it >= 0 } ?: toc.indexOfFirst { it.path == currentPath }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 3).coerceAtLeast(0))
    // Puts the current chapter in the middle of the list once it's laid out.
    LaunchedEffect(current) {
        if (current < 0) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
        listState.scrollToItem(current)
        // Then from where it actually landed: near the end the list can't put it at the
        // top, so moving it by a fixed half screen would overshoot.
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == current } ?: return@LaunchedEffect
        val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
        listState.scrollBy((item.offset + item.size / 2 - middle).toFloat())
    }
    Text(
        "Contents",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 24.dp, bottom = 8.dp),
    )
    if (bookmarkTitle != null) {
        Row(
            Modifier
                .fillMaxWidth()
                // A long press removes the bookmark (with Undo), from any page.
                .combinedClickable(onClick = onBookmark, onLongClick = onRemoveBookmark, onLongClickLabel = "Remove bookmark")
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 16.dp)) {
                Text("Go to bookmark", style = MaterialTheme.typography.bodyLarge)
                Text(
                    bookmarkTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider()
    }
    LazyColumn(state = listState, modifier = Modifier.navigationBarsPadding()) {
        itemsIndexed(toc) { i, entry ->
            val isCurrent = i == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(entry) }
                    .padding(start = (24 + 16 * entry.level).dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
            ) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.Bold else null,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Search in the book: a field, then the matching paragraphs with their chapter. */
@Composable
private fun BookSearch(vm: BookReaderViewModel, onOpen: (BookReaderViewModel.SearchHit) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val hits by vm.searchHits.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Searches a moment after typing stops.
    LaunchedEffect(query) {
        delay(300)
        vm.search(query)
    }
    Column(Modifier.navigationBarsPadding().imePadding()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search in the book") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .focusRequester(focus),
        )
        val list = hits
        when {
            query.trim().length < 2 -> Unit
            list == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            list.isEmpty() -> Text(
                "Not found.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
            else -> {
                Text(
                    if (list.size == 1) "1 place" else "${list.size} places",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp, top = 12.dp, bottom = 4.dp),
                )
                LazyColumn {
                    itemsIndexed(list) { _, hit ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(hit) }
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                        ) {
                            hit.chapterTitle?.let {
                                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            Text(hit.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The book's cover over the page while it is read aloud (Options), with the chapter
 * under it; the book's title on a plain card when it has no cover. The page stays
 * underneath, following the voice, so the text is back in place when switched to.
 */
@Composable
private fun ListeningCover(file: java.io.File?, title: String, chapter: String?) {
    val widthPx = with(androidx.compose.ui.platform.LocalDensity.current) { 360.dp.roundToPx() }
    val cover by produceState<android.graphics.Bitmap?>(null, file) {
        value = file?.let { withContext(Dispatchers.IO) { decodeCover(it, widthPx) } }
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val bitmap = cover
            if (bitmap != null) {
                androidx.compose.foundation.Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Cover of $title",
                    contentScale = ContentScale.Fit,
                    // As wide as fits (small cover images grow too), never taller than the space.
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(0.8f)
                        .aspectRatio(bitmap.width.toFloat() / bitmap.height, matchHeightConstraintsFirst = false)
                        .clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(0.6f).aspectRatio(2f / 3f),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(16.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            chapter?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }
}
