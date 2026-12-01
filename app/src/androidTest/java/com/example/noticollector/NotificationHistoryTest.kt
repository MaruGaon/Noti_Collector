package com.example.noticollector

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [NotificationHistory] DAO의 핵심 동작(60초 중복 알림 무시, 이미지 보충, 검색, 삭제, 수집 규칙)을
 * Room 인메모리 데이터베이스로 검증하는 계측 테스트.
 */
@RunWith(AndroidJUnit4::class)
class NotificationHistoryTest {
    private lateinit var database: NotificationDatabase
    private lateinit var history: NotificationHistory

    private val testApp = NotificationApp(
        packageName = "com.example.chat",
        name = "채팅 앱",
    )

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, NotificationDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        history = database.notificationHistory()
    }

    @After
    fun tearDown() {
        database.close()
    }

    /** TC-30: 같은 앱에서 60초 이내에 동일한 제목·본문이 재전송되면 1건만 유지된다. */
    @Test
    fun tc30_capture_ignoresDuplicateWithin60Seconds() = runTest {
        val baseTime = 1_700_000_000_000L

        val firstId = history.capture(testApp, baseTime) {
            SavedNotification(
                notificationKey = "0|com.example.chat|1|null|100",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "홍길동",
                body = "안녕하세요",
                postedAt = baseTime,
            )
        }
        assertNotNull(firstId)

        // 5초 뒤에 다른 notificationKey·postedAt으로 같은 제목·본문이 재전송된 경우
        val duplicateId = history.capture(testApp, baseTime + 5_000L) {
            SavedNotification(
                notificationKey = "0|com.example.chat|2|null|100",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "홍길동",
                body = "안녕하세요",
                postedAt = baseTime + 5_000L,
            )
        }

        // 기존 알림에 이미지가 없으므로 기존 ID를 반환하되, DB 행은 추가되지 않아야 한다.
        assertEquals(firstId, duplicateId)
        val saved = history.observeRecent(packageName = null, query = "", limit = 10).first()
        assertEquals(1, saved.size)
        assertEquals(firstId, saved.first().id)
    }

    /** TC-31: 60초가 지난 뒤 같은 내용의 알림이 오면 별도 알림으로 저장된다. */
    @Test
    fun tc31_capture_allowsSameNotificationAfter60Seconds() = runTest {
        val baseTime = 1_700_000_000_000L

        history.capture(testApp, baseTime) {
            SavedNotification(
                notificationKey = "0|com.example.chat|1|null|100",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "홍길동",
                body = "출근 완료",
                postedAt = baseTime,
            )
        }

        // 61초 뒤에 같은 내용의 알림이 새로 도착한 경우 별도 알림으로 저장되어야 한다.
        history.capture(testApp, baseTime + 61_000L) {
            SavedNotification(
                notificationKey = "0|com.example.chat|2|null|100",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "홍길동",
                body = "출근 완료",
                postedAt = baseTime + 61_000L,
            )
        }

        val saved = history.observeRecent(packageName = null, query = "", limit = 10).first()
        assertEquals(2, saved.size)
    }

    /** TC-33, TC-34: 중복 알림 수신 시 기존 알림에 이미지가 없으면 보충하고, 이미 있으면 무시한다. */
    @Test
    fun tc33_tc34_capture_attachesPictureToDuplicateWhenMissing_thenIgnoresFurtherDuplicates() = runTest {
        val baseTime = 1_700_000_000_000L
        val fakeWebp = byteArrayOf(1, 2, 3, 4)

        // 1차: 텍스트만 먼저 저장
        val firstId = history.capture(testApp, baseTime) {
            SavedNotification(
                notificationKey = "0|com.example.chat|1|null|100",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "홍길동",
                body = "사진을 보냈습니다.",
                postedAt = baseTime,
            )
        }
        assertNotNull(firstId)

        // 2차: 2초 뒤 이미지가 포함되어 재도착 -> 기존 알림에 이미지 보충
        val secondId = history.capture(testApp, baseTime + 2_000L, picture = fakeWebp) {
            SavedNotification(
                notificationKey = "0|com.example.chat|1|null|100",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "홍길동",
                body = "사진을 보냈습니다.",
                postedAt = baseTime + 2_000L,
            )
        }
        assertEquals(firstId, secondId)

        val savedPicture = history.observePicture(firstId!!).first()
        assertNotNull(savedPicture)
        assertArrayEquals(fakeWebp, savedPicture!!.picture)

        // 3차: 이미지까지 저장된 상태에서 다시 도착하면 null 반환(완전 무시)
        val thirdId = history.capture(testApp, baseTime + 4_000L, picture = fakeWebp) {
            SavedNotification(
                notificationKey = "0|com.example.chat|1|null|100",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "홍길동",
                body = "사진을 보냈습니다.",
                postedAt = baseTime + 4_000L,
            )
        }
        assertNull(thirdId)
        assertEquals(1, history.observeRecent(null, "", 10).first().size)
    }

    /** TC-45, TC-46, TC-49: 패키지 필터 및 제목·본문 키워드 검색이 정확히 동작한다. */
    @Test
    fun tc45_tc46_tc49_observeRecent_filtersByPackageAndQuery() = runTest {
        val otherApp = NotificationApp("com.example.mail", "메일 앱")
        val now = 1_700_000_000_000L

        history.capture(testApp, now) {
            SavedNotification(
                notificationKey = "k1",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "택배 도착",
                body = "문 앞에 놓았습니다",
                postedAt = now,
            )
        }
        history.capture(otherApp, now + 1_000L) {
            SavedNotification(
                notificationKey = "k2",
                packageName = otherApp.packageName,
                appName = otherApp.name,
                title = "회의 안내",
                body = "오후 3시 회의",
                postedAt = now + 1_000L,
            )
        }

        val byPackage = history.observeRecent(testApp.packageName, "", 10).first()
        assertEquals(1, byPackage.size)
        assertEquals("택배 도착", byPackage.first().title)

        val byQuery = history.observeRecent(null, "회의", 10).first()
        assertEquals(1, byQuery.size)
        assertEquals(otherApp.packageName, byQuery.first().packageName)
    }

    /** TC-57: 개별 알림 삭제 시 해당 알림과 연결된 이미지가 함께 삭제된다. */
    @Test
    fun tc57_deleteNotification_removesSingleRowAndPicture() = runTest {
        val now = 1_700_000_000_000L
        val firstId = history.capture(testApp, now, picture = byteArrayOf(1, 2, 3)) {
            SavedNotification(
                notificationKey = "k1",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "첫 번째",
                body = "내용 1",
                postedAt = now,
            )
        }!!
        val secondId = history.capture(testApp, now + 1_000L) {
            SavedNotification(
                notificationKey = "k2",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "두 번째",
                body = "내용 2",
                postedAt = now + 1_000L,
            )
        }!!

        history.deleteNotification(firstId)

        val remaining = history.observeRecent(null, "", 10).first()
        assertEquals(1, remaining.size)
        assertEquals(secondId, remaining.first().id)
        assertNull(history.observePicture(firstId).first())
    }

    /** TC-61: 앱별 전체 삭제 시 선택한 앱의 알림만 삭제되고 다른 앱의 알림은 유지된다. */
    @Test
    fun tc61_deleteNotificationsByPackage_removesOnlyTargetApp() = runTest {
        val otherApp = NotificationApp("com.example.mail", "메일 앱")
        val now = 1_700_000_000_000L

        history.capture(testApp, now) {
            SavedNotification(
                notificationKey = "k1",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "채팅 알림",
                body = "삭제 대상",
                postedAt = now,
            )
        }
        history.capture(otherApp, now + 1_000L) {
            SavedNotification(
                notificationKey = "k2",
                packageName = otherApp.packageName,
                appName = otherApp.name,
                title = "메일 알림",
                body = "유지 대상",
                postedAt = now + 1_000L,
            )
        }

        history.deleteNotificationsByPackage(testApp.packageName)

        val remaining = history.observeRecent(null, "", 10).first()
        assertEquals(1, remaining.size)
        assertEquals(otherApp.packageName, remaining.first().packageName)
    }

    /** TC-62: 전체 삭제 시 저장된 모든 알림이 제거된다. */
    @Test
    fun tc62_deleteAllNotifications_clearsAllRows() = runTest {
        val now = 1_700_000_000_000L
        history.capture(testApp, now) {
            SavedNotification(
                notificationKey = "k1",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "알림 1",
                body = "본문 1",
                postedAt = now,
            )
        }
        history.capture(testApp, now + 1_000L) {
            SavedNotification(
                notificationKey = "k2",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "알림 2",
                body = "본문 2",
                postedAt = now + 1_000L,
            )
        }

        history.deleteAllNotifications()

        assertEquals(0, history.observeRecent(null, "", 10).first().size)
    }

    /** TC-68, TC-69: 앱 수집 OFF 시 차단되고, 다시 ON 후에는 enabledSince 이후 알림만 저장된다. */
    @Test
    fun tc68_tc69_capture_respectsCollectionEnabledAndEnabledSince() = runTest {
        // 수집 비활성화 시 알림은 저장되지 않아야 한다.
        history.setCollectionEnabled(testApp, enabled = false)
        val ignoredId = history.capture(testApp, System.currentTimeMillis()) {
            SavedNotification(
                notificationKey = "k1",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "차단 테스트",
                body = "저장되면 안 됨",
                postedAt = System.currentTimeMillis(),
            )
        }
        assertNull(ignoredId)

        // 수집을 다시 켠 뒤, enabledSince 이전 시각의 과거 알림은 무시되고 이후 알림만 저장되어야 한다.
        history.setCollectionEnabled(testApp, enabled = true)
        val oldTime = System.currentTimeMillis() - 10_000L
        val oldIgnoredId = history.capture(testApp, oldTime) {
            SavedNotification(
                notificationKey = "k2",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "과거 알림",
                body = "무시되어야 함",
                postedAt = oldTime,
            )
        }
        assertNull(oldIgnoredId)

        val newTime = System.currentTimeMillis() + 1_000L
        val savedId = history.capture(testApp, newTime) {
            SavedNotification(
                notificationKey = "k3",
                packageName = testApp.packageName,
                appName = testApp.name,
                title = "새 알림",
                body = "정상 저장",
                postedAt = newTime,
            )
        }
        assertNotNull(savedId)
        assertEquals(1, history.observeRecent(testApp.packageName, "", 10).first().size)
    }
}
