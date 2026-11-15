package com.example.noticollector

import android.app.Notification
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import androidx.core.os.BundleCompat
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.roundToInt

private const val MAX_PICTURE_EDGE = 768

internal fun readNotificationPicture(context: Context, notification: Notification): ByteArray? {
    val extras = notification.extras
    val picture = BundleCompat.getParcelable(extras, Notification.EXTRA_PICTURE, Bitmap::class.java)
        ?: BundleCompat.getParcelable(extras, NotificationCompat.EXTRA_PICTURE_ICON, Icon::class.java)
            ?.readPicture(context)
        ?: NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            ?.messages?.lastOrNull()
            ?.takeIf { it.dataMimeType?.startsWith("image/", ignoreCase = true) == true }
            ?.dataUri?.let { context.contentResolver.readPicture(it) }
        ?: return null

    val (width, height) = pictureDimensions(picture.width, picture.height)
    val softwareBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        picture.config == Bitmap.Config.HARDWARE
    ) {
        picture.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        picture
    }
    val scaled = if (width == softwareBitmap.width && height == softwareBitmap.height) {
        softwareBitmap
    } else {
        softwareBitmap.scale(width, height)
    }
    @Suppress("DEPRECATION")
    val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Bitmap.CompressFormat.WEBP_LOSSY
    } else {
        Bitmap.CompressFormat.WEBP
    }
    return ByteArrayOutputStream().use { output ->
        if (scaled.compress(format, 85, output)) output.toByteArray() else null
    }
}

private fun Icon.readPicture(context: Context): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        (type == Icon.TYPE_URI || type == Icon.TYPE_URI_ADAPTIVE_BITMAP)
    ) {
        return context.contentResolver.readPicture(uri)
    }
    val drawable = loadDrawable(context) ?: return null
    if (drawable is BitmapDrawable) return drawable.bitmap
    val (width, height) = pictureDimensions(drawable.intrinsicWidth, drawable.intrinsicHeight)
    return drawable.toBitmap(width, height)
}

private fun ContentResolver.readPicture(uri: Uri): Bitmap? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val longestEdge = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longestEdge / sample > MAX_PICTURE_EDGE * 2) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

private fun pictureDimensions(width: Int, height: Int): Pair<Int, Int> {
    val longestEdge = maxOf(width, height)
    val scale = if (longestEdge > MAX_PICTURE_EDGE) MAX_PICTURE_EDGE.toFloat() / longestEdge else 1f
    return (width * scale).roundToInt().coerceAtLeast(1) to
        (height * scale).roundToInt().coerceAtLeast(1)
}
