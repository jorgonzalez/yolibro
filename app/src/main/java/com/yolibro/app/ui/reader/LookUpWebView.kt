package com.yolibro.app.ui.reader

import android.content.Context
import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView

/**
 * A WebView whose text-selection menu starts with "Look up": the selected words go to a
 * dictionary or translation app on the phone (any app that offers itself in Android's
 * selection menu, e.g. a dictionary, Translate or DeepL). yolibro itself stays offline.
 * The selected text is handed to [onLookUp] (see [LookUp]).
 */
internal class LookUpWebView(context: Context) : WebView(context) {
    var onLookUp: (String) -> Unit = {}

    override fun startActionMode(callback: ActionMode.Callback, type: Int): ActionMode? =
        super.startActionMode(LookUpCallback(callback), type)

    override fun startActionMode(callback: ActionMode.Callback): ActionMode? =
        super.startActionMode(LookUpCallback(callback))

    private inner class LookUpCallback(private val inner: ActionMode.Callback) : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            val shown = inner.onCreateActionMode(mode, menu)
            menu.add(Menu.NONE, LOOK_UP_ID, 0, "Look up")
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            return shown
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
            inner.onPrepareActionMode(mode, menu)

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            if (item.itemId != LOOK_UP_ID) return inner.onActionItemClicked(mode, item)
            // Read the selection first: closing the menu clears it.
            evaluateJavascript("window.getSelection().toString()") { result ->
                mode.finish()
                LookUp.selectedText(result).takeIf { it.isNotEmpty() }?.let(onLookUp)
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) = inner.onDestroyActionMode(mode)

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            if (inner is ActionMode.Callback2) inner.onGetContentRect(mode, view, outRect)
            else super.onGetContentRect(mode, view, outRect)
        }
    }

    private companion object {
        const val LOOK_UP_ID = 0x10_0C_0A
    }
}
