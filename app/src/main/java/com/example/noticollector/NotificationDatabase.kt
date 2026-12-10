package com.example.noticollector

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

/**
 * 수집된 알림([SavedNotification]), 앱별 수집 규칙([NotificationCollectionRule]),
 * 알림 이미지([SavedNotificationPicture])를 저장하는 Room 로컬 데이터베이스 (현재 스키마 v9).
 */
@Database(
    entities = [SavedNotification::class, NotificationCollectionRule::class, SavedNotificationPicture::class],
    version = 9,
    exportSchema = false,
)
abstract class NotificationDatabase : RoomDatabase() {
    /** 알림 기록, 수집 규칙, 이미지 테이블에 접근하는 DAO를 반환한다. */
    abstract fun notificationHistory(): NotificationHistory
}

/**
 * Room 데이터베이스와 DAO 인스턴스를 Hilt 싱글톤으로 제공하는 DI 모듈.
 */
@Module
@InstallIn(SingletonComponent::class)
object NotificationDatabaseModule {
    /**
     * 클라우드 백업에서 제외되는 `noBackupFilesDir` 경로에 `notifications.db`를 생성·오픈하고,
     * v1~v9 사이의 모든 스키마 마이그레이션을 등록한다.
     *
     * @param context `noBackupFilesDir` 경로 조회 및 Room DB 빌더 초기화에 사용할 Application [Context]
     */
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): NotificationDatabase =
        Room.databaseBuilder(
            context,
            NotificationDatabase::class.java,
            File(context.noBackupFilesDir, "notifications.db").absolutePath,
        ).addMigrations(
            MigrateNotificationHistory(1),
            MigrateNotificationHistory(2),
            AddCollectionRules,
            AddPictures,
            IndexNotificationsByApp,
            AddLargeIcons,
            AddRawExtras,
            DropRawExtras,
        )
            .build()

    /**
     * [NotificationDatabase]로부터 [NotificationHistory] DAO를 추출해 주입한다.
     *
     * @param database Hilt가 제공하는 싱글톤 [NotificationDatabase] 인스턴스
     */
    @Provides
    fun provideHistory(database: NotificationDatabase): NotificationHistory =
        database.notificationHistory()
}

/**
 * v8 -> v9 마이그레이션: 더 이상 사용하지 않는 `raw_extras` 컬럼을 `notifications` 테이블에서 제거한다.
 * 테이블 재생성 과정에서 외래 키 CASCADE로 이미지 데이터가 유실되지 않도록 임시 백업 후 복원한다.
 */
private object DropRawExtras : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE notification_pictures_backup (
                notification_id INTEGER NOT NULL PRIMARY KEY,
                picture BLOB,
                large_icon BLOB
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO notification_pictures_backup (notification_id, picture, large_icon)
            SELECT notification_id, picture, large_icon FROM notification_pictures
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE notifications_new (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                notification_key TEXT NOT NULL,
                package_name TEXT NOT NULL,
                app_name TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                posted_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO notifications_new (id, notification_key, package_name, app_name, title, body, posted_at)
            SELECT id, notification_key, package_name, app_name, title, body, posted_at
            FROM notifications
            """.trimIndent()
        )
        db.execSQL("DROP TABLE notifications")
        db.execSQL("ALTER TABLE notifications_new RENAME TO notifications")
        db.execSQL(
            "CREATE UNIQUE INDEX notifications_unique " +
                "ON notifications(notification_key, posted_at, title, body)"
        )
        db.execSQL("CREATE INDEX notifications_by_time ON notifications(posted_at DESC, id DESC)")
        db.execSQL(
            "CREATE INDEX notifications_by_app_and_time " +
                "ON notifications(package_name ASC, posted_at DESC, id DESC)"
        )
        db.execSQL(
            """
            INSERT OR IGNORE INTO notification_pictures (notification_id, picture, large_icon)
            SELECT notification_id, picture, large_icon FROM notification_pictures_backup
            """.trimIndent()
        )
        db.execSQL("DROP TABLE notification_pictures_backup")
    }
}

/** v7 -> v8 마이그레이션: 알림 원본 extras 저장용 `raw_extras` 컬럼을 추가한다. (v9에서 제거됨) */
private object AddRawExtras : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE notifications ADD COLUMN raw_extras TEXT NOT NULL DEFAULT ''")
    }
}

/** v6 -> v7 마이그레이션: `notification_pictures` 테이블에 `large_icon` 컬럼을 추가하고 `picture`를 nullable로 변경한다. */
private object AddLargeIcons : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE notification_pictures_new (
                notification_id INTEGER NOT NULL PRIMARY KEY,
                picture BLOB,
                large_icon BLOB,
                FOREIGN KEY (notification_id) REFERENCES notifications (id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO notification_pictures_new (notification_id, picture, large_icon)
            SELECT notification_id, picture, NULL
            FROM notification_pictures
            """.trimIndent()
        )
        db.execSQL("DROP TABLE notification_pictures")
        db.execSQL("ALTER TABLE notification_pictures_new RENAME TO notification_pictures")
    }
}

