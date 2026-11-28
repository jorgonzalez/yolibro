package com.yolibro.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.yolibro.app.YoLibroApp
import com.yolibro.app.tts.TtsLanguages
import com.yolibro.app.ui.library.LibraryScreen
import com.yolibro.app.ui.options.OptionsScreen

private const val ROUTE_LIBRARY = "library"
private const val ROUTE_OPTIONS = "options"

/** The app's screens: the library, and Options. */
@Composable
fun YoLibroRoot() {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as YoLibroApp }
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = ROUTE_LIBRARY) {
        composable(ROUTE_LIBRARY) {
            LibraryScreen(
                onOpenBook = null, // the reader comes in the next stage
                onOpenOptions = { navController.navigate(ROUTE_OPTIONS) },
            )
        }

        composable(ROUTE_OPTIONS) {
            val settings = app.settings
            val textZoom by settings.textZoom.collectAsStateWithLifecycle()
            val ttsLanguages by settings.ttsLanguages.collectAsStateWithLifecycle()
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
                textZoom = textZoom,
                onSetTextZoom = settings::setTextZoom,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
