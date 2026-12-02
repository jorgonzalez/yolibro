package com.yolibro.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Decodes the cover [file] scaled down to about [widthPx] wide (covers can be several MB), or null. */
fun decodeCover(file: File, widthPx: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= widthPx) sample *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
} catch (e: Exception) {
    null
}
