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
private const val MAX_LARGE_ICON_EDGE = 192

internal data class NotificationImages(
    val picture: ByteArray? = null,
    val largeIcon: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as NotificationImages

        if (!picture.contentEquals(other.picture)) return false
        if (!largeIcon.contentEquals(other.largeIcon)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = picture?.contentHashCode() ?: 0
        result = 31 * result + (largeIcon?.contentHashCode() ?: 0)
        return result
    }
}

internal fun readNotificationImages(context: Context, notification: Notification): NotificationImages? {
    val picture = readNotificationPicture(context, notification)
    val largeIcon = readNotificationLargeIcon(context, notification)
    if (picture == null && largeIcon == null) return null
    return NotificationImages(picture = picture, largeIcon = largeIcon)
}

internal fun readNotificationPicture(context: Context, notification: Notification): ByteArray? {
    val extras = notification.extras
    val picture = BundleCompat.getParcelable(extras, Notification.EXTRA_PICTURE, Bitmap::class.java)
        ?: BundleCompat.getParcelable(extras, NotificationCompat.EXTRA_PICTURE_ICON, Icon::class.java)
            ?.readPicture(context, MAX_PICTURE_EDGE)
        ?: NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            ?.messages?.lastOrNull()
            ?.takeIf { it.dataMimeType?.startsWith("image/", ignoreCase = true) == true }
            ?.dataUri?.let { context.contentResolver.readPicture(it, MAX_PICTURE_EDGE) }
        ?: return null

    return encodeBitmap(picture, MAX_PICTURE_EDGE)
}

internal fun readNotificationLargeIcon(context: Context, notification: Notification): ByteArray? {
    val extras = notification.extras
    @Suppress("DEPRECATION")
    val iconBitmap = notification.getLargeIcon()?.readPicture(context, MAX_LARGE_ICON_EDGE)
        ?: BundleCompat.getParcelable(extras, Notification.EXTRA_LARGE_ICON_BIG, Icon::class.java)
            ?.readPicture(context, MAX_LARGE_ICON_EDGE)
        ?: BundleCompat.getParcelable(extras, Notification.EXTRA_LARGE_ICON_BIG, Bitmap::class.java)
        ?: BundleCompat.getParcelable(extras, Notification.EXTRA_LARGE_ICON, Icon::class.java)
            ?.readPicture(context, MAX_LARGE_ICON_EDGE)
        ?: BundleCompat.getParcelable(extras, Notification.EXTRA_LARGE_ICON, Bitmap::class.java)
        ?: return null

    return encodeBitmap(iconBitmap, MAX_LARGE_ICON_EDGE)
}

private fun encodeBitmap(bitmap: Bitmap, maxEdge: Int): ByteArray? {
    if (bitmap.width <= 0 || bitmap.height <= 0) return null
    val (width, height) = pictureDimensions(bitmap.width, bitmap.height, maxEdge)
    val softwareBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        bitmap.config == Bitmap.Config.HARDWARE
    ) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else {
        bitmap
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

private fun Icon.readPicture(context: Context, maxEdge: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        (type == Icon.TYPE_URI || type == Icon.TYPE_URI_ADAPTIVE_BITMAP)
    ) {
        return context.contentResolver.readPicture(uri, maxEdge)
    }
    val drawable = loadDrawable(context) ?: return null
    if (drawable is BitmapDrawable) return drawable.bitmap
    val intrinsicWidth = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxEdge
    val intrinsicHeight = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxEdge
    val (width, height) = pictureDimensions(intrinsicWidth, intrinsicHeight, maxEdge)
    return drawable.toBitmap(width, height)
}

private fun ContentResolver.readPicture(uri: Uri, maxEdge: Int): Bitmap? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val longestEdge = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longestEdge / sample > maxEdge * 2) {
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

private fun pictureDimensions(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
    val longestEdge = maxOf(width, height)
    val scale = if (longestEdge > maxEdge) maxEdge.toFloat() / longestEdge else 1f
    return (width * scale).roundToInt().coerceAtLeast(1) to
        (height * scale).roundToInt().coerceAtLeast(1)
}
