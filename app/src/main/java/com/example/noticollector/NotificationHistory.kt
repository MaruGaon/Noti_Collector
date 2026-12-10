package com.example.noticollector

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 같은 앱에서 동일한 제목·본문이 이 시간(ms) 이내에 다시 도착하면 중복 알림으로 간주한다. */
private const val DUPLICATE_WINDOW_MS = 60_000L

/**
 * UI와 DAO 간에 앱 식별 정보를 전달하기 위한 경량 모델.
 *
 * @property packageName Android 앱 패키지명 (예: `com.kakao.talk`)
 * @property name 사용자에게 표시되는 앱 이름
 */
data class NotificationApp(val packageName: String, val name: String)

/**
 * 수집된 개별 알림 기록을 저장하는 Room 엔티티 (`notifications` 테이블).
 *
 * - `notifications_unique`: 동일한 알림 키·수신 시각·제목·본문의 중복 저장을 방지하는 유니크 인덱스
 * - `notifications_by_time`: 전체 최신순 조회 성능을 위한 인덱스
 * - `notifications_by_app_and_time`: 앱별 최신순 조회 성능을 위한 인덱스
 *
 * @property id 자동 증가 기본 키
 * @property notificationKey 안드로이드 시스템이 부여한 `StatusBarNotification.key`
 * @property packageName 알림을 보낸 앱의 패키지명
 * @property appName 알림 수신 시점의 앱 표시 이름
 * @property title 알림 제목 (없으면 빈 문자열)
 * @property body 알림 본문 (없으면 빈 문자열)
 * @property postedAt 알림이 게시된 시각 (Epoch 밀리초)
 */
@Entity(
    tableName = "notifications",
    indices = [
        Index(
            value = ["notification_key", "posted_at", "title", "body"],
            name = "notifications_unique",
            unique = true,
        ),
        Index(
            value = ["posted_at", "id"],
            name = "notifications_by_time",
            orders = [Index.Order.DESC, Index.Order.DESC],
        ),
        Index(
            value = ["package_name", "posted_at", "id"],
            name = "notifications_by_app_and_time",
            orders = [Index.Order.ASC, Index.Order.DESC, Index.Order.DESC],
        ),
    ],
)
data class SavedNotification(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "notification_key") val notificationKey: String,
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "app_name") val appName: String,
    val title: String,
    val body: String,
    @ColumnInfo(name = "posted_at") val postedAt: Long,
)

/**
 * 앱별 알림 수집 허용 여부를 저장하는 Room 엔티티 (`notification_apps` 테이블).
 *
 * @property packageName 기본 키로 사용되는 앱 패키지명
 * @property appName 앱 표시 이름
 * @property enabled 알림 수집 활성화 여부 (true면 저장, false면 무시)
 * @property enabledSince 수집을 다시 켠 시각(Epoch 밀리초). 이 시각 이전의 기존 활성 알림이 재전달될 때 중복 수집을 막기 위해 사용한다.
 */
@Entity(tableName = "notification_apps")
data class NotificationCollectionRule(
    @PrimaryKey @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "app_name") val appName: String,
    val enabled: Boolean = true,
    @ColumnInfo(name = "enabled_since") val enabledSince: Long? = null,
)

/**
 * 알림에 첨부된 이미지 바이너리(WebP)를 별도 테이블로 분리 저장하는 Room 엔티티 (`notification_pictures` 테이블).
 * 목록 쿼리 시 무거운 BLOB 데이터를 함께 읽지 않도록 분리했으며,
 * 부모 [SavedNotification]이 삭제되면 외래 키 `CASCADE`로 함께 삭제된다.
 *
 * @property notificationId 참조하는 [SavedNotification.id]
 * @property picture 빅 픽처/메시지 첨부 이미지의 WebP 바이트 배열
 * @property largeIcon 알림 우측 썸네일(Large Icon)의 WebP 바이트 배열
 */
