package com.example.noticollector

import android.app.Notification
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.os.BadParcelableException
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@AndroidEntryPoint
class NotificationCollectorService : NotificationListenerService() {
    @Inject lateinit var history: NotificationHistory
    @Inject lateinit var launchStore: NotificationLaunchStore

    override fun onListenerConnected() {
        try {
            activeNotifications?.forEach(::capture)
        } catch (e: Exception) {
            Log.w("NotificationCollector", "Failed to get active notifications", e)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        capture(sbn)
    }

    private fun capture(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        // Ongoing notifications (e.g., media playback, download progress) or group summaries
        if ((notification.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY)) != 0) {
            return
        }
        val context = applicationContext
        storageScope.launch {
            val appName = try {
                val info = context.packageManager.getApplicationInfo(sbn.packageName, 0)
                context.packageManager.getApplicationLabel(info).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                sbn.packageName
            }

            try {
                val app = NotificationApp(sbn.packageName, appName)
                var imageOnlyCandidate: SavedNotification? = null
                val notificationId = history.capture(app, sbn.postTime) {
                    val extras = sbn.notification.extras
                    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                        ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
                    val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.takeIf { it.isNotBlank() }
                        ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                            ?.joinToString("\n")?.takeIf { it.isNotBlank() }
                        ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                    SavedNotification(
                        notificationKey = sbn.key,
                        packageName = sbn.packageName,
                        appName = appName,
                        title = title?.toString().orEmpty(),
                        body = body?.toString().orEmpty(),
                        postedAt = sbn.postTime,
                    ).also { record ->
                        if (record.title.isBlank() && record.body.isBlank()) imageOnlyCandidate = record
                    }
                }
                if (notificationId != null) {
                    launchStore.put(notificationId, sbn.notification.contentIntent)
                }
                if (notificationId == null && imageOnlyCandidate == null) return@launch
                val images = readNotificationImages(context, sbn.notification) ?: return@launch
                if (notificationId != null) {
                    history.savePicture(notificationId, images.picture, images.largeIcon)
                } else {
                    val record = imageOnlyCandidate ?: return@launch
                    val savedId = history.capture(
                        app = app,
                        postedAt = sbn.postTime,
                        picture = images.picture,
                        largeIcon = images.largeIcon,
                    ) { record }
                    if (savedId != null) {
                        launchStore.put(savedId, sbn.notification.contentIntent)
                    }
                }
            } catch (error: SQLiteException) {
                Log.e("NotificationCollector", "Unable to save notification", error)
            } catch (_: BadParcelableException) {
                Log.w("NotificationCollector", "Unable to read notification payload")
            } catch (_: SecurityException) {
                Log.w("NotificationCollector", "Notification image access denied")
            } catch (_: IllegalArgumentException) {
                Log.w("NotificationCollector", "Invalid notification image")
            }
        }
    }

    private companion object {
        val storageScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}
