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

data class NotificationApp(val packageName: String, val name: String)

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

@Entity(tableName = "notification_apps")
data class NotificationCollectionRule(
    @PrimaryKey @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "app_name") val appName: String,
    val enabled: Boolean = true,
    @ColumnInfo(name = "enabled_since") val enabledSince: Long? = null,
)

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

@Dao
abstract class NotificationHistory {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun save(notification: SavedNotification): Long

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

    @Query("SELECT * FROM notification_pictures WHERE notification_id = :notificationId")
    abstract fun observePicture(notificationId: Long): Flow<SavedNotificationPicture?>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun registerApp(rule: NotificationCollectionRule)

    @Query("SELECT * FROM notification_apps WHERE package_name = :packageName")
    protected abstract suspend fun collectionRule(packageName: String): NotificationCollectionRule?

    @Upsert
    protected abstract suspend fun saveRule(rule: NotificationCollectionRule)

    @Query("SELECT * FROM notification_apps")
    abstract fun observeCollectionRules(): Flow<List<NotificationCollectionRule>>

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
        // An active notification may be delivered again when the listener reconnects.
        if (!rule.enabled || postedAt < (rule.enabledSince ?: Long.MIN_VALUE)) return null
        val record = notification()
        if (picture == null && largeIcon == null && record.title.isBlank() && record.body.isBlank()) return null

        val id = save(record)
        val notificationId = if (id != -1L) id else findWithoutPicture(
            record.notificationKey, record.postedAt, record.title, record.body
        ) ?: return null
        if (picture != null || largeIcon != null) savePicture(notificationId, picture, largeIcon)
        return notificationId
    }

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

    @Query("DELETE FROM notifications")
    abstract suspend fun deleteAllNotifications()

    @Query("DELETE FROM notifications WHERE id = :id")
    abstract suspend fun deleteNotification(id: Long)

    @Query("DELETE FROM notifications WHERE package_name = :packageName")
    abstract suspend fun deleteNotificationsByPackage(packageName: String)
}
