package com.qwikshot.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * QwiKSnap bits shared by the dashboard (src/main) and CaptureActivity (src/snap):
 * which permissions the camera needs and how photos are named.
 */
object SnapPhotos {

    /** Album (DCIM/QwiKSnap) the photos are saved in. */
    const val ALBUM = "QwiKSnap"

    /**
     * The camera, plus storage on Android 9: before Android 10 an app needs
     * WRITE_EXTERNAL_STORAGE to add a photo to the shared gallery.
     */
    val requiredPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            arrayOf(Manifest.permission.CAMERA)
        }

    fun missingPermissions(context: Context): Array<String> = requiredPermissions
        .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        .toTypedArray()

    fun hasPermissions(context: Context): Boolean = missingPermissions(context).isEmpty()

    /**
     * The same MM.DD_Subject_HHMMSS pattern the "Name my files" routine uses for
     * pictures with no readable content, e.g. `11.08_Photo_181530`. Phone-local
     * time; the seconds keep burst shots unique and in order.
     */
    fun baseName(timeMillis: Long): String =
        SimpleDateFormat("MM.dd'_Photo_'HHmmss", Locale.US).format(Date(timeMillis))

    fun fileName(timeMillis: Long): String = "${baseName(timeMillis)}.jpg"
}
