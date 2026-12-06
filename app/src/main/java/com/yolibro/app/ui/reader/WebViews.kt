package com.yolibro.app.ui.reader

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yolibro.app.YoLibroApp
import com.yolibro.app.settings.ReaderLook
import java.util.Locale
import kotlin.math.abs

/** Where reading aloud is in the page shown: see [ArticleHtml.READ_FUNCTION]. */
internal data class ReadingSpot(val paragraph: Int, val progress: Float)

/**
 * Our own dark-styled HTML (a book chapter). Tapping a link calls
 * [onLinkClick] instead of navigating inside the view.
 *
 * While the article is read aloud, [reading] says where: that paragraph is
 * highlighted and, with [follow], kept in view. Dragging the page calls [onUserScroll]
 * (so the screen can stop following). JavaScript is on only for that: [ArticleHtml]
 * strips the article's own scripts.
 *
 * [onDoubleTap], when set, is called on a double tap anywhere on the page.
 *
 * Text is shown at the size chosen in Options; changing it doesn't reload the page or
 * lose the place (see [ArticleHtml.STYLE_TOKEN]).
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun ArticleWebView(
    html: String,
    baseUrl: String,
    onLinkClick: (String) -> Unit,
    reading: ReadingSpot? = null,
    follow: Boolean = true,
    onUserScroll: () -> Unit = {},
    onDoubleTap: (() -> Unit)? = null,
    /** Answers the page's requests (images of a book); null lets the WebView load them. */
    resources: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    /**
     * Told the paragraph at the top of the screen (see [ArticleHtml.TOP_FUNCTION]) when it
     * every [TOP_POLL_MS] while the screen is in use; also once when
     * the screen is left.
     */
    onTopParagraph: ((Int) -> Unit)? = null,
) {
    val linkHandler by rememberUpdatedState(onLinkClick)
    val resourceHandler by rememberUpdatedState(resources)
    val userScroll by rememberUpdatedState(onUserScroll)
    val doubleTap by rememberUpdatedState(onDoubleTap)
    // Survives recompositions: whether the page has loaded, and the last call made.
    val js = remember { ReadingScript() }
    val context = LocalContext.current
    val appSettings = remember(context) { (context.applicationContext as YoLibroApp).settings }
    val look by appSettings.readerLook.collectAsStateWithLifecycle()
    val viewRef = remember { arrayOfNulls<WebView>(1) }
    val topHandler by rememberUpdatedState(onTopParagraph)
    var lookingUp by remember { mutableStateOf<String?>(null) }
    LookUpHandler(lookingUp) { lookingUp = null }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (onTopParagraph != null) {
        LaunchedEffect(Unit) {
            // Reported every time; the receiver ignores repeats (a new page can repeat a number).
            fun check() {
                val view = viewRef[0] ?: return
                if (!js.loaded) return
                view.evaluateJavascript("${ArticleHtml.TOP_FUNCTION}()") { result ->
                    val n = result?.trim('"')?.toIntOrNull() ?: return@evaluateJavascript
                    if (n >= 0 && js.loaded) topHandler?.invoke(n)
                }
            }
            try {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    try {
                        while (true) {
                            delay(TOP_POLL_MS)
                            check()
                        }
                    } finally {
                        check() // leaving the screen (or the app): one last look
                    }
                }
            } finally {
                check()
            }
        }
    }
    AndroidView(
        factory = { ctx ->
            LookUpWebView(ctx).apply {
                viewRef[0] = this
                onLookUp = { lookingUp = it }
                setBackgroundColor(look.theme.backgroundArgb.toInt())
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                // With double tap on, a link opens only once it's clear the tap wasn't the
                // first of a double tap (which does something else).
                var pendingLink: Runnable? = null
                var doubleTappedAt = 0L
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url.toString()
                        if (doubleTap == null) {
                            linkHandler(url)
                        } else if (SystemClock.uptimeMillis() - doubleTappedAt > LINK_AFTER_DOUBLE_TAP_MS) {
                            // (The second tap of a double tap on a link also "clicks" it: ignored.)
                            pendingLink?.let(view::removeCallbacks)
                            pendingLink = Runnable { pendingLink = null; linkHandler(url) }
                                .also { view.postDelayed(it, ViewConfiguration.getDoubleTapTimeout().toLong()) }
                        }
                        return true
                    }

                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        resourceHandler?.invoke(request)

                    override fun onPageFinished(view: WebView, url: String?) {
                        // The size may have changed while the page was loading.
                        view.evaluateJavascript(js.look.script(), null)
                        js.loaded = true
                        js.applied = null
                        js.apply(view)
                    }
                }
                val slop = ViewConfiguration.get(ctx).scaledTouchSlop
                var downY = 0f
                var dragging = false
                val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        val action = doubleTap ?: return false
                        pendingLink?.let(::removeCallbacks)
                        pendingLink = null
                        doubleTappedAt = SystemClock.uptimeMillis()
                        action()
                        return true
                    }
                })
                setOnTouchListener { _, e ->
                    gestures.onTouchEvent(e)
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = e.y
                            dragging = false
                        }
                        MotionEvent.ACTION_MOVE -> if (!dragging && abs(e.y - downY) > slop) {
                            dragging = true
                            userScroll()
                        }
                    }
                    false // the WebView still handles the touch
                }
            }
        },
        update = { view ->
            if (js.look != look) {
                js.look = look
                view.setBackgroundColor(look.theme.backgroundArgb.toInt())
                if (js.loaded) view.evaluateJavascript(look.script(), null)
            }
            // Reload only when the content really changed (e.g. not when saving),
            // so the scroll position is kept.
            if (view.tag != html) {
                view.tag = html
                js.loaded = false
                val page = html.replace(ArticleHtml.STYLE_TOKEN, look.inlineStyle())
                view.loadDataWithBaseURL(baseUrl, page, "text/html", "utf-8", null)
            }
            js.wanted = reading?.let {
                "${ArticleHtml.READ_FUNCTION}(${it.paragraph}, ${"%.3f".format(Locale.ROOT, it.progress)}, $follow)"
            } ?: "${ArticleHtml.READ_FUNCTION}(-1, 0, false)"
            js.apply(view)
        },
        onRelease = {
            viewRef[0] = null
            it.destroy()
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** How often the reading place is checked while a book is on screen. */
private const val TOP_POLL_MS = 700L

/** Link clicks this soon after a double tap belong to it, not to the link. */
private const val LINK_AFTER_DOUBLE_TAP_MS = 600L

/** The latest reading-position call for the page, sent once the page has loaded. */
private class ReadingScript {
    var loaded = false

    /** The look (text size, colours, font, spacing) the page shows. */
    var look = ReaderLook()
    var wanted: String? = null
    var applied: String? = null

    fun apply(view: WebView) {
        val call = wanted ?: return
        if (!loaded || call == applied) return
        applied = call
        view.evaluateJavascript(call, null)
    }
}

internal fun openExternal(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        // No browser or app can handle it; nothing useful to do.
    }
}
