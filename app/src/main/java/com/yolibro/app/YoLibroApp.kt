package com.yolibro.app

import android.app.Application
import com.yolibro.app.data.AppDatabase
import com.yolibro.app.data.BookFiles
import com.yolibro.app.data.Library
import com.yolibro.app.kobo.KoboDevice
import com.yolibro.app.kobo.KoboVolumes
import com.yolibro.app.settings.AppSettings
import com.yolibro.app.tts.ArticleSpeaker
import com.yolibro.app.tts.BookPlayer
import com.yolibro.app.tts.ReadAloudService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class YoLibroApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.build(this) }

    /** The app's copies of book files and covers. */
    val bookFiles: BookFiles by lazy { BookFiles(filesDir) }

    val library: Library by lazy { Library(database.books(), bookFiles) }

    /** Choices from the Options screen. */
    val settings: AppSettings by lazy { AppSettings(this) }

    /** The user's Kobo, through the folder they allowed (when plugged in). */
    val kobo: KoboDevice by lazy { KoboDevice(this) { settings.koboFolder.value?.let(android.net.Uri::parse) } }

    /** Whether the Kobo is plugged in right now. */
    val koboVolumes: KoboVolumes by lazy { KoboVolumes(this, kobo, appScope) }

    /** One reader for the whole app, so listening survives moving between screens. */
    val speaker: ArticleSpeaker by lazy {
        ArticleSpeaker(
            this,
            enabledLanguages = { settings.ttsLanguages.value },
            paragraphPauseMs = { settings.paragraphPause.value },
            quoteVoice = { settings.quoteVoice.value },
        )
    }

    /** Reads books aloud, chapter after chapter, saving the place as it goes. */
    val bookPlayer: BookPlayer by lazy {
        BookPlayer(speaker, database, bookFiles, appScope, skipNoteRefs = { !settings.readNoteRefs.value })
    }

    /** For short jobs that must finish even if the screen that started them closes. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // While something is being read, a foreground service keeps it going with the
        // screen off and shows the controls (notification, lock screen).
        // Reading only starts from the app's own screens, so the app is in the
        // foreground then, as Android requires for starting such a service.
        appScope.launch(Dispatchers.Main) {
            speaker.state.map { it.isActive }.distinctUntilChanged().collect { active ->
                if (active) ReadAloudService.start(this@YoLibroApp)
            }
        }
    }
}
