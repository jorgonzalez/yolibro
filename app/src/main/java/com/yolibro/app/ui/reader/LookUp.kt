package com.yolibro.app.ui.reader

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yolibro.app.YoLibroApp

/**
 * "Look up" in the reader's selection menu ([LookUpWebView]): the selected words go to a
 * dictionary or translation app on the phone, one that takes selected text from any app
 * (Android's PROCESS_TEXT). yolibro asks which one the first time and remembers it;
 * Options can change it ([LookUpOption]).
 */
internal object LookUp {
    /** Longest text sent to look up: a word or a phrase, not a page. */
    const val MAX_CHARS = 300

    /** An app that can look up text: [component] is what's saved in the settings. */
    data class App(val label: String, val component: String)

    private fun intent(text: String) = Intent(Intent.ACTION_PROCESS_TEXT)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)

    /** The apps on the phone that take selected text, by name (yolibro left out). */
    fun apps(context: Context): List<App> {
        val pm = context.packageManager
        return pm.queryIntentActivities(intent(""), PackageManager.MATCH_ALL)
            .map { it.activityInfo }
            .filter { it.exported && it.packageName != context.packageName }
            .map { App(it.loadLabel(pm).toString(), ComponentName(it.packageName, it.name).flattenToString()) }
            .distinctBy { it.component }
            .sortedBy { it.label.lowercase() }
    }

    /** Opens [text] in the app [component]; false if that app is gone. */
    fun open(context: Context, component: String, text: String): Boolean {
        val name = ComponentName.unflattenFromString(component) ?: return false
        return try {
            context.startActivity(intent(text).setComponent(name))
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    /**
     * The selection as `evaluateJavascript` returns it (a JSON string, or "null"), turned
     * into plain text on one line: quotes and escapes undone, spaces collapsed, and cut at
     * [MAX_CHARS].
     */
    fun selectedText(jsResult: String?): String {
        val raw = jsResult?.takeIf { it.length >= 2 && it.startsWith('"') && it.endsWith('"') }
            ?: return ""
        val s = StringBuilder()
        var i = 1
        val end = raw.length - 1
        while (i < end) {
            val c = raw[i]
            if (c != '\\' || i + 1 >= end) {
                s.append(c); i++; continue
            }
            when (val e = raw[i + 1]) {
                'n', 'r', 't', 'f', 'b' -> { s.append(' '); i += 2 }
                'u' -> {
                    val code = raw.substring(i + 2, minOf(i + 6, end)).toIntOrNull(16)
                    if (code != null) { s.append(code.toChar()); i += 6 } else { s.append(e); i += 2 }
                }
                else -> { s.append(e); i += 2 }
            }
        }
        return s.toString().replace(Regex("\\s+"), " ").trim().take(MAX_CHARS).trim()
    }
}

/**
 * Looks up [text] (null: nothing to do) in the saved app, or, when none is saved or it was
 * uninstalled, asks which app to use. [onDone] is called once that's settled.
 */
@Composable
internal fun LookUpHandler(text: String?, onDone: () -> Unit) {
    if (text == null) return
    val context = LocalContext.current
    val settings = remember(context) { (context.applicationContext as YoLibroApp).settings }
    var asking by remember(text) { mutableStateOf<List<LookUp.App>?>(null) }
    LaunchedEffect(text) {
        val saved = settings.lookUpApp.value
        if (saved != null && LookUp.open(context, saved, text)) {
            onDone()
            return@LaunchedEffect
        }
        val apps = LookUp.apps(context)
        if (apps.isEmpty()) {
            Toast.makeText(context, "No dictionary or translation app installed", Toast.LENGTH_LONG).show()
            onDone()
        } else {
            asking = apps
        }
    }
    asking?.let { apps ->
        LookUpPicker(
            title = "Look up “${text.take(40)}” with",
            note = "yolibro will use it from now on. You can change it in Options.",
            apps = apps,
            onPick = { app ->
                settings.setLookUpApp(app.component)
                onDone()
                if (!LookUp.open(context, app.component, text)) settings.setLookUpApp(null)
            },
            onDismiss = onDone,
        )
    }
}

@Composable
private fun LookUpPicker(title: String, note: String?, apps: List<LookUp.App>, onPick: (LookUp.App) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                note?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                apps.forEach { app ->
                    Text(
                        app.label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(app) }
                            .padding(vertical = 14.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Options row: which app "Look up" uses; tapping it lets you pick another. */
@Composable
internal fun LookUpOption() {
    val context = LocalContext.current
    val settings = remember(context) { (context.applicationContext as YoLibroApp).settings }
    val saved by settings.lookUpApp.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    val apps = remember(picking) { LookUp.apps(context) }
    val current = apps.firstOrNull { it.component == saved }?.label
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { picking = true }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text("Look up words with", style = MaterialTheme.typography.bodyLarge)
        Text(
            when {
                apps.isEmpty() -> "No dictionary or translation app installed. Install one (an offline " +
                    "dictionary such as Aard 2 or QuickDic, or a translator), then select a word in a book " +
                    "and tap Look up."
                current != null -> "$current. Select a word in a book and tap Look up."
                else -> "Asked the first time you select a word in a book and tap Look up."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (picking && apps.isNotEmpty()) {
        LookUpPicker(
            title = "Look up words with",
            note = null,
            apps = apps,
            onPick = { settings.setLookUpApp(it.component); picking = false },
            onDismiss = { picking = false },
        )
    }
}
