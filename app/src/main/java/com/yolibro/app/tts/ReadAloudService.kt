package com.yolibro.app.tts

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import com.yolibro.app.data.decodeCover
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.yolibro.app.MainActivity
import com.yolibro.app.R
import com.yolibro.app.YoLibroApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps read-aloud going with the screen off or the app in the background.
 *
 * A foreground service (type mediaPlayback) stops Android from freezing or closing the
 * app mid-article. It shows a notification with the article and Pause/Resume and Stop,
 * linked to a media session, so Android shows it as a media card in the notification
 * panel and on the lock screen. It also pauses for calls and other audio (resuming
 * after a short interruption) and when headphones are unplugged.
 *
 * Headset/earbud buttons don't reach the session yet: Android sends them to the app it
 * sees playing audio, and the sound comes from the speech engine's own process. That
 * changes once the app plays the synthesized audio itself.
 *
 * Started by [start] when reading begins; stops itself when reading ends.
 */
class ReadAloudService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val speaker by lazy { (application as YoLibroApp).speaker }
    private val player by lazy { (application as YoLibroApp).bookPlayer }
    private val settings by lazy { (application as YoLibroApp).settings }
    private lateinit var session: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus = false
    /** Paused by a short interruption (e.g. a notification sound or a call), not the user. */
    private var pausedForInterruption = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var noisyRegistered = false
    private var inForeground = false

    /** What the notification and the session's metadata last showed (see [render]). */
    private var lastShown: List<Any?>? = null
    private var lastDescribed: List<Any?>? = null

    /** The cover shown on the lock screen and in the notification, for the book [coverBookId]. */
    private var coverBookId: Long? = null
    private var cover: android.graphics.Bitmap? = null

    private fun coverFor(bookId: Long): android.graphics.Bitmap? {
        if (bookId != coverBookId) {
            coverBookId = bookId
            cover = player.coverFile(bookId)?.let { decodeCover(it, COVER_PX) }
        }
        return cover
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        createChannel()
        session = MediaSessionCompat(this, "yolibro").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = userResume()
                override fun onPause() = userPause()
                override fun onStop() = speaker.stop()
                override fun onFastForward() = speaker.faster()
                override fun onRewind() = speaker.slower()
                override fun onSkipToNext() = speaker.nextSentence()
                override fun onSkipToPrevious() = speaker.previousSentence()
                override fun onSeekTo(pos: Long) {
                    player.seekTo(settings.progressScope.value, SpokenTime.chars(pos, speaker.rate.value))
                }

                override fun onCustomAction(action: String?, extras: android.os.Bundle?) {
                    when (action) {
                        CUSTOM_PARAGRAPH_BACK -> speaker.previousParagraph()
                        CUSTOM_PARAGRAPH_NEXT -> speaker.nextParagraph()
                    }
                }
            })
            setSessionActivity(openAppIntent())
            isActive = true
        }
        scope.launch {
            speaker.state
                // The state changes on every word (for following the text); the
                // notification and progress bar only need each paragraph (Android moves
                // the bar on by itself in between).
                .map { it.copy(paragraphProgress = 0f, paragraphOffset = 0, charsDone = 0) }
                .distinctUntilChanged()
                .combine(speaker.rate) { s, r -> s to r }
                .combine(settings.progressScope) { sr, _ -> sr }
                .collect { (s, rate) -> render(s, rate) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must go to the foreground right away, whatever the action.
        render(speaker.state.value, speaker.rate.value)
        when (intent?.action) {
            ACTION_PAUSE -> userPause()
            ACTION_RESUME -> userResume()
            ACTION_STOP -> speaker.stop()
            ACTION_PREVIOUS -> speaker.previousSentence()
            ACTION_NEXT -> speaker.nextSentence()
            ACTION_PARAGRAPH_BACK -> speaker.previousParagraph()
            ACTION_PARAGRAPH_NEXT -> speaker.nextParagraph()
        }
        return START_NOT_STICKY
    }

    private fun userPause() {
        pausedForInterruption = false
        speaker.pause()
    }

    private fun userResume() {
        pausedForInterruption = false
        speaker.resume()
    }

    private fun render(s: ArticleSpeaker.State, rate: Float) {
        if (!s.isActive) {
            // Android requires startForeground() after startForegroundService(), even if
            // reading already ended in the meantime.
            if (!inForeground) goForeground(placeholder())
            finish()
            return
        }
        val speaking = s.status != ArticleSpeaker.Status.PAUSED
        if (speaking) {
            requestFocus()
            acquireWakeLock()
            registerNoisy()
        } else {
            releaseWakeLock()
        }

        val progress = player.progress(settings.progressScope.value)
        val duration = progress?.let { SpokenTime.millis(it.total, rate) }
        val art = s.articleId?.let { coverFor(it) }
        // Under the title on the lock screen: the chapter and the time left in it ("Chapter
        // 3 · 12 min left"), rather than its number. [s] has its counts zeroed (see
        // onCreate), so the place comes from the speaker; checked at each paragraph, the
        // metadata changes only when the minutes do.
        val live = speaker.state.value
        val chapterLeft = SpokenTime.leftLabel(SpokenTime.millis(live.charsTotal - live.charsDone, rate))
        val artist = player.chapterName()?.let { name -> listOf(name, chapterLeft).filter { it.isNotBlank() }.joinToString(" · ") }
            ?: s.subtitle ?: getString(R.string.app_name)
        val described = listOf(s.title, artist, duration, art)
        if (described != lastDescribed) {
            lastDescribed = described
            session.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, s.title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
                    // An estimated length, so Android shows a progress bar (chapter or book,
                    // as chosen in Options) that can be dragged.
                    .apply { duration?.let { putLong(MediaMetadataCompat.METADATA_KEY_DURATION, it) } }
                    // The book's cover as the lock screen's and media card's picture.
                    .apply { art?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) } }
                    .build()
            )
        }
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_REWIND or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO
                )
                // Android 13+ builds the lock-screen / panel player from the session: play/pause,
                // previous/next (sentences here) and up to two custom actions (paragraphs).
                .addCustomAction(
                    PlaybackStateCompat.CustomAction.Builder(CUSTOM_PARAGRAPH_BACK, "Back a paragraph", R.drawable.ic_paragraph_back).build()
                )
                .addCustomAction(
                    PlaybackStateCompat.CustomAction.Builder(CUSTOM_PARAGRAPH_NEXT, "Next paragraph", R.drawable.ic_paragraph_next).build()
                )
                .setState(
                    if (speaking) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    progress?.let { SpokenTime.millis(it.done, rate) } ?: PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                    // Times are already at the voice's speed: the bar moves in real time.
                    if (speaking) 1f else 0f,
                )
                .build()
        )

        // The notification only shows title, chapter, playing/paused and speed: post it
        // again only when one of those changes (the progress position travels in the
        // session state above). Re-posting at every paragraph woke the system hundreds of
        // times an hour.
        val shown = listOf(s.title, s.subtitle, speaking, rate, art)
        if (inForeground && shown == lastShown) return
        lastShown = shown

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_read_aloud)
            .setContentTitle(s.title)
            .setLargeIcon(art)
            .setContentText(
                listOfNotNull(s.subtitle, if (speaking) null else "Paused", SpeechRate.label(rate)).joinToString(" · ")
            )
            .setContentIntent(openAppIntent())
            .setDeleteIntent(serviceIntent(ACTION_STOP))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(speaking)
            // Older Android shows these notification actions instead: « ⏮ ⏯ ⏭ » (stop: swipe
            // the paused notification away, or from the app).
            .addAction(
                NotificationCompat.Action(R.drawable.ic_paragraph_back, "Back a paragraph", serviceIntent(ACTION_PARAGRAPH_BACK))
            )
            .addAction(
                NotificationCompat.Action(R.drawable.ic_skip_previous, "Back a sentence", serviceIntent(ACTION_PREVIOUS))
            )
            .addAction(
                if (speaking) {
                    NotificationCompat.Action(R.drawable.ic_pause, "Pause", serviceIntent(ACTION_PAUSE))
                } else {
                    NotificationCompat.Action(R.drawable.ic_play, "Resume", serviceIntent(ACTION_RESUME))
                }
            )
            .addAction(NotificationCompat.Action(R.drawable.ic_skip_next, "Next sentence", serviceIntent(ACTION_NEXT)))
            .addAction(
                NotificationCompat.Action(R.drawable.ic_paragraph_next, "Next paragraph", serviceIntent(ACTION_PARAGRAPH_NEXT))
            )
            .setStyle(
                MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3)
            )
            .build()

        if (!inForeground) {
            goForeground(notification)
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun goForeground(notification: android.app.Notification) {
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            },
        )
        inForeground = true
    }

    private fun placeholder() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_read_aloud)
        .setContentTitle("Read aloud")
        .setSilent(true)
        .build()

    /** Reading ended (finished, stopped or failed): release everything and go away. */
    private fun finish() {
        releaseWakeLock()
        abandonFocus()
        unregisterNoisy()
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        abandonFocus()
        unregisterNoisy()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    /** Swiping the app away from recent apps ends reading too. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        speaker.stop()
        super.onTaskRemoved(rootIntent)
    }

    // --- Audio focus: other apps and calls ---

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                // Another app started playing: stop competing, the user resumes by hand.
                hasFocus = false
                pausedForInterruption = false
                speaker.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // A call, a navigation prompt, a notification sound: pause, then continue.
                // (Ducking speech would make it hard to follow, so pause for those too.)
                if (speaker.state.value.status == ArticleSpeaker.Status.SPEAKING) {
                    pausedForInterruption = true
                    speaker.pause()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (pausedForInterruption) {
                    pausedForInterruption = false
                    speaker.resume()
                }
            }
        }
    }

    private fun requestFocus() {
        if (hasFocus) return
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
            .also { focusRequest = it }
        hasFocus = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        hasFocus = false
        pausedForInterruption = false
    }

    // --- Headphones unplugged / Bluetooth disconnected ---

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) userPause()
        }
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        ContextCompat.registerReceiver(
            this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        unregisterReceiver(noisyReceiver)
        noisyRegistered = false
    }

    // --- Keep the CPU awake while speaking (the screen may be off) ---

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val lock = wakeLock ?: (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yolibro:read-aloud")
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        lock.acquire(MAX_WAKE_MS)
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
    }

    // --- Notification plumbing ---

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Read aloud", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Controls for the article being read aloud"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun serviceIntent(action: String): PendingIntent = PendingIntent.getService(
        this, action.hashCode(),
        Intent(this, ReadAloudService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL_ID = "read_aloud"
        private const val NOTIFICATION_ID = 1
        /** Width the cover is decoded at for the lock screen: sharp enough, small enough to pass to Android. */
        private const val COVER_PX = 512
        private const val ACTION_PAUSE = "com.yolibro.app.tts.PAUSE"
        private const val ACTION_RESUME = "com.yolibro.app.tts.RESUME"
        private const val ACTION_STOP = "com.yolibro.app.tts.STOP"
        private const val ACTION_PREVIOUS = "com.yolibro.app.tts.PREVIOUS"
        private const val ACTION_NEXT = "com.yolibro.app.tts.NEXT"
        private const val ACTION_PARAGRAPH_BACK = "com.yolibro.app.tts.PARAGRAPH_BACK"
        private const val ACTION_PARAGRAPH_NEXT = "com.yolibro.app.tts.PARAGRAPH_NEXT"
        private const val CUSTOM_PARAGRAPH_BACK = "paragraph_back"
        private const val CUSTOM_PARAGRAPH_NEXT = "paragraph_next"
        /** Safety net: a very long article at slow speed still fits in this. */
        private const val MAX_WAKE_MS = 3 * 60 * 60 * 1000L

        /** Starts the service; call when reading starts (the app is in the foreground then). */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ReadAloudService::class.java))
        }
    }
}
