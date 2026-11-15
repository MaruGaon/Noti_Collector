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

@Database(
    entities = [SavedNotification::class, NotificationCollectionRule::class, SavedNotificationPicture::class],
    version = 6,
    exportSchema = false,
)
abstract class NotificationDatabase : RoomDatabase() {
    abstract fun notificationHistory(): NotificationHistory
}

@Module
@InstallIn(SingletonComponent::class)
object NotificationDatabaseModule {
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
        )
            .build()

    @Provides
    fun provideHistory(database: NotificationDatabase): NotificationHistory =
        database.notificationHistory()
}

private object IndexNotificationsByApp : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE INDEX notifications_by_app_and_time " +
                "ON notifications(package_name ASC, posted_at DESC, id DESC)"
        )
    }
}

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
        // Version 1 kept the package in Android's user|package|... key.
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
