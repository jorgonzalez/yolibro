package com.yolibro.app.kobo

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Whether a Kobo is plugged in right now: a USB drive named like one ("KOBOeReader"),
 * or the folder allowed before is reachable. Android 11 and later say when drives come
 * and go; [refresh] also checks (on coming back to the app).
 */
class KoboVolumes(context: Context, private val device: KoboDevice, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    private val storage = appContext.getSystemService(StorageManager::class.java)

    private val _plugged = MutableStateFlow(false)
    val plugged: StateFlow<Boolean> = _plugged.asStateFlow()

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            storage.registerStorageVolumeCallback(appContext.mainExecutor, Changes())
        }
        refresh()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private inner class Changes : StorageManager.StorageVolumeCallback() {
        override fun onStateChanged(volume: StorageVolume) = refresh()
    }

    fun refresh() {
        scope.launch(Dispatchers.IO) { _plugged.value = volume() != null || device.isKobo() }
    }

    /** The plugged-in drive that looks like a Kobo, if any. */
    fun volume(): StorageVolume? = storage.storageVolumes.firstOrNull {
        it.isRemovable && it.state == Environment.MEDIA_MOUNTED &&
            it.getDescription(appContext).contains("kobo", ignoreCase = true)
    }

    /**
     * The folder picker opened right at the Kobo's top folder (so it's only "Use this
     * folder" and "Allow"); null when no Kobo drive is seen or Android is too old for it.
     */
    fun pickerAtKobo(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return volume()?.createOpenDocumentTreeIntent()
    }
}
