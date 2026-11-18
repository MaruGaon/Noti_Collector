package com.example.noticollector

import android.app.PendingIntent
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

private const val MAX_CACHED_INTENTS = 500

@Singleton
class NotificationLaunchStore @Inject constructor() {
    private val intents: MutableMap<Long, PendingIntent> = Collections.synchronizedMap(
        object : LinkedHashMap<Long, PendingIntent>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, PendingIntent>): Boolean =
                size > MAX_CACHED_INTENTS
        }
    )

    fun put(notificationId: Long, contentIntent: PendingIntent?) {
        if (contentIntent != null) {
            intents[notificationId] = contentIntent
        }
    }

    fun get(notificationId: Long): PendingIntent? = intents[notificationId]

    fun remove(notificationId: Long) {
        intents.remove(notificationId)
    }

    fun clear() {
        intents.clear()
    }
}
