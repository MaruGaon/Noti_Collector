package com.example.noticollector

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.collection.LruCache
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 무한 스크롤 1회 로드 시 불러올 알림 건수 */
private const val PAGE_SIZE = 50

/** 검색어 입력 시 DB 조회를 지연(디바운스)하는 대기 시간(ms) */
private const val SEARCH_DEBOUNCE_MS = 250L

/** 메인 화면 상단 탭의 알림 표시 모드 */
enum class NotificationDisplayMode {
    /** 모든 앱의 알림을 시간순으로 통합 표시 */
    ALL,
    /** 앱별 목록을 먼저 보여주고 선택한 앱의 알림만 모아 표시 */
    BY_APP,
}

/** 옵션(설정) 화면의 현재 단계 */
enum class SettingsDestination {
    /** 옵션 메인 메뉴 화면 */
    MENU,
    /** 알림을 저장할 앱 목록 설정 화면 */
    COLLECTION_APPS,
    /** 알림 보관 기간 설정 화면 */
    RETENTION,
}

/**
 * 알림 수집 설정 화면([NotificationSettingsScreen])의 UI 상태.
 *
 * @property apps 설치된 앱과 DB 규칙을 병합·정렬한 목록 (`null`이면 로딩 중)
 * @property saveFailed 설정 저장 중 SQLite 오류가 발생했는지 여부
 */
data class NotificationSettingsState(
    val apps: List<NotificationCollectionRule>? = null,
    val saveFailed: Boolean = false,
)

/**
 * UI 카드에 즉시 렌더링할 수 있도록 디코딩된 알림 이미지 쌍.
 *
 * @property picture 알림 본문 하단 첨부 이미지 [Bitmap]
 * @property largeIcon 알림 우측 썸네일(Large Icon) [Bitmap]
 */
data class NotificationImagesUi(
    val picture: Bitmap? = null,
    val largeIcon: Bitmap? = null,
)

/**
 * 메인 알림 기록 화면([MainActivity])의 전체 UI 상태.
 *
 * @property notifications 현재 화면에 표시할 알림 목록
 * @property apps '앱별' 개요 화면에 표시할 앱 목록
 * @property displayMode 현재 선택된 보기 모드([NotificationDisplayMode.ALL] / [NotificationDisplayMode.BY_APP])
 * @property openApp '앱별' 모드에서 사용자가 열어 둔 특정 앱 (`null`이면 앱 목록 개요 화면)
 * @property searchText 검색창에 입력된 텍스트
 * @property hasAccess 시스템 '알림 접근' 권한 허용 여부
 * @property isLoading 현재 요청에 해당하는 데이터를 DB에서 불러오는 중인지 여부
 * @property hasMore 다음 페이지로 더 불러올 알림이 남아 있는지 여부
 */
data class NotificationHistoryState(
    val notifications: List<SavedNotification> = emptyList(),
    val apps: List<NotificationApp> = emptyList(),
    val displayMode: NotificationDisplayMode = NotificationDisplayMode.ALL,
    val openApp: NotificationApp? = null,
    val searchText: String = "",
    val hasAccess: Boolean = false,
    val isLoading: Boolean = true,
    val hasMore: Boolean = false,
) {
    /** 현재 화면이 '앱별' 탭의 앱 목록(개요) 화면인지 여부 */
    val isAppOverview: Boolean
        get() = displayMode == NotificationDisplayMode.BY_APP && openApp == null

    /** 현재 모드 기준으로 표시할 데이터가 비어 있는지 여부 */
    val isEmpty: Boolean
        get() = if (isAppOverview) apps.isEmpty() else notifications.isEmpty()
}

/**
 * UI에서 ViewModel로 전달하는 모든 사용자 이벤트(단방향 데이터 흐름 Intent).
 */