/** v5 -> v6 마이그레이션: 앱별 최신 알림 조회 성능을 위한 복합 인덱스(`notifications_by_app_and_time`)를 추가한다. */
private object IndexNotificationsByApp : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE INDEX notifications_by_app_and_time " +
                "ON notifications(package_name ASC, posted_at DESC, id DESC)"
        )
    }
}

/** v4 -> v5 마이그레이션: 알림 첨부 이미지 저장용 `notification_pictures` 테이블을 생성한다. */
private object AddPictures : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE notification_pictures (
                notification_id INTEGER NOT NULL PRIMARY KEY,
                picture BLOB NOT NULL,
                FOREIGN KEY (notification_id) REFERENCES notifications (id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }
}

/** v3 -> v4 마이그레이션: 앱별 수집 ON/OFF 규칙 테이블(`notification_apps`)을 생성하고 기존 알림 앱들을 기본 활성화로 등록한다. */
private object AddCollectionRules : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE notification_apps (
                package_name TEXT NOT NULL PRIMARY KEY,
                app_name TEXT NOT NULL,
                enabled INTEGER NOT NULL,
                enabled_since INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO notification_apps (package_name, app_name, enabled)
            SELECT package_name, MAX(app_name), 1
            FROM notifications
            GROUP BY package_name
            """.trimIndent()
        )
    }
}

/**
 * v1 또는 v2 -> v3 마이그레이션: `notifications` 테이블 스키마를 정규화하고
 * 중복 방지 유니크 인덱스 및 최신순 정렬 인덱스를 추가한다.
 *
 * @param fromVersion 마이그레이션 시작 스키마 버전 (`1` 또는 `2`)
 */
private class MigrateNotificationHistory(private val fromVersion: Int) : Migration(fromVersion, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE notifications_new (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                notification_key TEXT NOT NULL,
                package_name TEXT NOT NULL,
                app_name TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                posted_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        // Version 1에서는 별도 package_name 컬럼 없이 Android의 "user|package|..." 키 문자열에서 패키지명을 추출한다.
        val keyTail = "substr(notification_key, instr(notification_key, '|') + 1)"
        val legacyPackage = """
            CASE WHEN instr(notification_key, '|') > 0
                THEN NULLIF(substr($keyTail, 1, instr($keyTail || '|', '|') - 1), '')
            END
        """.trimIndent()
        val storedPackage = if (fromVersion == 2) "package_name," else ""
        db.execSQL(
            """
            INSERT INTO notifications_new (id, notification_key, package_name, app_name, title, body, posted_at)
            SELECT id, notification_key, COALESCE($storedPackage $legacyPackage, app_name),
                   app_name, title, body, posted_at
            FROM notifications
            """.trimIndent()
        )
        db.execSQL("DROP TABLE notifications")
        db.execSQL("ALTER TABLE notifications_new RENAME TO notifications")
        db.execSQL(
            "CREATE UNIQUE INDEX notifications_unique " +
                "ON notifications(notification_key, posted_at, title, body)"
        )
        db.execSQL("CREATE INDEX notifications_by_time ON notifications(posted_at DESC, id DESC)")
    }
}
