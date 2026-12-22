package com.example.noticollector

import android.app.Notification
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import androidx.core.os.BundleCompat
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** 알림 첨부 큰 이미지(BigPicture / 메시지 이미지)의 최대 가로·세로 변 길이(px) */
private const val MAX_PICTURE_EDGE = 1920

/** 알림 우측 썸네일(Large Icon)의 최대 가로·세로 변 길이(px) */
private const val MAX_LARGE_ICON_EDGE = 192

/**
 * 알림에서 추출해 WebP 바이트 배열로 압축한 이미지 묶음.
 *
 * @property picture 본문 하단에 표시되는 첨부 이미지
 * @property largeIcon 알림 우측에 표시되는 썸네일/프로필 이미지
 */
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

/**
 * [Notification]에서 첨부 이미지와 Large Icon을 모두 추출·압축한다.
 * 둘 다 없으면 `null`을 반환한다.
 *
 * @param context `Icon` 및 `ContentResolver` 리소스 로딩에 사용할 [Context]
 * @param notification 이미지를 추출할 원본 안드로이드 [Notification] 객체
 */
internal fun readNotificationImages(context: Context, notification: Notification): NotificationImages? {
    val picture = readNotificationPicture(context, notification)
    val largeIcon = readNotificationLargeIcon(context, notification)
    if (picture == null && largeIcon == null) return null
    return NotificationImages(picture = picture, largeIcon = largeIcon)
}

/**
 * 알림의 BigPicture(`EXTRA_PICTURE`, `EXTRA_PICTURE_ICON`) 또는
 * `MessagingStyle` 마지막 메시지의 이미지 URI를 읽어 WebP 바이트 배열로 인코딩한다.
 *
 * @param context `Icon` 드로어블 및 메시지 이미지 URI 로딩에 사용할 [Context]
 * @param notification 본문 첨부 이미지를 추출할 원본 [Notification] 객체
 */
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

/**
 * 알림의 Large Icon(`getLargeIcon()`, `EXTRA_LARGE_ICON_BIG`, `EXTRA_LARGE_ICON`)을
 * 우선순위대로 조회해 WebP 바이트 배열로 인코딩한다.
 *
 * @param context `Icon` 드로어블 로딩에 사용할 [Context]
 * @param notification 우측 썸네일(Large Icon)을 추출할 원본 [Notification] 객체
 */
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

/**
 * [Bitmap]을 [maxEdge] 이내로 비율 유지 축소한 뒤 품질 85의 WebP 바이트 배열로 압축한다.
 * HARDWARE 비트맵은 압축이 불가능하므로 소프트웨어 `ARGB_8888` 사본으로 변환해 처리한다.
 *
 * @param bitmap WebP로 축소·압축할 원본 [Bitmap]
 * @param maxEdge 압축 결과 이미지의 가로·세로 중 긴 변의 최대 허용 길이(px)
 */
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
    var scaled: Bitmap? = null
    try {
        scaled = if (width == softwareBitmap.width && height == softwareBitmap.height) {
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
    } finally {
        if (scaled != null && scaled !== softwareBitmap) {
            scaled.recycle()
        }
        if (softwareBitmap !== bitmap) {
            softwareBitmap.recycle()
        }
    }
}

/**
 * [Icon] 객체를 [Bitmap]으로 로드한다.
 * URI 기반 아이콘은 OOM 방지를 위해 [ContentResolver.readPicture]로 다운샘플링해 읽고,
 * 고유 크기가 없는 Drawable(`intrinsicWidth <= 0`)은 [maxEdge]를 기본 크기로 사용한다.
 *
 * @param context `ContentResolver` 조회 및 `loadDrawable` 호출에 사용할 [Context]
 * @param maxEdge 디코딩·렌더링 시 제한할 긴 변의 최대 크기(px)
 */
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

/**
 * `content://` URI 이미지를 2단계 디코딩(`inJustDecodeBounds` -> `inSampleSize`)으로
 * 메모리를 절약하며 [Bitmap]으로 읽어온다. 접근 권한 거부나 I/O 오류 시 `null`을 반환한다.
 *
 * @param uri 이미지를 읽어올 `content://` 스킴의 [Uri]
 * @param maxEdge 다운샘플링 배율(`inSampleSize`) 계산에 사용할 목표 최대 변 길이(px)
 */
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

/**
 * 원본 가로·세로 크기를 종횡비를 유지한 채 긴 변이 [maxEdge]를 넘지 않도록 계산한다.
 * 최소 크기는 1×1px을 보장한다.
 *
 * @param width 원본 이미지의 가로 길이(px)
 * @param height 원본 이미지의 세로 길이(px)
 * @param maxEdge 축소 결과의 긴 변 최대 허용 길이(px)
 */
private fun pictureDimensions(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
    val longestEdge = maxOf(width, height)
    val scale = if (longestEdge > maxEdge) maxEdge.toFloat() / longestEdge else 1f
    return (width * scale).roundToInt().coerceAtLeast(1) to
        (height * scale).roundToInt().coerceAtLeast(1)
}

/**
 * 디코딩된 알림 이미지 [Bitmap]을 기기 갤러리(`Pictures/NotiCollector`)에 PNG 파일로 저장한다.
 * Android 10(API 29) 이상에서는 별도 저장소 권한 없이 `MediaStore`의 `IS_PENDING` 흐름으로 안전하게 저장한다.
 *
 * @param context `MediaStore`에 파일을 등록할 `ContentResolver` 조회용 [Context]
 * @param bitmap 갤러리에 PNG 형식으로 저장할 알림 이미지 [Bitmap]
 * @return 저장에 성공하면 `true`, 권한·I/O 오류 등으로 실패하면 `false`
 */
internal fun saveBitmapToGallery(context: Context, bitmap: Bitmap): Boolean {
    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
    val fileName = "NotiCollector_$timestamp.png"
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NotiCollector")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val uri = try {
        resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } ?: return false

    return try {
        val compressed = resolver.openOutputStream(uri)?.use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        } == true
        if (!compressed) {
            resolver.delete(uri, null, null)
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val completed = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, completed, null, null)
        }
        true
    } catch (_: IOException) {
        resolver.delete(uri, null, null)
        false
    } catch (_: SecurityException) {
        resolver.delete(uri, null, null)
        false
    }
}