sealed interface NotificationHistoryIntent {
    /** `onResume` 등에서 시스템 알림 접근 권한 상태를 확인했을 때 */
    data class AccessChecked(val granted: Boolean) : NotificationHistoryIntent
    /** 상단 탭에서 모두/앱별 모드를 선택했을 때 */
    data class DisplayModeSelected(val mode: NotificationDisplayMode) : NotificationHistoryIntent
    /** 앱별 목록에서 특정 앱을 선택해 상세 알림으로 진입했을 때 */
    data class AppOpened(val app: NotificationApp) : NotificationHistoryIntent
    /** 검색창 입력 텍스트가 변경되었을 때 */
    data class SearchChanged(val text: String) : NotificationHistoryIntent
    /** 설정 화면에서 특정 앱의 알림 수집 스위치를 토글했을 때 */
    data class CollectionChanged(val app: NotificationApp, val enabled: Boolean) : NotificationHistoryIntent
    /** 앱 상세 화면에서 앱 목록으로 뒤로 돌아갈 때 */
    data object AppClosed : NotificationHistoryIntent
    /** 옵션 메인 화면을 열 때 */
    data object SettingsOpened : NotificationHistoryIntent
    /** 옵션 메인 화면을 닫고 알림 기록 화면으로 돌아갈 때 */
    data object SettingsClosed : NotificationHistoryIntent
    /** 옵션 화면에서 '알림 저장 앱 관리' 화면으로 이동할 때 */
    data object CollectionSettingsOpened : NotificationHistoryIntent
    /** '알림 저장 앱 관리' 화면에서 옵션 메인 화면으로 돌아갈 때 */
    data object CollectionSettingsClosed : NotificationHistoryIntent
    /** 옵션 화면에서 '알림 보관 기간' 설정 화면으로 이동할 때 */
    data object RetentionSettingsOpened : NotificationHistoryIntent
    /** '알림 보관 기간' 설정 화면에서 옵션 메인 화면으로 돌아갈 때 */
    data object RetentionSettingsClosed : NotificationHistoryIntent
    /** '알림 보관 기간' 화면에서 보관 기간 옵션을 선택했을 때 */
    data class RetentionPeriodSelected(val period: NotificationRetentionPeriod) : NotificationHistoryIntent
    /** 목록 최하단에 도달해 다음 페이지([PAGE_SIZE])를 추가 로드할 때 */
    data object LoadMore : NotificationHistoryIntent
    /** 캘린더에서 특정 날짜([startMillis]..[endMillis])를 선택해 해당 날짜의 마지막 알림으로 이동할 때 */
    data class DateSelected(val startMillis: Long, val endMillis: Long) : NotificationHistoryIntent
    /** '전체 삭제' 확인 다이얼로그에서 삭제를 확정했을 때 */
    data object DeleteAllConfirmed : NotificationHistoryIntent
    /** 개별 알림 카드를 오른쪽으로 스와이프해 삭제할 때 */
    data class NotificationDeleted(val id: Long) : NotificationHistoryIntent
    /** 특정 앱의 알림 전체 삭제를 확정했을 때 */
    data class DeleteAppConfirmed(val packageName: String) : NotificationHistoryIntent
}

/**
 * 사용자가 요청한 현재 화면 탐색·필터링 조건을 보관하는 내부 상태.
 * [query] 프로퍼티를 통해 실제 DB 조회에 필요한 정규화된 [HistoryQuery]로 변환된다.
 */
private data class HistoryRequest(
    val mode: NotificationDisplayMode = NotificationDisplayMode.ALL,
    val selectedApp: NotificationApp? = null,
    val searchText: String = "",
    val limit: Int = PAGE_SIZE,
) {
    val openApp: NotificationApp?
        get() = selectedApp.takeIf { mode == NotificationDisplayMode.BY_APP }

    val isAppOverview: Boolean
        get() = mode == NotificationDisplayMode.BY_APP && openApp == null

    val query: HistoryQuery
        get() = HistoryQuery(
            isAppOverview = isAppOverview,
            packageName = openApp?.packageName,
            text = if (isAppOverview) "" else searchText.trim(),
            limit = limit,
        )
}

/** DB 조회 스트림을 구동하는 정규화된 쿼리 파라미터 */
private data class HistoryQuery(
    val isAppOverview: Boolean,
    val packageName: String?,
    val text: String,
    val limit: Int,
)

/** 특정 [HistoryQuery]에 대해 DB가 반환한 페이지 결과 묶음 */
private data class HistoryPage(
    val query: HistoryQuery,
    val rows: List<SavedNotification> = emptyList(),
    val apps: List<NotificationApp> = emptyList(),
)

