package com.example.noticollector

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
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

private const val PAGE_SIZE = 50
private const val SEARCH_DEBOUNCE_MS = 250L

enum class NotificationDisplayMode { ALL, BY_APP }

data class NotificationSettingsState(
    val apps: List<NotificationCollectionRule>? = null,
    val saveFailed: Boolean = false,
)

data class NotificationImagesUi(
    val picture: Bitmap? = null,
    val largeIcon: Bitmap? = null,
)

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
    val isAppOverview: Boolean
        get() = displayMode == NotificationDisplayMode.BY_APP && openApp == null

    val isEmpty: Boolean
        get() = if (isAppOverview) apps.isEmpty() else notifications.isEmpty()
}

sealed interface NotificationHistoryIntent {
    data class AccessChecked(val granted: Boolean) : NotificationHistoryIntent
    data class DisplayModeSelected(val mode: NotificationDisplayMode) : NotificationHistoryIntent
    data class AppOpened(val app: NotificationApp) : NotificationHistoryIntent
    data class SearchChanged(val text: String) : NotificationHistoryIntent
    data class CollectionChanged(val app: NotificationApp, val enabled: Boolean) : NotificationHistoryIntent
    data object AppClosed : NotificationHistoryIntent
    data object SettingsOpened : NotificationHistoryIntent
    data object SettingsClosed : NotificationHistoryIntent
    data object LoadMore : NotificationHistoryIntent
    data object DeleteAllConfirmed : NotificationHistoryIntent
    data class NotificationDeleted(val id: Long) : NotificationHistoryIntent
    data class DeleteAppConfirmed(val packageName: String) : NotificationHistoryIntent
}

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

private data class HistoryQuery(
    val isAppOverview: Boolean,
    val packageName: String?,
    val text: String,
    val limit: Int,
)

private data class HistoryPage(
    val query: HistoryQuery,
    val rows: List<SavedNotification> = emptyList(),
    val apps: List<NotificationApp> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class NotificationHistoryViewModel @Inject constructor(
    private val history: NotificationHistory,
    private val launchStore: NotificationLaunchStore,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {
    private val request = MutableStateFlow(HistoryRequest())
    private val access = MutableStateFlow(false)
    private val settingsOpen = MutableStateFlow(false)
    private val settingsSaveFailed = MutableStateFlow(false)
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

    val state = combine(request, pages, access) { current, page, granted ->
        val query = current.query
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

    val settings = settingsOpen.flatMapLatest { open ->
        if (open) {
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

    private val imageCache = object : LruCache<Long, NotificationImagesUi>(
        ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceIn(8 * 1024, 32 * 1024)
    ) {
        override fun sizeOf(key: Long, value: NotificationImagesUi): Int {
            val pictureBytes = value.picture?.allocationByteCount ?: 0
            val largeIconBytes = value.largeIcon?.allocationByteCount ?: 0
            return ((pictureBytes + largeIconBytes) / 1024).coerceAtLeast(1)
        }
    }

    fun getCachedPicture(notificationId: Long): NotificationImagesUi? = imageCache[notificationId]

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

    private val iconCache = LruCache<String, Bitmap>(256)
    private val pendingIconLoads = ConcurrentHashMap<String, Deferred<Bitmap?>>()

    fun getCachedAppIcon(packageName: String): Bitmap? = iconCache[packageName]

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

    private fun prefetchIcons(packageNames: List<String>) {
        val toLoad = packageNames.distinct().filter { iconCache[it] == null }
        if (toLoad.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            for (pkg in toLoad) {
                loadAppIcon(pkg)
            }
        }
    }

    fun dispatch(intent: NotificationHistoryIntent) {
        when (intent) {
            is NotificationHistoryIntent.AccessChecked -> access.value = intent.granted
            is NotificationHistoryIntent.DisplayModeSelected -> request.update {
                if (it.mode == intent.mode) it else it.copy(mode = intent.mode, selectedApp = null, searchText = "", limit = PAGE_SIZE)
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
                settingsSaveFailed.value = false
                settingsOpen.value = true
            }
            NotificationHistoryIntent.SettingsClosed -> settingsOpen.value = false
            is NotificationHistoryIntent.CollectionChanged -> viewModelScope.launch {
                try {
                    history.setCollectionEnabled(intent.app, intent.enabled)
                    settingsSaveFailed.value = false
                } catch (_: SQLiteException) {
                    settingsSaveFailed.value = true
                }
            }
            NotificationHistoryIntent.LoadMore -> request.update { it.copy(limit = it.limit + PAGE_SIZE) }
            NotificationHistoryIntent.DeleteAllConfirmed -> viewModelScope.launch {
                try {
                    history.deleteAllNotifications()
                    launchStore.clear()
                    imageCache.evictAll()
                } catch (_: SQLiteException) {}
            }
            is NotificationHistoryIntent.NotificationDeleted -> viewModelScope.launch {
                try {
                    history.deleteNotification(intent.id)
                    launchStore.remove(intent.id)
                    imageCache.remove(intent.id)
                } catch (_: SQLiteException) {}
            }
            is NotificationHistoryIntent.DeleteAppConfirmed -> viewModelScope.launch {
                try {
                    history.deleteNotificationsByPackage(intent.packageName)
                    imageCache.evictAll()
                } catch (_: SQLiteException) {}
            }
        }
    }
}