@Entity(
    tableName = "notification_pictures",
    foreignKeys = [
        ForeignKey(
            entity = SavedNotification::class,
            parentColumns = ["id"],
            childColumns = ["notification_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SavedNotificationPicture(
    @PrimaryKey @ColumnInfo(name = "notification_id") val notificationId: Long,
    val picture: ByteArray? = null,
    @ColumnInfo(name = "large_icon") val largeIcon: ByteArray? = null,
) {
    /** ByteArray 참조 비교 대신 실제 바이트 내용을 비교해 Flow의 `distinctUntilChanged()`가 정확히 동작하도록 한다. */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as SavedNotificationPicture

        if (notificationId != other.notificationId) return false
        if (!picture.contentEquals(other.picture)) return false
        if (!largeIcon.contentEquals(other.largeIcon)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = notificationId.hashCode()
        result = 31 * result + (picture?.contentHashCode() ?: 0)
        result = 31 * result + (largeIcon?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * 알림 기록, 이미지, 앱별 수집 규칙에 대한 모든 DB 조회·저장·삭제 연산을 정의하는 Room DAO.
 */
@Dao
abstract class NotificationHistory {
    /**
     * 알림을 삽입한다. 유니크 인덱스 충돌 시 무시하고 `-1L`을 반환한다.
     *
     * @param notification `notifications` 테이블에 저장할 알림 엔티티([SavedNotification])
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun save(notification: SavedNotification): Long

    /**
     * 이미 텍스트로 저장되었으나 이미지가 아직 없는 동일 알림의 ID를 찾는다.
     * 텍스트 알림이 먼저 도착한 뒤 이미지가 추가되어 재전송되는 경우 이미지를 보충하기 위해 사용한다.
     *
     * @param key 시스템이 부여한 `StatusBarNotification.key`
     * @param postedAt 알림 수신 시각(Epoch ms)
     * @param title 알림 제목
     * @param body 알림 본문
     */
    @Query(
        """
        SELECT id FROM notifications
        WHERE notification_key = :key AND posted_at = :postedAt AND title = :title AND body = :body
          AND NOT EXISTS (SELECT 1 FROM notification_pictures WHERE notification_id = notifications.id)
        """
    )
    protected abstract suspend fun findWithoutPicture(
        key: String,
        postedAt: Long,
        title: String,
        body: String,
    ): Long?

    /**
     * 같은 앱에서 [minPostedAt]~[maxPostedAt] 범위 내에 동일한 제목·본문으로 저장된
     * 가장 최근 알림 ID를 조회한다. (`notifications_by_app_and_time` 인덱스 활용)
     *
     * @param packageName 중복을 검사할 앱의 패키지명
     * @param minPostedAt 중복 허용 시간 윈도우의 시작 시각(Epoch ms)
     * @param maxPostedAt 중복 허용 시간 윈도우의 종료 시각(Epoch ms)
     * @param title 비교할 알림 제목
     * @param body 비교할 알림 본문
     */
    @Query(
        """
        SELECT id FROM notifications
        WHERE package_name = :packageName
          AND posted_at BETWEEN :minPostedAt AND :maxPostedAt
          AND title = :title
          AND body = :body
        ORDER BY posted_at DESC, id DESC
        LIMIT 1
        """
    )
    protected abstract suspend fun findRecentDuplicate(
        packageName: String,
        minPostedAt: Long,
        maxPostedAt: Long,
        title: String,
        body: String,
    ): Long?

    /**
     * 지정한 알림 ID에 이미 저장된 이미지가 있는지 확인한다.
     *
     * @param notificationId 이미지 존재 여부를 확인할 [SavedNotification.id]
     */
    @Query("SELECT EXISTS(SELECT 1 FROM notification_pictures WHERE notification_id = :notificationId)")
    protected abstract suspend fun hasPicture(notificationId: Long): Boolean

    /**
     * 지정한 알림의 이미지를 저장한다.
     * 해당 앱의 수집 규칙이 여전히 활성화되어 있고 `enabled_since` 조건을 만족할 때만 삽입한다.
     *
     * @param notificationId 이미지를 연결할 부모 알림의 [SavedNotification.id]
     * @param picture 본문 하단 첨부 이미지의 WebP 바이트 배열 (없으면 `null`)
     * @param largeIcon 우측 썸네일(Large Icon)의 WebP 바이트 배열 (없으면 `null`)
     */
    @Query(
        """
        INSERT OR IGNORE INTO notification_pictures (notification_id, picture, large_icon)
        SELECT n.id, :picture, :largeIcon
        FROM notifications AS n
        JOIN notification_apps AS app ON app.package_name = n.package_name
        WHERE n.id = :notificationId AND app.enabled = 1
          AND (app.enabled_since IS NULL OR n.posted_at >= app.enabled_since)
        """
    )
    abstract suspend fun savePicture(
        notificationId: Long,
        picture: ByteArray?,
        largeIcon: ByteArray? = null,
    )

    /**
     * 특정 알림 ID의 첨부 이미지 및 Large Icon 변화를 실시간 Flow로 관찰한다.
     *
     * @param notificationId 이미지를 조회·구독할 알림의 [SavedNotification.id]
     */
    @Query("SELECT * FROM notification_pictures WHERE notification_id = :notificationId")
    abstract fun observePicture(notificationId: Long): Flow<SavedNotificationPicture?>

    /**
     * 처음 알림이 수신된 앱을 기본 활성화 상태로 등록한다. 이미 존재하면 무시한다.
     *
     * @param rule 초기 등록할 앱의 수집 규칙([NotificationCollectionRule])
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun registerApp(rule: NotificationCollectionRule)

    /**
     * 특정 패키지명의 현재 수집 규칙을 조회한다.
     *
     * @param packageName 수집 규칙을 조회할 앱 패키지명
     */
    @Query("SELECT * FROM notification_apps WHERE package_name = :packageName")
    protected abstract suspend fun collectionRule(packageName: String): NotificationCollectionRule?

    /**
     * 앱별 수집 규칙을 삽입하거나 기존 규칙을 갱신한다.
     *
     * @param rule 저장 또는 갱신할 앱별 수집 규칙([NotificationCollectionRule])
     */
    @Upsert
    protected abstract suspend fun saveRule(rule: NotificationCollectionRule)

    /** 저장된 모든 앱의 수집 규칙 목록을 실시간 Flow로 관찰한다. */
    @Query("SELECT * FROM notification_apps")
    abstract fun observeCollectionRules(): Flow<List<NotificationCollectionRule>>

    /**
     * 특정 앱의 알림 수집 ON/OFF 설정을 변경한다.
     * 기존 상태와 동일하면 불필요한 쓰기를 건너뛰고, 새로 켤 때는 현재 시각을 `enabledSince`로 기록한다.
     *
     * @param app 수집 설정을 변경할 대상 앱 정보([NotificationApp])
     * @param enabled 알림 수집 허용 여부 (`true`: 수집 켜기, `false`: 수집 끄기)
     */
    @Transaction
    open suspend fun setCollectionEnabled(app: NotificationApp, enabled: Boolean) {
        if (collectionRule(app.packageName)?.enabled == enabled) return
        saveRule(
            NotificationCollectionRule(
                packageName = app.packageName,
                appName = app.name,
                enabled = enabled,
                enabledSince = if (enabled) System.currentTimeMillis() else null,
            )
        )
    }

    /**
     * 앱 수집 규칙을 확인한 뒤 알림(및 선택적 이미지)을 하나의 트랜잭션으로 저장한다.
     *
     * 1. 앱이 미등록이면 기본 활성화 상태로 등록한다.
     * 2. 수집이 꺼져 있거나 `enabledSince` 이전 시각의 알림이면 무시(`null` 반환)한다.
     * 3. 텍스트와 이미지가 모두 비어 있는 빈 알림은 저장하지 않는다.
     * 4. 중복 알림이면 이미지가 아직 없는 기존 레코드 ID를 찾아 반환한다.
     *
     * @param app 알림을 발생시킨 앱의 패키지명과 이름([NotificationApp])
     * @param postedAt 알림이 게시된 시각(Epoch ms, `enabledSince` 비교에 사용)
     * @param picture 함께 저장할 첨부 이미지 WebP 바이트 배열 (텍스트 선저장 시 `null`)
     * @param largeIcon 함께 저장할 우측 썸네일 WebP 바이트 배열 (없으면 `null`)
     * @param notification 수집이 허용된 경우에만 호출되어 실제 [SavedNotification]을 생성하는 지연 람다
     * @return 저장되었거나 이미지 보충 대상인 알림 ID, 저장 대상이 아니면 `null`
     */
    @Transaction
    open suspend fun capture(
        app: NotificationApp,
        postedAt: Long,
        picture: ByteArray? = null,
        largeIcon: ByteArray? = null,
        notification: () -> SavedNotification,
    ): Long? {
        registerApp(NotificationCollectionRule(app.packageName, app.name))
        val rule = collectionRule(app.packageName) ?: return null
        // 리스너가 재연결될 때 이미 떠 있던 오래된 알림이 다시 전달될 수 있으므로 enabledSince 이전은 제외한다.
        if (!rule.enabled || postedAt < (rule.enabledSince ?: Long.MIN_VALUE)) return null
        val record = notification()
        if (picture == null && largeIcon == null && record.title.isBlank() && record.body.isBlank()) return null

        // 텍스트가 있는 알림은 같은 앱에서 60초 이내에 동일한 제목·본문이 이미 저장되어 있으면 중복으로 간주한다.
        val recentDuplicateId = if (record.title.isNotBlank() || record.body.isNotBlank()) {
            findRecentDuplicate(
                packageName = record.packageName,
                minPostedAt = record.postedAt - DUPLICATE_WINDOW_MS,
                maxPostedAt = record.postedAt + DUPLICATE_WINDOW_MS,
                title = record.title,
                body = record.body,
            )
        } else {
            null
        }

        val notificationId = if (recentDuplicateId != null) {
            // 중복 알림이라도 기존 레코드에 이미지가 아직 없다면 이미지 보충 및 최신 PendingIntent 갱신을 허용한다.
            if (hasPicture(recentDuplicateId)) return null
            recentDuplicateId
        } else {
            val id = save(record)
            if (id != -1L) id else findWithoutPicture(
                record.notificationKey, record.postedAt, record.title, record.body
            ) ?: return null
        }

        if (picture != null || largeIcon != null) savePicture(notificationId, picture, largeIcon)
        return notificationId
    }

    /**
     * 최신순으로 알림 목록을 조회한다.
     *
     * @param packageName 특정 앱으로 필터링할 패키지명 (`null`이면 전체 앱)
     * @param query 제목 또는 본문 검색어 (빈 문자열이면 전체)
     * @param limit 조회할 최대 건수 (페이징 판단을 위해 ViewModel에서 `pageSize + 1`을 전달한다)
     */
    @Query(
        """
        SELECT * FROM notifications
        WHERE (:packageName IS NULL OR package_name = :packageName)
          AND (:query = '' OR instr(lower(title), lower(:query)) > 0
                          OR instr(lower(body), lower(:query)) > 0)
        ORDER BY posted_at DESC, id DESC
        LIMIT :limit
        """
    )
    abstract fun observeRecent(packageName: String?, query: String, limit: Int): Flow<List<SavedNotification>>

    /**
     * 지정한 날짜 범위([startMillis]..[endMillis])에 속하는 알림 중 가장 마지막(최신) 1건을 조회한다.
     * 캘린더에서 특정 날짜를 선택해 해당 위치로 이동할 때 사용한다.
     *
     * @param packageName 특정 앱으로 필터링할 패키지명 (`null`이면 전체 앱)
     * @param query 제목 또는 본문 검색어 (빈 문자열이면 전체)
     * @param startMillis 조회할 날짜 범위의 시작 시각(Epoch ms, 포함)
     * @param endMillis 조회할 날짜 범위의 종료 시각(Epoch ms, 포함)
     */
    @Query(
        """
        SELECT * FROM notifications
        WHERE (:packageName IS NULL OR package_name = :packageName)
          AND (:query = '' OR instr(lower(title), lower(:query)) > 0
                          OR instr(lower(body), lower(:query)) > 0)
          AND posted_at BETWEEN :startMillis AND :endMillis
        ORDER BY posted_at DESC, id DESC
        LIMIT 1
        """
    )
    abstract suspend fun findLatestInRange(
        packageName: String?,
        query: String,
        startMillis: Long,
        endMillis: Long,
    ): SavedNotification?

    /**
     * 현재 필터 조건에서 특정 알림([postedAt], [id])보다 목록 앞쪽에 위치한 알림 개수를 계산한다.
     * 선택한 날짜의 알림이 현재 페이징 한도 밖에 있을 때 필요한 로드 건수를 산정하기 위해 사용한다.
     *
     * @param packageName 특정 앱으로 필터링할 패키지명 (`null`이면 전체 앱)
     * @param query 제목 또는 본문 검색어 (빈 문자열이면 전체)
     * @param postedAt 기준이 되는 대상 알림의 수신 시각(Epoch ms)
     * @param id 동일 시각 알림 간 정렬 순서를 구분하기 위한 대상 알림 ID
     */
    @Query(
        """
        SELECT COUNT(*) FROM notifications
        WHERE (:packageName IS NULL OR package_name = :packageName)
          AND (:query = '' OR instr(lower(title), lower(:query)) > 0
                          OR instr(lower(body), lower(:query)) > 0)
          AND (posted_at > :postedAt OR (posted_at = :postedAt AND id > :id))
        """
    )
    abstract suspend fun countNewerThan(
        packageName: String?,
        query: String,
        postedAt: Long,
        id: Long,
    ): Int

    /**
     * 저장된 알림이 1건 이상 존재하는 앱 목록을 가장 최근 알림 수신 시각 내림차순으로 관찰한다.
     * '앱별' 탭의 앱 개요 화면에서 사용한다.
     */
    @Query(
        """
        SELECT notification.package_name AS packageName, notification.app_name AS name
        FROM notification_apps AS app
        JOIN notifications AS notification ON notification.id IN (
            SELECT id FROM notifications
            WHERE package_name = app.package_name
            ORDER BY posted_at DESC, id DESC
            LIMIT 1
        )
        ORDER BY notification.posted_at DESC, notification.id DESC
        """
    )
    abstract fun observeAppsWithNotifications(): Flow<List<NotificationApp>>

    /** 저장된 모든 알림 기록을 삭제한다. (연결된 이미지도 외래 키 CASCADE로 함께 삭제됨) */
    @Query("DELETE FROM notifications")
    abstract suspend fun deleteAllNotifications()

    /**
     * 특정 ID의 알림 1건을 삭제한다.
     *
     * @param id 삭제할 알림의 기본 키([SavedNotification.id])
     */
    @Query("DELETE FROM notifications WHERE id = :id")
    abstract suspend fun deleteNotification(id: Long)

    /**
     * 특정 앱(패키지명)의 모든 알림 기록을 삭제한다.
     *
     * @param packageName 알림 기록을 일괄 삭제할 앱의 패키지명
     */
    @Query("DELETE FROM notifications WHERE package_name = :packageName")
    abstract suspend fun deleteNotificationsByPackage(packageName: String)

    /**
     * 지정한 기준 시각([cutoffMillis])보다 오래된 알림 기록을 일괄 삭제한다. (이미지도 CASCADE 삭제)
     *
     * @param cutoffMillis 삭제 기준이 되는 경계 시각(Epoch ms, 이 시각 미만인 알림을 모두 삭제)
     */
    @Query("DELETE FROM notifications WHERE posted_at < :cutoffMillis")
    abstract suspend fun deleteNotificationsOlderThan(cutoffMillis: Long)
}