/**
 * 알림 기록 조회, 검색, 페이징, 삭제, 이미지·아이콘 캐싱 및 앱별 수집 설정 상태를 관리하는 ViewModel.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class NotificationHistoryViewModel @Inject constructor(
    /** Room DB 알림·규칙·이미지 DAO */
    private val history: NotificationHistory,
    /** 알림 삭제 시 함께 정리해야 하는 `PendingIntent` 메모리 캐시 */
    private val launchStore: NotificationLaunchStore,
    /** 알림 보관 기간 설정 저장소 */
    private val retentionStore: NotificationRetentionStore,
    /** 설치된 앱 목록 및 아이콘 조회를 위한 Application Context */
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    /** 현재 설정된 알림 보관 기간 StateFlow */
    val retentionPeriod: StateFlow<NotificationRetentionPeriod> = retentionStore.period

    init {
        // 앱 시작 시 설정된 보관 기간이 지난 오래된 알림이 있다면 1회 정리한다.
        viewModelScope.launch {
            val cutoff = retentionStore.current().cutoffMillis() ?: return@launch
            try {
                history.deleteNotificationsOlderThan(cutoff)
            } catch (error: SQLiteException) {
                Log.e("NotificationHistory", "Failed to prune expired notifications", error)
            }
        }
    }
    /** 현재 탭·선택 앱·검색어·페이징 한도 요청 상태 */
    private val request = MutableStateFlow(HistoryRequest())

    /** 시스템 알림 접근 권한 허용 여부 */
    private val access = MutableStateFlow(false)

    /** 현재 열려 있는 옵션 화면 단계 (`null`이면 메인 알림 기록 화면) */
    private val _settingsDestination = MutableStateFlow<SettingsDestination?>(null)

    /** UI가 구독하는 옵션 화면 단계 StateFlow */
    val settingsDestination: StateFlow<SettingsDestination?> = _settingsDestination.asStateFlow()

    /** 설정 저장 실패 에러 배너 표시 여부 */
    private val settingsSaveFailed = MutableStateFlow(false)

    /** 삭제 실패 시 UI에 토스트 알림 및 스와이프 카드 원복을 전달하는 일회성 이벤트 스트림 */
    private val _deleteErrors = MutableSharedFlow<Long?>(extraBufferCapacity = 8)

    /** 삭제 실패 이벤트 Flow (개별 삭제 실패 시 해당 알림 ID, 전체·앱별 삭제 실패 시 `null`) */
    val deleteErrors: SharedFlow<Long?> = _deleteErrors.asSharedFlow()

    /** 삭제 성공 시 UI에 토스트 안내를 요청하는 일회성 이벤트 스트림 */
    private val _deleteCompleted = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /** UI가 구독해 삭제 완료 토스트를 표시하는 Flow */
    val deleteCompleted: SharedFlow<Unit> = _deleteCompleted.asSharedFlow()

    /** 캘린더 날짜 선택으로 이동해야 할 대상 알림 ID 이벤트 스트림 */
    private val _scrollToNotificationId = MutableSharedFlow<Long>(extraBufferCapacity = 4)

    /** UI가 구독해 해당 알림 위치로 스크롤하는 일회성 이벤트 Flow */
    val scrollToNotificationId: SharedFlow<Long> = _scrollToNotificationId.asSharedFlow()

    /** 선택한 날짜에 저장된 알림이 없을 때 토스트 안내를 요청하는 이벤트 스트림 */
    private val _dateNotFound = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** UI가 구독해 '선택한 날짜에 알림 없음' 토스트를 표시하는 Flow */
    val dateNotFound: SharedFlow<Unit> = _dateNotFound.asSharedFlow()

    /**
     * [request] 변화에 따라 DB에서 알림 목록 또는 앱 목록을 구독하는 내부 Flow.
     * - 검색어가 비어 있지 않을 때만 [SEARCH_DEBOUNCE_MS]만큼 디바운스해 과도한 DB 조회를 방지한다.
     * - `query.limit + 1`건을 조회해 다음 페이지 존재 여부(`hasMore`)를 판별한다.
     * - 결과가 방출될 때마다 표시될 앱들의 아이콘을 백그라운드에서 미리 로드(`prefetchIcons`)한다.
     */
    private val pages = request.map { it.query }
        .distinctUntilChanged()
        .debounce { query -> if (query.text.isEmpty()) 0L else SEARCH_DEBOUNCE_MS }
        .flatMapLatest<HistoryQuery, HistoryPage?> { query ->
            if (query.isAppOverview) {
                history.observeAppsWithNotifications().map { apps -> HistoryPage(query, apps = apps) }
            } else {
                history.observeRecent(query.packageName, query.text, query.limit + 1)
                    .map { rows -> HistoryPage(query, rows = rows) }
            }
        }
        .onEach { page ->
            if (page != null) {
                prefetchIcons(
                    page.rows.take(page.query.limit).map { it.packageName } +
                        page.apps.map { it.packageName }
                )
            }
        }
        .onStart { emit(null) }

    /**
     * 메인 화면이 구독하는 최종 UI 상태 StateFlow.
     * [request], [pages], [access]를 조합해 로딩·페이징·검색 상태를 일관되게 노출한다.
     */
    val state = combine(request, pages, access) { current, page, granted ->
        val query = current.query
        // limit만 증가한 더보기(LoadMore) 중에는 기존 페이지를 유지해 화면 깜빡임을 방지한다.
        val matchingPage = page?.takeIf {
            it.query.copy(limit = query.limit) == query
        }
        val rows = matchingPage?.rows.orEmpty()
        val visible = rows.take(matchingPage?.query?.limit ?: query.limit)
        val apps = matchingPage?.apps.orEmpty()
        NotificationHistoryState(
            notifications = visible,
            apps = apps,
            displayMode = current.mode,
            openApp = current.openApp,
            searchText = if (current.isAppOverview) "" else current.searchText,
            hasAccess = granted,
            isLoading = matchingPage == null,
            hasMore = !query.isAppOverview && matchingPage?.query == query && rows.size > query.limit,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationHistoryState())

    /**
     * 알림 수집 앱 관리 화면의 StateFlow.
     * [SettingsDestination.COLLECTION_APPS] 화면이 열려 있을 때만 DB 수집 규칙과 설치된 런처 앱 목록을
     * 병합·로케일 정렬([Collator])하여 방출하고, 그 외에는 `null`을 방출한다.
     */
    val settings = _settingsDestination.flatMapLatest { destination ->
        if (destination == SettingsDestination.COLLECTION_APPS) {
            combine(history.observeCollectionRules(), launcherApps(), settingsSaveFailed) {
                    savedRules, installedApps, saveFailed ->
                val rules = savedRules.associateBy { it.packageName }.toMutableMap()
                installedApps.forEach { app ->
                    rules[app.packageName] = rules[app.packageName]?.copy(appName = app.name)
                        ?: NotificationCollectionRule(app.packageName, app.name)
                }
                val collator = Collator.getInstance()
                val sorted = rules.values.sortedWith { first, second ->
                    val byName = collator.compare(first.appName, second.appName)
                    if (byName != 0) byName else first.packageName.compareTo(second.packageName)
                }
                NotificationSettingsState(sorted, saveFailed)
            }.onStart { emit(NotificationSettingsState()) }
        } else {
            flowOf(null)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 기기에 설치된 런처 실행 가능 앱 목록을 IO 스레드에서 조회하고,
     * 조회 완료 시 각 앱의 아이콘을 백그라운드에서 미리 캐싱한다.
     */
    private fun launcherApps() = flow {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val packageManager = context.packageManager
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .map { NotificationApp(it.packageName, packageManager.getApplicationLabel(it).toString()) }
        emit(apps)
    }.flowOn(Dispatchers.IO)
        .onEach { apps -> prefetchIcons(apps.map { it.packageName }) }

    /**
     * 디코딩된 알림 첨부 이미지 및 Large Icon의 메모리 LRU 캐시.
     * 최대 힙 메모리의 1/8(최소 8MB ~ 최대 32MB) 한도 내에서 KB 단위로 용량을 관리해
     * 스크롤 시 반복 디코딩과 깜빡임을 방지한다.
     */
    private val imageCache = object : LruCache<Long, NotificationImagesUi>(
        ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceIn(8 * 1024, 32 * 1024)
    ) {
        override fun sizeOf(key: Long, value: NotificationImagesUi): Int {
            val pictureBytes = value.picture?.allocationByteCount ?: 0
            val largeIconBytes = value.largeIcon?.allocationByteCount ?: 0
            return ((pictureBytes + largeIconBytes) / 1024).coerceAtLeast(1)
        }
    }

    /** 메모리 캐시에 이미 디코딩되어 있는 알림 이미지를 즉시 조회한다. (UI 초기값 용도) */
    fun getCachedPicture(notificationId: Long): NotificationImagesUi? = imageCache[notificationId]

    /**
     * 특정 알림 ID의 첨부 이미지 및 Large Icon을 관찰하고 [Bitmap]으로 디코딩해 반환한다.
     * 이미 [imageCache]에 동일한 이미지가 있으면 재디코딩을 생략하고 캐시 객체를 재사용한다.
     */
    fun observePicture(notificationId: Long): Flow<NotificationImagesUi> =
        history.observePicture(notificationId)
            .distinctUntilChanged()
            .map { saved ->
                if (saved == null) {
                    imageCache.remove(notificationId)
                    return@map NotificationImagesUi()
                }
                val cached = imageCache[notificationId]
                if (cached != null &&
                    (saved.picture == null) == (cached.picture == null) &&
                    (saved.largeIcon == null) == (cached.largeIcon == null)
                ) {
                    return@map cached
                }
                val decoded = NotificationImagesUi(
                    picture = saved.picture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) },
                    largeIcon = saved.largeIcon?.let { BitmapFactory.decodeByteArray(it, 0, it.size) },
                )
                if (decoded.picture != null || decoded.largeIcon != null) {
                    imageCache.put(notificationId, decoded)
                }
                decoded
            }
            .flowOn(Dispatchers.Default)

    /** 앱 아이콘 비트맵 메모리 캐시 (최대 256개 앱 보관) */
    private val iconCache = LruCache<String, Bitmap>(256)

    /**
     * 현재 IO 스레드에서 로딩 중인 앱 아이콘 작업 맵.
     * 프리페치와 UI의 동시 요청 시 같은 앱 아이콘을 중복 디코딩하지 않고 하나의 [Deferred]를 공유한다.
     */
    private val pendingIconLoads = ConcurrentHashMap<String, Deferred<Bitmap?>>()

    /** 캐시된 앱 아이콘을 동기적으로 즉시 조회한다. */
    fun getCachedAppIcon(packageName: String): Bitmap? = iconCache[packageName]

    /**
     * 패키지명에 해당하는 앱 아이콘을 128×128 [Bitmap]으로 로드해 [iconCache]에 저장한다.
     * 이미 로딩 중이면 기존 작업을 공유해 중복 디코딩을 방지하고, 미설치 앱이면 `null`을 반환한다.
     */
    suspend fun loadAppIcon(packageName: String): Bitmap? {
        iconCache[packageName]?.let { return it }
        val deferred = pendingIconLoads.computeIfAbsent(packageName) { pkg ->
            viewModelScope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
                try {
                    context.packageManager.getApplicationIcon(pkg).toBitmap(width = 128, height = 128)
                        .also { iconCache.put(pkg, it) }
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            }
        }
        deferred.invokeOnCompletion { pendingIconLoads.remove(packageName, deferred) }
        return deferred.await()
    }

    /** 아직 캐시되지 않은 앱 아이콘들을 백그라운드에서 미리 로드한다. */
    private fun prefetchIcons(packageNames: List<String>) {
        val toLoad = packageNames.distinct().filter { iconCache[it] == null }
        if (toLoad.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            for (pkg in toLoad) {
                loadAppIcon(pkg)
            }
        }
    }

    /**
     * UI에서 발생한 [NotificationHistoryIntent]를 받아 상태 변경 또는 DB 작업을 수행하는 단일 진입점.
     */
    fun dispatch(intent: NotificationHistoryIntent) {
        when (intent) {
            is NotificationHistoryIntent.AccessChecked -> access.value = intent.granted
            is NotificationHistoryIntent.DisplayModeSelected -> request.update {
                if (it.mode == intent.mode && it.selectedApp == null) {
                    it
                } else {
                    it.copy(mode = intent.mode, selectedApp = null, searchText = "", limit = PAGE_SIZE)
                }
            }
            is NotificationHistoryIntent.AppOpened -> request.update {
                it.copy(selectedApp = intent.app, searchText = "", limit = PAGE_SIZE)
            }
            is NotificationHistoryIntent.SearchChanged -> request.update {
                it.copy(searchText = intent.text, limit = PAGE_SIZE)
            }
            NotificationHistoryIntent.AppClosed -> request.update {
                it.copy(selectedApp = null, searchText = "", limit = PAGE_SIZE)
            }
            NotificationHistoryIntent.SettingsOpened -> {
                _settingsDestination.value = SettingsDestination.MENU
            }
            NotificationHistoryIntent.SettingsClosed -> {
                _settingsDestination.value = null
            }
            NotificationHistoryIntent.CollectionSettingsOpened -> {
                settingsSaveFailed.value = false
                _settingsDestination.value = SettingsDestination.COLLECTION_APPS
            }
            NotificationHistoryIntent.CollectionSettingsClosed -> {
                _settingsDestination.value = SettingsDestination.MENU
            }
            NotificationHistoryIntent.RetentionSettingsOpened -> {
                _settingsDestination.value = SettingsDestination.RETENTION
            }
            NotificationHistoryIntent.RetentionSettingsClosed -> {
                _settingsDestination.value = SettingsDestination.MENU
            }
            is NotificationHistoryIntent.RetentionPeriodSelected -> {
                retentionStore.set(intent.period)
                val cutoff = intent.period.cutoffMillis()
                if (cutoff != null) {
                    viewModelScope.launch {
                        try {
                            history.deleteNotificationsOlderThan(cutoff)
                            imageCache.evictAll()
                        } catch (error: SQLiteException) {
                            Log.e("NotificationHistory", "Failed to prune notifications after retention change", error)
                        }
                    }
                }
            }
            is NotificationHistoryIntent.CollectionChanged -> viewModelScope.launch {
                try {
                    history.setCollectionEnabled(intent.app, intent.enabled)
                    settingsSaveFailed.value = false
                } catch (_: SQLiteException) {
                    settingsSaveFailed.value = true
                }
            }
            NotificationHistoryIntent.LoadMore -> request.update { it.copy(limit = it.limit + PAGE_SIZE) }
            is NotificationHistoryIntent.DateSelected -> viewModelScope.launch {
                val query = request.value.query
                if (query.isAppOverview) return@launch
                try {
                    val target = history.findLatestInRange(
                        packageName = query.packageName,
                        query = query.text,
                        startMillis = intent.startMillis,
                        endMillis = intent.endMillis,
                    )
                    if (target == null) {
                        _dateNotFound.tryEmit(Unit)
                        return@launch
                    }
                    val newerCount = history.countNewerThan(
                        packageName = query.packageName,
                        query = query.text,
                        postedAt = target.postedAt,
                        id = target.id,
                    )
                    val requiredLimit = newerCount + PAGE_SIZE
                    request.update { current ->
                        if (current.limit >= requiredLimit) current else current.copy(limit = requiredLimit)
                    }
                    _scrollToNotificationId.tryEmit(target.id)
                } catch (error: SQLiteException) {
                    Log.e("NotificationHistory", "Failed to locate notification for date", error)
                }
            }
            NotificationHistoryIntent.DeleteAllConfirmed -> viewModelScope.launch {
                try {
                    history.deleteAllNotifications()
                    launchStore.clear()
                    imageCache.evictAll()
                    _deleteCompleted.tryEmit(Unit)
                } catch (error: SQLiteException) {
                    Log.e("NotificationHistory", "Failed to delete all notifications", error)
                    _deleteErrors.tryEmit(null)
                }
            }
            is NotificationHistoryIntent.NotificationDeleted -> viewModelScope.launch {
                try {
                    history.deleteNotification(intent.id)
                    launchStore.remove(intent.id)
                    imageCache.remove(intent.id)
                    _deleteCompleted.tryEmit(Unit)
                } catch (error: SQLiteException) {
                    Log.e("NotificationHistory", "Failed to delete notification ${intent.id}", error)
                    _deleteErrors.tryEmit(intent.id)
                }
            }
            is NotificationHistoryIntent.DeleteAppConfirmed -> viewModelScope.launch {
                try {
                    history.deleteNotificationsByPackage(intent.packageName)
                    launchStore.removeByPackage(intent.packageName)
                    imageCache.evictAll()
                    _deleteCompleted.tryEmit(Unit)
                } catch (error: SQLiteException) {
                    Log.e("NotificationHistory", "Failed to delete notifications for ${intent.packageName}", error)
                    _deleteErrors.tryEmit(null)
                }
            }
        }
    }
}
