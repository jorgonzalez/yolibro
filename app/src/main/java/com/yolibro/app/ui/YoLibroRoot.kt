package com.yolibro.app.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.StateFlow
import com.yolibro.app.ui.shell.NowPlayingBar
import com.yolibro.app.tts.ArticleSpeaker
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.yolibro.app.YoLibroApp
import com.yolibro.app.tts.TtsLanguages
import com.yolibro.app.ui.kobo.KoboScreen
import com.yolibro.app.ui.library.LibraryScreen
import com.yolibro.app.ui.options.OptionsScreen
import com.yolibro.app.ui.reader.BookReaderScreen
import com.yolibro.app.ui.reader.BookReaderViewModel

private const val ROUTE_LIBRARY = "library"
private const val ROUTE_OPTIONS = "options"
private const val ROUTE_KOBO = "kobo"
private const val ROUTE_READER = "book/{${BookReaderViewModel.ARG_BOOK_ID}}"

private fun readerRoute(bookId: Long) = "book/$bookId"

/** The app's screens: the library, a book being read, and Options. */
@Composable
fun YoLibroRoot(incoming: StateFlow<List<Uri>>, onIncomingTaken: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as YoLibroApp }
    val navController = rememberNavController()

    // A book opened with yolibro while another screen is showing: back to the library,
    // which adds it (and then opens it).
    val pending by incoming.collectAsStateWithLifecycle()
    LaunchedEffect(pending) {
        if (pending.isNotEmpty()) navController.popBackStack(ROUTE_LIBRARY, inclusive = false)
    }

    NavHost(navController = navController, startDestination = ROUTE_LIBRARY) {
        composable(ROUTE_LIBRARY) {
            val koboPlugged by app.koboVolumes.plugged.collectAsStateWithLifecycle()
            // Older Android doesn't say when drives come and go: look again on coming back.
            LifecycleResumeEffect(Unit) {
                app.koboVolumes.refresh()
                onPauseOrDispose { }
            }
            val speech by app.speaker.state.collectAsStateWithLifecycle()
            val rate by app.speaker.rate.collectAsStateWithLifecycle()
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    val newBooks by incoming.collectAsStateWithLifecycle()
                    LibraryScreen(
                        onOpenBook = { navController.navigate(readerRoute(it.id)) },
                        onOpenBookId = { navController.navigate(readerRoute(it)) },
                        onOpenOptions = { navController.navigate(ROUTE_OPTIONS) },
                        onOpenKobo = { navController.navigate(ROUTE_KOBO) },
                        koboConnected = koboPlugged,
                        incoming = newBooks,
                        onIncomingTaken = onIncomingTaken,
                    )
                }
                // While a book is read aloud: what's playing, with its controls.
                if (speech.isActive) {
                    val languages = remember(speech.language) {
                        app.speaker.readingLanguages().mapNotNull { TtsLanguages.byId(it) }
                    }
                    Box(Modifier.navigationBarsPadding()) {
                        NowPlayingBar(
                            state = speech,
                            rate = rate,
                            onSlower = { app.speaker.slower() },
                            onFaster = { app.speaker.faster() },
                            languages = languages,
                            onSetLanguage = { app.speaker.setLanguage(it) },
                            onOpen = { speech.articleId?.let { navController.navigate(readerRoute(it)) } },
                            onPlayPause = {
                                if (speech.status == ArticleSpeaker.Status.PAUSED) app.speaker.resume() else app.speaker.pause()
                            },
                            onStop = { app.speaker.stop() },
                        )
                    }
                }
            }
        }

        composable(
            ROUTE_READER,
            arguments = listOf(navArgument(BookReaderViewModel.ARG_BOOK_ID) { type = NavType.LongType }),
        ) {
            BookReaderScreen(onBack = { navController.popBackStack() })
        }

        composable(ROUTE_KOBO) {
            KoboScreen(onBack = { navController.popBackStack() })
        }

        composable(ROUTE_OPTIONS) {
            val settings = app.settings
            val textZoom by settings.textZoom.collectAsStateWithLifecycle()
            val ttsLanguages by settings.ttsLanguages.collectAsStateWithLifecycle()
            val paragraphPause by settings.paragraphPause.collectAsStateWithLifecycle()
            val progressScope by settings.progressScope.collectAsStateWithLifecycle()
            val bookBar by settings.bookBar.collectAsStateWithLifecycle()
            val coverWhileListening by settings.coverWhileListening.collectAsStateWithLifecycle()
            val koboWrite by settings.koboWrite.collectAsStateWithLifecycle()
            val readNoteRefs by settings.readNoteRefs.collectAsStateWithLifecycle()
            val quoteVoice by settings.quoteVoice.collectAsStateWithLifecycle()
            val readerTheme by settings.readerTheme.collectAsStateWithLifecycle()
            val readerFont by settings.readerFont.collectAsStateWithLifecycle()
            val lineSpacing by settings.lineSpacing.collectAsStateWithLifecycle()
            val voices by app.speaker.voices.collectAsStateWithLifecycle()
            // Asked again on every return, e.g. after adding voices in Android settings.
            LifecycleResumeEffect(Unit) {
                app.speaker.checkVoices()
                onPauseOrDispose { }
            }
            OptionsScreen(
                voices = voices?.let { ids -> TtsLanguages.ALL.filter { it.id in ids } },
                enabledLanguages = ttsLanguages,
                onSetLanguage = settings::setTtsLanguage,
                paragraphPause = paragraphPause,
                onSetParagraphPause = settings::setParagraphPause,
                progressScope = progressScope,
                onSetProgressScope = settings::setProgressScope,
                bookBar = bookBar,
                onSetBookBar = settings::setBookBar,
                coverWhileListening = coverWhileListening,
                onSetCoverWhileListening = settings::setCoverWhileListening,
                koboWrite = koboWrite,
                onSetKoboWrite = settings::setKoboWrite,
                readNoteRefs = readNoteRefs,
                onSetReadNoteRefs = settings::setReadNoteRefs,
                quoteVoice = quoteVoice,
                onSetQuoteVoice = settings::setQuoteVoice,
                readerTheme = readerTheme,
                onSetReaderTheme = settings::setReaderTheme,
                readerFont = readerFont,
                onSetReaderFont = settings::setReaderFont,
                lineSpacing = lineSpacing,
                onSetLineSpacing = settings::setLineSpacing,
                textZoom = textZoom,
                onSetTextZoom = settings::setTextZoom,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
