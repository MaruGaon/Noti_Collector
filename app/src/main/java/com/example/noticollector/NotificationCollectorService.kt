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

/**
 * 안드로이드 시스템에서 발생하는 모든 알림을 백그라운드에서 수신해 로컬 DB에 저장하는
 * [NotificationListenerService] 구현체.
 *
 * 시스템 설정에서 '알림 접근' 권한이 허용되면 OS가 자동으로 이 서비스를 바인딩한다.
 */
@AndroidEntryPoint
class NotificationCollectorService : NotificationListenerService() {
    /** 수집된 알림과 이미지를 Room DB에 저장하기 위한 DAO */
    @Inject lateinit var history: NotificationHistory

    /** 알림 클릭 시 원본 앱 화면으로 이동하기 위해 `PendingIntent`를 메모리에 캐싱하는 저장소 */
    @Inject lateinit var launchStore: NotificationLaunchStore

    /** 알림 보관 기간 설정을 조회하기 위한 저장소 */
    @Inject lateinit var retentionStore: NotificationRetentionStore

    /**
     * 알림 리스너가 시스템에 연결되었을 때 호출된다.
     * 연결 시점에 상태바에 이미 표시되어 있는 활성 알림들을 한 번 훑어 누락 없이 수집한다.
     */
    override fun onListenerConnected() {
        try {
            activeNotifications?.forEach(::capture)
        } catch (e: Exception) {
            Log.w("NotificationCollector", "Failed to get active notifications", e)
        }
    }

    /**
     * 새로운 알림이 도착하거나 기존 알림이 업데이트될 때마다 시스템이 호출하는 콜백.
     *
     * @param sbn 안드로이드 시스템이 전달한 상태바 알림 객체([StatusBarNotification])
     */
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        capture(sbn)
    }

    /**
     * 전달받은 [StatusBarNotification]에서 텍스트·이미지·클릭 인텐트를 추출해 순차적으로 저장한다.
     *
     * 1. 진행 중(Ongoing) 알림이나 그룹 요약(Group Summary) 알림은 노이즈 방지를 위해 제외한다.
     * 2. 텍스트 알림을 먼저 DB에 빠르게 저장해 목록에 즉시 반영하고 `contentIntent`를 캐싱한다.
     * 3. 이후 첨부 이미지/Large Icon을 추출·압축해 `notification_pictures` 테이블에 보충 저장한다.
     * 4. 텍스트 없이 이미지만 있는 알림(`imageOnlyCandidate`)은 이미지 추출 성공 시 함께 저장한다.
     *
     * @param sbn 수집·파싱할 대상 상태바 알림([StatusBarNotification])
     */
    private fun capture(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        // 미디어 재생·다운로드 진행률 같은 지속 알림과 묶음 요약 알림은 수집 대상에서 제외한다.
        if ((notification.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY)) != 0) {
            return
        }
        val context = applicationContext
        storageScope.launch {
            // 패키지명으로 표시용 앱 이름을 조회한다. 삭제된 앱 등 조회 실패 시 패키지명을 그대로 사용한다.
            val appName = try {
                val info = context.packageManager.getApplicationInfo(sbn.packageName, 0)
                context.packageManager.getApplicationLabel(info).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                sbn.packageName
            }

            try {
                val app = NotificationApp(sbn.packageName, appName)
                // 제목과 본문이 모두 비어 있는 알림의 경우, 이미지가 있을 때만 저장하기 위해 임시 보관한다.
                var imageOnlyCandidate: SavedNotification? = null
                val notificationId = history.capture(app, sbn.postTime) {
                    val extras = sbn.notification.extras
                    // 일반 제목이 비어 있으면 확장 제목(EXTRA_TITLE_BIG)을 대체 사용한다.
                    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                        ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
                    // 긴 본문(EXTRA_BIG_TEXT) -> 여러 줄 목록(EXTRA_TEXT_LINES) -> 기본 본문(EXTRA_TEXT) 순으로 추출한다.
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
                    launchStore.put(notificationId, sbn.packageName, sbn.notification.contentIntent)
                }
                if (notificationId != null || imageOnlyCandidate != null) {
                    val images = readNotificationImages(context, sbn.notification)
                    if (images != null) {
                        if (notificationId != null) {
                            history.savePicture(notificationId, images.picture, images.largeIcon)
                        } else {
                            val record = imageOnlyCandidate
                            if (record != null) {
                                val savedId = history.capture(
                                    app = app,
                                    postedAt = sbn.postTime,
                                    picture = images.picture,
                                    largeIcon = images.largeIcon,
                                ) { record }
                                if (savedId != null) {
                                    launchStore.put(savedId, sbn.packageName, sbn.notification.contentIntent)
                                }
                            }
                        }
                    }
                }
                pruneExpiredNotificationsIfNeeded()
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

    /**
     * 설정된 보관 기간이 지난 오래된 알림을 최소 [PRUNE_INTERVAL_MS](1시간) 간격으로 정리한다.
     * `storageScope` 단일 직렬 스레드에서만 호출되므로 별도 동기화가 필요 없다.
     */
    private suspend fun pruneExpiredNotificationsIfNeeded() {
        val now = System.currentTimeMillis()
        if (now - lastPrunedAt < PRUNE_INTERVAL_MS) return
        val cutoff = retentionStore.current().cutoffMillis(now) ?: return
        history.deleteNotificationsOlderThan(cutoff)
        lastPrunedAt = now
    }

    private companion object {
        /** 백그라운드 만료 알림 정리 최소 간격 (1시간) */
        const val PRUNE_INTERVAL_MS = 60L * 60L * 1000L

        /** 마지막으로 만료 알림을 정리한 시각 (Epoch ms) */
        var lastPrunedAt = 0L

        /**
         * 알림 저장 작업을 단일 직렬 스트림(`limitedParallelism(1)`)으로 처리하는 코루틴 스코프.
         * 다수의 알림이 동시에 쏟아질 때 SQLite 락 경합을 줄이고 수신 순서를 보장하며,
         * `SupervisorJob`으로 개별 저장 실패가 다른 알림 수집을 중단시키지 않도록 한다.
         */
        val storageScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}
