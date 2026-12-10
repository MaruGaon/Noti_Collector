package com.example.noticollector

import android.app.PendingIntent
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/** 메모리에 보관할 최대 PendingIntent 개수 (LRU 방식으로 초과 시 가장 오래된 항목 제거) */
private const val MAX_CACHED_INTENTS = 500

/**
 * 수집된 알림의 원본 클릭 동작([PendingIntent])을 메모리에 임시 보관하는 싱글톤 저장소.
 *
 * [PendingIntent]는 DB에 직렬화해 저장할 수 없으므로 앱 프로세스가 살아 있는 동안
 * 알림 ID([Long])와 매핑해 두고, 사용자가 알림 카드를 탭했을 때 원본 화면으로 이동하는 데 사용한다.
 */
@Singleton
class NotificationLaunchStore @Inject constructor() {
    /** 캐시 항목: 패키지명별 일괄 정리를 위해 `packageName`과 `PendingIntent`를 함께 보관한다. */
    private data class LaunchEntry(
        val packageName: String,
        val contentIntent: PendingIntent,
    )

    /**
     * 알림 ID를 키로 [LaunchEntry]를 저장하는 스레드 안전 LRU 맵.
     * accessOrder = true 설정으로 최근 조회된 항목이 유지되고, [MAX_CACHED_INTENTS]를 초과하면
     * 가장 오래 사용되지 않은 항목부터 자동 제거된다.
     */
    private val intents: MutableMap<Long, LaunchEntry> = Collections.synchronizedMap(
        object : LinkedHashMap<Long, LaunchEntry>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, LaunchEntry>): Boolean =
                size > MAX_CACHED_INTENTS
        }
    )

    /**
     * 알림 ID에 해당하는 [packageName]과 [contentIntent]를 캐시에 등록한다. null이면 저장하지 않는다.
     *
     * @param notificationId 캐시 키로 사용할 저장된 알림의 [SavedNotification.id]
     * @param packageName 앱별 일괄 삭제 시 필터링에 사용할 앱 패키지명
     * @param contentIntent 알림 탭 시 원본 화면으로 이동할 [PendingIntent] (`null`이면 무시)
     */
    fun put(notificationId: Long, packageName: String, contentIntent: PendingIntent?) {
        if (contentIntent != null) {
            intents[notificationId] = LaunchEntry(packageName, contentIntent)
        }
    }

    /**
     * 알림 ID에 매핑된 [PendingIntent]를 조회한다. 만료되었거나 없으면 null을 반환한다.
     *
     * @param notificationId 조회할 알림의 [SavedNotification.id]
     */
    fun get(notificationId: Long): PendingIntent? = intents[notificationId]?.contentIntent

    /**
     * 알림이 삭제되거나 PendingIntent가 취소/실패했을 때 캐시에서 제거한다.
     *
     * @param notificationId 캐시에서 제거할 알림의 [SavedNotification.id]
     */
    fun remove(notificationId: Long) {
        intents.remove(notificationId)
    }

    /**
     * 특정 앱의 알림을 일괄 삭제할 때 해당 패키지의 모든 [PendingIntent]를 캐시에서 제거한다.
     *
     * @param packageName 캐시 항목을 일괄 제거할 앱의 패키지명
     */
    fun removeByPackage(packageName: String) {
        synchronized(intents) {
            intents.values.removeAll { it.packageName == packageName }
        }
    }

    /** 전체 알림 삭제 시 캐시된 모든 [PendingIntent]를 비운다. */
    fun clear() {
        intents.clear()
    }
}
