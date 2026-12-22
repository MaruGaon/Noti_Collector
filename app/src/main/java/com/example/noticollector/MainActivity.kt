package com.example.noticollector

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.noticollector.ui.theme.NotiCollectorTheme
import dagger.hilt.android.AndroidEntryPoint
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 앱의 단일 진입점 Activity.
 * Jetpack Compose 기반으로 알림 기록 화면([NotificationScreen])과
 * 앱별 수집 설정 화면([NotificationSettingsScreen])을 전환해 표시한다.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    /** 알림 카드 탭 시 원본 알림의 `PendingIntent`를 실행하기 위한 메모리 캐시 */
    @Inject lateinit var launchStore: NotificationLaunchStore

    /** 알림 목록, 검색, 설정 상태를 관리하는 ViewModel */
    private val viewModel: NotificationHistoryViewModel by viewModels()

    /** 현재 알림 접근 권한 허용 여부 (초기 프레임 깜빡임 방지를 위해 Activity에서 즉시 초기화) */
    private var hasAccess by mutableStateOf(false)

    /** 권한 안내 화면에서 시스템 설정으로 이동한 뒤 복귀 결과를 기다리는지 여부 */
    private var awaitingAccessResult = false

    /** 설정에서 필수 권한을 허용하지 않고 복귀했을 때 표시하는 안내 다이얼로그 상태 */
    private var showAccessRequiredDialog by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasAccess = hasNotificationAccess()
        viewModel.dispatch(NotificationHistoryIntent.AccessChecked(hasAccess))
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val settingsDestination by viewModel.settingsDestination.collectAsStateWithLifecycle()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val retentionPeriod by viewModel.retentionPeriod.collectAsStateWithLifecycle()
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            // 선택한 테마에 맞춰 상단 상태바 및 하단 내비게이션 바 아이콘 색상을 즉시 갱신한다.
            LaunchedEffect(isDarkTheme) {
                val style = if (isDarkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            val pendingDelete by viewModel.pendingDelete.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            // 알림 삭제 시 하단 Snackbar로 안내하고 오른쪽 끝 '삭제 취소' 버튼으로 복구할 수 있게 한다.
            LaunchedEffect(pendingDelete) {
                val pending = pendingDelete
                if (pending == null) {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    return@LaunchedEffect
                }
                val result = snackbarHostState.showSnackbar(
                    message = getString(R.string.delete_success),
                    actionLabel = getString(R.string.delete_undo),
                    duration = SnackbarDuration.Short,
                )
                when (result) {
                    SnackbarResult.ActionPerformed -> {
                        viewModel.dispatch(NotificationHistoryIntent.UndoDelete(pending.token))
                    }
                    SnackbarResult.Dismissed -> {
                        viewModel.dispatch(NotificationHistoryIntent.CommitDelete(pending.token))
                    }
                }
            }
            // 삭제 작업이 DB 오류로 실패했을 때 사용자에게 토스트로 안내한다.
            LaunchedEffect(Unit) {
                viewModel.deleteErrors.collect {
                    Toast.makeText(applicationContext, R.string.delete_failed, Toast.LENGTH_SHORT).show()
                }
            }
            // 캘린더에서 선택한 날짜에 저장된 알림이 없을 때 사용자에게 토스트로 안내한다.
            LaunchedEffect(Unit) {
                viewModel.dateNotFound.collect {
                    Toast.makeText(applicationContext, R.string.date_picker_empty, Toast.LENGTH_SHORT).show()
                }
            }
            // 설정 화면을 열었다가 돌아와도 알림 목록의 스크롤 위치를 유지하기 위한 SaveableStateHolder
            val historyStateHolder = rememberSaveableStateHolder()
            NotiCollectorTheme(darkTheme = isDarkTheme) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                ) { innerPadding ->
                    when {
                        !hasAccess -> {
                            NotificationPermissionScreen(
                                onConfirm = {
                                    awaitingAccessResult = true
                                    openNotificationSettings()
                                },
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                        settingsDestination == SettingsDestination.MENU -> {
                            NotificationOptionsScreen(
                                retentionPeriod = retentionPeriod,
                                themeMode = themeMode,
                                onIntent = viewModel::dispatch,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                        settingsDestination == SettingsDestination.COLLECTION_APPS -> {
                            NotificationSettingsScreen(
                                state = settings ?: NotificationSettingsState(),
                                onIntent = viewModel::dispatch,
                                loadAppIcon = viewModel::loadAppIcon,
                                getCachedAppIcon = viewModel::getCachedAppIcon,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                        settingsDestination == SettingsDestination.RETENTION -> {
                            NotificationRetentionScreen(
                                selectedPeriod = retentionPeriod,
                                onIntent = viewModel::dispatch,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                        settingsDestination == SettingsDestination.THEME -> {
                            NotificationThemeScreen(
                                selectedMode = themeMode,
                                onIntent = viewModel::dispatch,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                        else -> {
                            historyStateHolder.SaveableStateProvider("history") {
                                NotificationScreen(
                                    state = state,
                                    onIntent = viewModel::dispatch,
                                    openSettings = ::openNotificationSettings,
                                    openNotification = ::openNotification,
                                    observePicture = viewModel::observePicture,
                                    getCachedPicture = viewModel::getCachedPicture,
                                    loadAppIcon = viewModel::loadAppIcon,
                                    getCachedAppIcon = viewModel::getCachedAppIcon,
                                    deleteErrors = viewModel.deleteErrors,
                                    scrollToNotificationId = viewModel.scrollToNotificationId,
                                    onImageLongClick = ::saveNotificationImage,
                                    modifier = Modifier.padding(innerPadding)
                                )
                            }
                        }
                    }
                }
                if (showAccessRequiredDialog && !hasAccess) {
                    AccessRequiredDialog(
                        onDismiss = {
                            showAccessRequiredDialog = false
                            finish()
                        }
                    )
                }
            }
        }
    }

    /**
     * 화면에 복귀할 때마다 시스템의 '알림 접근' 권한 허용 여부를 다시 검사한다.
     * 권한 안내 화면에서 설정으로 이동했다가 미허용 상태로 돌아온 경우 필수 권한 안내 다이얼로그를 띄운다.
     */
    override fun onResume() {
        super.onResume()
        val granted = hasNotificationAccess()
        hasAccess = granted
        viewModel.dispatch(NotificationHistoryIntent.AccessChecked(granted))
        if (awaitingAccessResult) {
            awaitingAccessResult = false
            if (!granted) {
                showAccessRequiredDialog = true
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            viewModel.dispatch(NotificationHistoryIntent.CommitPendingDelete)
        }
    }

    /** 현재 이 앱에 시스템 '알림 접근' 권한이 허용되어 있는지 반환한다. */
    private fun hasNotificationAccess(): Boolean =
        packageName in NotificationManagerCompat.getEnabledListenerPackages(this)

    /** 안드로이드 시스템의 '알림 접근' 설정 화면으로 이동한다. */
    private fun openNotificationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 알림 카드를 탭했을 때 원본 알림 화면 또는 해당 앱을 실행한다.
     *
     * 1. [launchStore]에 캐시된 [PendingIntent]가 있으면 우선 실행해 원본 화면으로 바로 이동한다.
     * 2. 만료·취소되었거나 캐시에 없으면 패키지명의 런처 인텐트로 해당 앱을 대신 실행한다.
     *
     * @param notification 사용자가 탭한 알림 레코드 (`id`로 캐시된 `PendingIntent` 조회, `packageName`으로 앱 실행 폴백)
     */
    private fun openNotification(notification: SavedNotification) {
        val pendingIntent = launchStore.get(notification.id)
        if (pendingIntent != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    } else {
                        @Suppress("DEPRECATION")
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    }
                    val options = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(mode)
                    pendingIntent.send(this, 0, null, null, null, null, options.toBundle())
                } else {
                    pendingIntent.send()
                }
                return
            } catch (_: PendingIntent.CanceledException) {
                launchStore.remove(notification.id)
            } catch (_: SecurityException) {
                launchStore.remove(notification.id)
            }
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(notification.packageName)
        if (launchIntent != null) {
            try {
                startActivity(launchIntent)
                return
            } catch (_: ActivityNotFoundException) {}
        }
        Toast.makeText(this, R.string.cannot_open_notification_app, Toast.LENGTH_SHORT).show()
    }

    /**
     * 알림 카드의 이미지를 길게 눌렀을 때 IO 스레드에서 기기 갤러리(`Pictures/NotiCollector`)로 저장하고
     * 결과를 토스트로 안내한다.
     *
     * @param bitmap 갤러리에 PNG 파일로 저장할 디코딩된 알림 이미지 [Bitmap]
     */
    private fun saveNotificationImage(bitmap: Bitmap) {
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                saveBitmapToGallery(applicationContext, bitmap)
            }
            val messageRes = if (saved) R.string.image_saved else R.string.image_save_failed
            Toast.makeText(this@MainActivity, messageRes, Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * 알림 기록 메인 화면의 최상위 Composable.
 *
 * - 탭별·앱별 스크롤 상태([LazyListState])를 독립적으로 유지한다.
 * - 스크롤이 내려간 상태에서는 우측 하단에 '맨 위로 이동' FAB을 표시한다.
 * - 전체 삭제 및 앱별 삭제 확인 다이얼로그 상태를 관리한다.
 *
 * @param state 현재 알림 목록, 앱 목록, 보기 모드, 검색어, 권한·로딩·페이징 상태를 담은 [NotificationHistoryState]
 * @param onIntent 탭 전환, 검색, 삭제, 페이징 등 사용자 이벤트를 ViewModel로 전달하는 콜백
 * @param openSettings 시스템 '알림 접근' 설정 화면을 여는 콜백 (권한 안내 카드 버튼에서 사용)
 * @param openNotification 알림 카드를 탭했을 때 원본 `PendingIntent` 또는 해당 앱을 실행하는 콜백
 * @param observePicture 알림 ID를 전달받아 첨부 이미지와 Large Icon 변화를 관찰하는 Flow 생성 함수
 * @param getCachedPicture 알림 ID를 전달받아 메모리 캐시에 디코딩된 이미지를 즉시 조회하는 함수 (초기값 용도)
 * @param loadAppIcon 패키지명을 전달받아 앱 아이콘 [Bitmap]을 비동기로 로드하는 함수
 * @param getCachedAppIcon 패키지명을 전달받아 메모리 캐시된 앱 아이콘을 즉시 조회하는 함수
 * @param deleteErrors DB 삭제 실패 시 실패한 알림 ID(전체·앱별 삭제는 `null`)를 전달하는 이벤트 Flow
 * @param scrollToNotificationId 캘린더 날짜 선택 후 스크롤 이동할 대상 알림 ID를 전달하는 이벤트 Flow
 * @param onImageLongClick 알림 카드의 이미지를 길게 눌렀을 때 해당 [Bitmap]을 갤러리에 저장하는 콜백
 * @param modifier 외부에서 전달받는 레이아웃 [Modifier] (주로 `Scaffold`의 `innerPadding`)
 */
@Composable
private fun NotificationScreen(
    state: NotificationHistoryState,
    onIntent: (NotificationHistoryIntent) -> Unit,
    openSettings: () -> Unit,
    openNotification: (SavedNotification) -> Unit,
    observePicture: (Long) -> Flow<NotificationImagesUi>,
    getCachedPicture: (Long) -> NotificationImagesUi?,
    loadAppIcon: suspend (String) -> Bitmap?,
    getCachedAppIcon: (String) -> Bitmap?,
    deleteErrors: Flow<Long?>,
    scrollToNotificationId: Flow<Long>,
    onImageLongClick: (Bitmap) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 앱별 상세 화면에서 시스템 뒤로가기 버튼을 누르면 앱 목록으로 복귀한다.
    BackHandler(enabled = state.openApp != null) {
        onIntent(NotificationHistoryIntent.AppClosed)
    }
    /** '모두' 탭의 스크롤 상태 */
    val allListState = rememberLazyListState()
    /** '앱별' 탭의 앱 목록 스크롤 상태 */
    val appOverviewListState = rememberLazyListState()
    /** 특정 앱 상세 알림 목록의 스크롤 상태 (다른 앱을 열 때마다 초기화됨) */
    val appDetailListState = key(state.openApp?.packageName) {
        rememberLazyListState()
    }
    val listState = when {
        state.displayMode == NotificationDisplayMode.ALL -> allListState
        state.isAppOverview -> appOverviewListState
        else -> appDetailListState
    }
    val scope = rememberCoroutineScope()
    /** 목록이 위로 스크롤 가능한 상태일 때만 맨 위로 이동 FAB을 표시하기 위한 파생 상태 */
    val showScrollToTop by remember(listState) {
        derivedStateOf { listState.canScrollBackward }
    }
    /** '전체 삭제' 확인 다이얼로그 표시 여부 */
    var confirmDeleteAll by remember { mutableStateOf(false) }
    /** '앱별 알림 삭제' 확인 다이얼로그 대상 앱 (`null`이면 숨김) */
    var confirmDeleteApp by remember { mutableStateOf<NotificationApp?>(null) }
    Box(modifier.fillMaxSize().imePadding()) {
        NotificationList(
            state = state,
            openSettings = openSettings,
            onIntent = onIntent,
            onDeleteAllClick = { confirmDeleteAll = true },
            onDeleteAppClick = { confirmDeleteApp = it },
            onNotificationClick = openNotification,
            observePicture = observePicture,
            getCachedPicture = getCachedPicture,
            loadAppIcon = loadAppIcon,
            getCachedAppIcon = getCachedAppIcon,
            deleteErrors = deleteErrors,
            scrollToNotificationId = scrollToNotificationId,
            onImageLongClick = onImageLongClick,
            listState = listState,
        )
        if (showScrollToTop) {
            SmallFloatingActionButton(
                onClick = { scope.launch { listState.smoothScrollToItem(0) } },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_up),
                    contentDescription = stringResource(R.string.scroll_to_top)
                )
            }
        }
    }
    if (confirmDeleteAll) {
        DeleteConfirmDialog(
            title = stringResource(R.string.delete_all_confirm_title),
            message = stringResource(R.string.delete_all_confirm_message),
            onConfirm = {
                confirmDeleteAll = false
                onIntent(NotificationHistoryIntent.DeleteAllConfirmed)
            },
            onDismiss = { confirmDeleteAll = false },
        )
    }
    confirmDeleteApp?.let { app ->
        DeleteConfirmDialog(
            title = stringResource(R.string.delete_app_confirm_title),
            message = stringResource(R.string.delete_app_confirm_message, app.name),
            onConfirm = {
                confirmDeleteApp = null
                onIntent(NotificationHistoryIntent.DeleteAppConfirmed(app.packageName))
            },
            onDismiss = { confirmDeleteApp = null },
        )
    }
}

/**
 * 앱 시작 시 '알림 접근' 권한이 없을 때 표시하는 전체 화면 권한 안내 페이지.
 * 필수 접근 권한의 목적을 안내하고, 하단 '확인' 버튼으로 시스템 알림 접근 설정 화면으로 이동한다.
 *
 * @param onConfirm 하단 '확인' 버튼을 눌렀을 때 시스템 알림 접근 설정 화면으로 이동시키는 콜백
 * @param modifier 외부에서 전달받는 레이아웃 [Modifier] (주로 `Scaffold`의 `innerPadding`)
 */
@Composable
internal fun NotificationPermissionScreen(
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp)
        ) {
            Text(
                text = stringResource(R.string.permission_guide_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.permission_guide_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(32.dp))
            Text(
                text = stringResource(R.string.permission_required_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = stringResource(R.string.permission_notification_label),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(88.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.permission_notification_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.permission_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = onConfirm,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RectangleShape,
        ) {
            Text(
                text = stringResource(R.string.permission_confirm),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/**
 * 시스템 설정에서 필수 권한('알림 접근')을 허용하지 않고 복귀했을 때 표시하는 안내 다이얼로그.
 * 확인을 누르면 앱을 종료한다.
 *
 * @param onDismiss 다이얼로그 '확인' 버튼 클릭 또는 바깥 영역 터치 시 다이얼로그를 닫고 앱을 종료하는 콜백
 */
@Composable
internal fun AccessRequiredDialog(
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.permission_required_dialog_title)) },
        text = { Text(stringResource(R.string.permission_required_dialog_message)) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.permission_confirm))
            }
        }
    )
}

/**
 * 알림 전체 삭제 또는 특정 앱 알림 삭제 전 사용자 확인을 받는 공통 AlertDialog.
 *
 * @param title 다이얼로그 상단에 표시할 제목 문자열 (예: '전체 알림 기록 삭제')
 * @param message 삭제 대상과 영향을 안내하는 본문 메시지 문자열
 * @param onConfirm '삭제' 버튼을 눌렀을 때 실제 삭제 처리를 진행하는 콜백
 * @param onDismiss '취소' 버튼 클릭 또는 바깥 영역 터치 시 다이얼로그를 닫는 콜백
 */
@Composable
private fun DeleteConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(R.string.delete_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.delete_cancel))
            }
        }
    )
}

/**
 * 리스트 상단에 고정(`stickyHeader`)되는 검색창, 보기 모드 탭(모두/앱별),
 * 설정 버튼 및 삭제 액션 바를 렌더링한다.
 *
 * @param state 검색어, 보기 모드, 선택된 앱, 개요 화면 여부 등을 담은 [NotificationHistoryState]
 * @param currentVisibleDate 현재 화면 최상단에 보이는 알림의 날짜 문자열 (`null`이면 날짜 버튼 숨김)
 * @param onDateClick 상단 날짜 텍스트를 탭했을 때 캘린더 날짜 선택 다이얼로그를 여는 콜백
 * @param onIntent 검색어 변경, 탭 전환, 옵션 화면 열기 이벤트를 ViewModel로 전달하는 콜백
 * @param onDeleteAllClick '모두' 탭의 '전체 삭제' 버튼을 눌렀을 때 확인 다이얼로그를 여는 콜백
 * @param onDeleteAppClick '앱별' 상세 화면의 '삭제' 버튼을 눌렀을 때 해당 [NotificationApp] 삭제 확인 다이얼로그를 여는 콜백
 */
@Composable
private fun NotificationFilters(
    state: NotificationHistoryState,
    currentVisibleDate: String?,
    onDateClick: () -> Unit,
    onIntent: (NotificationHistoryIntent) -> Unit,
    onDeleteAllClick: () -> Unit,
    onDeleteAppClick: (NotificationApp) -> Unit,
) {
    // 헤더 빈 공간을 탭했을 때 뒤쪽에 스크롤되어 있는 알림 카드가 클릭되지 않도록 터치 이벤트를 소비한다.
    val headerInteractionSource = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .clickable(interactionSource = headerInteractionSource, indication = null) {}
    ) {
        OutlinedTextField(
            value = state.searchText,
            onValueChange = { onIntent(NotificationHistoryIntent.SearchChanged(it)) },
            enabled = !state.isAppOverview,
            singleLine = true,
            label = {
                Text(
                    stringResource(
                        if (state.isAppOverview) R.string.search_open_app else R.string.search_notifications
                    )
                )
            },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            trailingIcon = {
                IconButton(onClick = { onIntent(NotificationHistoryIntent.SettingsOpened) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.collection_settings),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
        PrimaryTabRow(selectedTabIndex = state.displayMode.ordinal) {
            Tab(
                selected = state.displayMode == NotificationDisplayMode.ALL,
                onClick = {
                    onIntent(NotificationHistoryIntent.DisplayModeSelected(NotificationDisplayMode.ALL))
                },
                text = { Text(stringResource(R.string.view_all)) }
            )
            Tab(
                selected = state.displayMode == NotificationDisplayMode.BY_APP,
                onClick = {
                    onIntent(NotificationHistoryIntent.DisplayModeSelected(NotificationDisplayMode.BY_APP))
                },
                text = { Text(stringResource(R.string.view_by_app)) }
            )
        }
        if (state.displayMode == NotificationDisplayMode.ALL) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentVisibleDate != null) {
                    Text(
                        text = currentVisibleDate,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClick = onDateClick)
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                TextButton(
                    onClick = onDeleteAllClick,
                    enabled = !state.isLoading && (state.notifications.isNotEmpty() || state.searchText.isNotBlank()),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete_all))
                }
            }
        }
        state.openApp?.let { app ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (currentVisibleDate != null) {
                    Text(
                        text = currentVisibleDate,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClick = onDateClick)
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    )
                }
                Text(
                    text = app.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                TextButton(
                    onClick = { onDeleteAppClick(app) },
                    enabled = !state.isLoading && (state.notifications.isNotEmpty() || state.searchText.isNotBlank()),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete_app_notifications))
                }
            }
        }
    }
}

/**
 * 필터 헤더, 권한 안내 카드, 로딩/빈 상태 안내, 앱 목록 또는 알림 카드 리스트를 렌더링하는 [LazyColumn].
 * 리스트 최하단 아이템이 화면에 노출되면 자동으로 [NotificationHistoryIntent.LoadMore]를 발생시켜 페이징을 수행한다.
 *
 * @param state 알림 목록, 앱 목록, 로딩·빈 상태·페이징 여부를 담은 [NotificationHistoryState]
 * @param openSettings 권한 미허용 시 표시되는 안내 카드에서 시스템 설정 화면을 여는 콜백
 * @param onIntent 검색, 탭 전환, 앱 열기, 페이징, 날짜 이동, 개별 삭제 이벤트를 전달하는 콜백
 * @param onDeleteAllClick 상단 '전체 삭제' 버튼 클릭 시 확인 다이얼로그를 띄우는 콜백
 * @param onDeleteAppClick 앱 상세 상단 '삭제' 버튼 클릭 시 해당 앱 삭제 확인 다이얼로그를 띄우는 콜백
 * @param onNotificationClick 알림 카드를 탭했을 때 원본 알림 화면 또는 해당 앱을 실행하는 콜백
 * @param observePicture 알림 ID별 첨부 이미지·Large Icon 변화를 관찰하는 Flow 생성 함수
 * @param getCachedPicture 알림 ID별 메모리 캐시된 이미지를 즉시 조회하는 함수
 * @param loadAppIcon 패키지명별 앱 아이콘 [Bitmap]을 비동기로 로드하는 함수
 * @param getCachedAppIcon 패키지명별 메모리 캐시된 앱 아이콘을 즉시 조회하는 함수
 * @param deleteErrors 스와이프 삭제 실패 시 해당 카드 위치를 원복하기 위해 구독하는 실패 알림 ID Flow
 * @param scrollToNotificationId 캘린더 날짜 선택 후 해당 알림 위치로 스크롤하기 위해 구독하는 대상 알림 ID Flow
 * @param onImageLongClick 알림 카드의 이미지를 길게 눌렀을 때 갤러리에 저장하는 콜백
 * @param listState 현재 탭·화면(모두/앱 개요/앱 상세)에 대응하는 [LazyListState]
 */
@Composable
private fun NotificationList(
    state: NotificationHistoryState,
    openSettings: () -> Unit,
    onIntent: (NotificationHistoryIntent) -> Unit,
    onDeleteAllClick: () -> Unit,
    onDeleteAppClick: (NotificationApp) -> Unit,
    onNotificationClick: (SavedNotification) -> Unit,
    observePicture: (Long) -> Flow<NotificationImagesUi>,
    getCachedPicture: (Long) -> NotificationImagesUi?,
    loadAppIcon: suspend (String) -> Bitmap?,
    getCachedAppIcon: (String) -> Bitmap?,
    deleteErrors: Flow<Long?>,
    scrollToNotificationId: Flow<Long>,
    onImageLongClick: (Bitmap) -> Unit,
    listState: LazyListState,
) {
    /** 로케일 변경 시에만 재생성해 모든 알림 카드에서 공유하는 날짜·시각 포맷터 */
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dateFormat = remember(configuration) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    }
    /** 상단 액션 바에 현재 스크롤 중인 알림의 날짜를 표시하기 위한 날짜 포맷터 */
    val headerDateFormat = remember(configuration) {
        DateFormat.getDateInstance(DateFormat.LONG)
    }
    val todayLabel = stringResource(R.string.date_today)
    val yesterdayLabel = stringResource(R.string.date_yesterday)
    /** 알림 목록 사이에 날짜 구분선 헤더(오늘, 어제, M월 d일 등)를 삽입한 타임라인 표시 목록 */
    val timelineItems = remember(state.notifications, configuration, todayLabel, yesterdayLabel) {
        buildTimelineItems(state.notifications, context, todayLabel, yesterdayLabel)
    }
    /** 현재 화면(고정 헤더 바로 아래)에 보이고 있는 첫 번째 알림의 수신 시각 */
    val currentVisiblePostedAt by remember(listState, state.notifications, state.isAppOverview) {
        derivedStateOf {
            if (state.isAppOverview || state.notifications.isEmpty()) return@derivedStateOf null
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            val headerBottom = visibleItems.firstOrNull { it.key == "history_filters" }
                ?.let { it.offset + it.size } ?: 0
            val firstVisibleId = visibleItems
                .firstOrNull { it.key is Long && (it.offset + it.size) > headerBottom }
                ?.key as? Long
                ?: visibleItems.firstOrNull { it.key is Long }?.key as? Long
            firstVisibleId?.let { id ->
                state.notifications.firstOrNull { it.id == id }?.postedAt
            } ?: state.notifications.firstOrNull()?.postedAt
        }
    }
    val currentVisibleDate = remember(currentVisiblePostedAt, headerDateFormat) {
        currentVisiblePostedAt?.let { headerDateFormat.format(Date(it)) }
    }
    /** 캘린더 날짜 선택 다이얼로그 표시 여부 */
    var showDatePicker by remember { mutableStateOf(false) }
    val latestTimelineItems by rememberUpdatedState(timelineItems)
    val latestHasAccess by rememberUpdatedState(state.hasAccess)

    // 캘린더에서 선택한 날짜의 알림 ID를 수신하면, 목록에 로드될 때까지 기다린 뒤 고정 헤더 바로 아래로 스크롤한다.
    LaunchedEffect(scrollToNotificationId, listState) {
        scrollToNotificationId.collectLatest { targetId ->
            val targetItemIndex = snapshotFlow {
                latestTimelineItems.indexOfFirst {
                    it is HistoryListItem.NotificationItem && it.notification.id == targetId
                }
            }.first { it >= 0 }
            // 대상 알림 바로 위가 해당 날짜의 구분선 헤더이면 헤더가 함께 보이도록 그 위치로 맞춘다.
            val scrollTargetIndex = if (targetItemIndex > 0 &&
                latestTimelineItems[targetItemIndex - 1] is HistoryListItem.DateHeader
            ) {
                targetItemIndex - 1
            } else {
                targetItemIndex
            }
            val headerOffset = 1 + if (!latestHasAccess) 1 else 0
            val headerHeight = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == "history_filters" }?.size ?: 0
            listState.smoothScrollToItem(
                index = headerOffset + scrollTargetIndex,
                scrollOffset = -headerHeight,
            )
        }
    }

    val lastNotificationId = state.notifications.lastOrNull()?.id
    // 마지막 알림 카드가 보이고 더 이상 아래로 스크롤할 수 없을 때 다음 페이지를 요청한다.
    LaunchedEffect(listState, state.hasMore, lastNotificationId) {
        if (!state.hasMore || lastNotificationId == null) return@LaunchedEffect

        snapshotFlow {
            !listState.canScrollForward &&
                listState.layoutInfo.visibleItemsInfo.any { it.key == lastNotificationId }
        }.first { it }
        onIntent(NotificationHistoryIntent.LoadMore)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = if (state.isEmpty) 20.dp else 72.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        stickyHeader(key = "history_filters") {
            NotificationFilters(
                state = state,
                currentVisibleDate = currentVisibleDate,
                onDateClick = { showDatePicker = true },
                onIntent = onIntent,
                onDeleteAllClick = onDeleteAllClick,
                onDeleteAppClick = onDeleteAppClick,
            )
        }
        if (!state.hasAccess) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.access_description))
                        Button(onClick = openSettings) {
                            Text(stringResource(R.string.open_access_settings))
                        }
                    }
                }
            }
        }
        when {
            state.isLoading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.isEmpty -> item {
                Text(
                    text = stringResource(
                        if (!state.isAppOverview && state.searchText.isNotBlank()) {
                            R.string.empty_search
                        } else {
                            R.string.empty_history
                        }
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
            state.isAppOverview -> {
                items(state.apps, key = { it.packageName }) { app ->
                    NotificationAppRow(app, loadAppIcon, getCachedAppIcon) {
                        onIntent(NotificationHistoryIntent.AppOpened(app))
                    }
                }
            }
            else -> {
                items(timelineItems, key = { it.key }) { item ->
                    when (item) {
                        is HistoryListItem.DateHeader -> {
                            NotificationDateDivider(
                                label = item.label,
                                isFirst = item.isFirst,
                                modifier = Modifier.animateItem(),
                            )
                        }
                        is HistoryListItem.NotificationItem -> {
                            val notification = item.notification
                            SwipeToDismissNotificationCard(
                                notification = notification,
                                dateFormat = dateFormat,
                                observePicture = observePicture,
                                getCachedPicture = getCachedPicture,
                                loadAppIcon = loadAppIcon,
                                getCachedAppIcon = getCachedAppIcon,
                                deleteErrors = deleteErrors,
                                onClick = { onNotificationClick(notification) },
                                onImageLongClick = onImageLongClick,
                                onDelete = { onIntent(NotificationHistoryIntent.NotificationDeleted(notification.id)) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }
    if (showDatePicker) {
        NotificationDatePickerDialog(
            initialLocalMillis = currentVisiblePostedAt,
            onDateSelected = { startMillis, endMillis ->
                showDatePicker = false
                onIntent(NotificationHistoryIntent.DateSelected(startMillis, endMillis))
            },
            onDismiss = { showDatePicker = false },
        )
    }
}

/**
 * 상단 날짜 텍스트를 탭했을 때 띄우는 캘린더 날짜 선택 다이얼로그.
 * Material 3 [DatePicker]의 UTC 자정 값을 기기 로컬 타임존의 하루 범위(`00:00:00.000`~`23:59:59.999`)로 변환해 전달한다.
 *
 * @param initialLocalMillis 캘린더를 열었을 때 기본 선택해 둘 로컬 기준 시각(Epoch ms, `null`이면 현재 시각 사용)
 * @param onDateSelected '이동' 버튼을 눌렀을 때 선택한 날짜의 로컬 시작 시각(`startMillis`)과 종료 시각(`endMillis`)을 전달하는 콜백
 * @param onDismiss '취소' 버튼 클릭, 바깥 영역 터치 또는 날짜 미선택 시 다이얼로그를 닫는 콜백
 */
@Composable
private fun NotificationDatePickerDialog(
    initialLocalMillis: Long?,
    onDateSelected: (startMillis: Long, endMillis: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialUtcMillis = remember(initialLocalMillis) {
        localMillisToUtcDateMillis(initialLocalMillis ?: System.currentTimeMillis())
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val selectedUtc = datePickerState.selectedDateMillis
                    if (selectedUtc != null) {
                        val (start, end) = utcDateMillisToLocalDayRange(selectedUtc)
                        onDateSelected(start, end)
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text(stringResource(R.string.date_picker_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.date_picker_cancel))
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

/**
 * 로컬 시각(Epoch ms)의 연·월·일을 UTC 자정 밀리초로 변환한다. (`DatePicker` 초기 선택 날짜용)
 *
 * @param localMillis 변환할 기기 로컬 타임존 기준 시각(Epoch ms)
 */
private fun localMillisToUtcDateMillis(localMillis: Long): Long {
    val localCal = Calendar.getInstance().apply { timeInMillis = localMillis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(
            localCal.get(Calendar.YEAR),
            localCal.get(Calendar.MONTH),
            localCal.get(Calendar.DAY_OF_MONTH),
        )
    }.timeInMillis
}

/**
 * `DatePicker`가 반환한 UTC 자정 밀리초를 기기 로컬 타임존의 해당 날짜 시작~끝 시각(ms)으로 변환한다.
 *
 * @param utcMillis `DatePicker`에서 사용자가 선택한 날짜의 UTC 자정 시각(Epoch ms)
 */
private fun utcDateMillisToLocalDayRange(utcMillis: Long): Pair<Long, Long> {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    val year = utcCal.get(Calendar.YEAR)
    val month = utcCal.get(Calendar.MONTH)
    val day = utcCal.get(Calendar.DAY_OF_MONTH)
    val start = Calendar.getInstance().apply {
        clear()
        set(year, month, day, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val end = Calendar.getInstance().apply {
        clear()
        set(year, month, day, 23, 59, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis
    return start to end
}

/**
 * [LazyColumn]에서 먼 거리 이동 시 중간 카드들의 불필요한 컴포지션·이미지 디코딩으로 인한
 * 끊김을 줄이기 위해, 10개 이상 떨어진 위치는 목표 직전(6개 앞/뒤)으로 먼저 이동한 뒤
 * 마지막 구간을 부드럽게 애니메이션 스크롤한다.
 *
 * @param index 스크롤하여 이동할 목표 아이템의 `LazyColumn` 인덱스
 * @param scrollOffset 목표 아이템 상단에 적용할 추가 픽셀 오프셋 (기본값 `0`, 고정 헤더 높이 보정 등에 사용)
 */
private suspend fun LazyListState.smoothScrollToItem(
    index: Int,
    scrollOffset: Int = 0,
) {
    val totalCount = layoutInfo.totalItemsCount
    if (totalCount <= 0) return
    val clampedIndex = index.coerceIn(0, totalCount - 1)
    val distance = abs(clampedIndex - firstVisibleItemIndex)
    if (distance > 10) {
        val preJumpIndex = if (clampedIndex > firstVisibleItemIndex) {
            (clampedIndex - 6).coerceAtLeast(0)
        } else {
            (clampedIndex + 6).coerceAtMost(totalCount - 1)
        }
        scrollToItem(index = preJumpIndex)
    }
    animateScrollToItem(index = clampedIndex, scrollOffset = scrollOffset)
}

/** 알림 타임라인 [LazyColumn]에 표시되는 항목 (날짜 구분선 헤더 또는 개별 알림 카드) */
private sealed interface HistoryListItem {
    val key: Any

    data class DateHeader(
        val dayKey: Int,
        val label: String,
        val isFirst: Boolean,
    ) : HistoryListItem {
        override val key: Any get() = "date_$dayKey"
    }

    data class NotificationItem(
        val notification: SavedNotification,
    ) : HistoryListItem {
        override val key: Any get() = notification.id
    }
}

/**
 * 시간순 알림 목록 사이에 날짜가 바뀌는 지점마다 `오늘`, `어제`, `12월 2일`(작년 이전은 연도 포함)
 * 구분선 헤더 항목을 삽입한 타임라인 리스트를 생성한다.
 *
 * @param notifications 최신순으로 정렬된 알림 레코드 목록
 * @param context 로케일에 맞는 날짜 포맷팅([DateUtils.formatDateTime])에 사용할 [Context]
 * @param todayLabel 오늘 날짜 구분선에 표시할 문자열 리소스 값 (예: `"오늘"`)
 * @param yesterdayLabel 어제 날짜 구분선에 표시할 문자열 리소스 값 (예: `"어제"`)
 */
private fun buildTimelineItems(
    notifications: List<SavedNotification>,
    context: Context,
    todayLabel: String,
    yesterdayLabel: String,
): List<HistoryListItem> {
    if (notifications.isEmpty()) return emptyList()
    val cal = Calendar.getInstance()
    val currentYear = cal.get(Calendar.YEAR)
    val todayKey = calendarDayKey(cal)
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayKey = calendarDayKey(cal)

    val result = ArrayList<HistoryListItem>(notifications.size + 8)
    var lastDayKey: Int? = null
    for (notification in notifications) {
        cal.timeInMillis = notification.postedAt
        val dayKey = calendarDayKey(cal)
        if (dayKey != lastDayKey) {
            val label = when (dayKey) {
                todayKey -> todayLabel
                yesterdayKey -> yesterdayLabel
                else -> {
                    val flags = if (cal.get(Calendar.YEAR) == currentYear) {
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR
                    } else {
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR
                    }
                    DateUtils.formatDateTime(context, notification.postedAt, flags)
                }
            }
            result.add(
                HistoryListItem.DateHeader(
                    dayKey = dayKey,
                    label = label,
                    isFirst = lastDayKey == null,
                )
            )
            lastDayKey = dayKey
        }
        result.add(HistoryListItem.NotificationItem(notification))
    }
    return result
}

/**
 * [Calendar]의 연·월·일을 `YYYYMMDD` 형태의 정수 키로 변환해 날짜 경계 비교에 사용한다.
 *
 * @param cal 날짜 키를 추출할 [Calendar] 인스턴스
 */
private fun calendarDayKey(cal: Calendar): Int =
    cal.get(Calendar.YEAR) * 10_000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)

/**
 * 알림 목록 사이에서 날짜 구분을 시각적으로 보여주는 타임라인 구분선 헤더 Composable.
 *
 * @param label 중앙에 표시할 날짜 라벨 문자열 (예: `오늘`, `어제`, `12월 2일`)
 * @param isFirst 목록의 가장 첫 번째 날짜 헤더인지 여부 (`true`이면 상단 여백을 줄여 헤더 바로 아래에 자연스럽게 배치)
 * @param modifier 리스트 아이템 애니메이션(`animateItem`) 등 외부에서 전달받는 레이아웃 [Modifier]
 */
@Composable
private fun NotificationDateDivider(
    label: String,
    isFirst: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (isFirst) 2.dp else 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    }
}

/**
 * '앱별' 개요 목록에서 각 앱의 아이콘과 이름을 표시하는 행 Composable.
 *
 * @param app 표시할 앱의 패키지명과 이름을 담은 [NotificationApp]
 * @param loadAppIcon 패키지명을 전달받아 앱 아이콘 [Bitmap]을 비동기로 로드하는 함수
 * @param getCachedAppIcon 패키지명을 전달받아 메모리 캐시된 앱 아이콘을 즉시 조회하는 함수
 * @param onClick 해당 앱 행을 탭했을 때 그 앱의 알림 상세 목록으로 이동하는 콜백
 */
@Composable
private fun NotificationAppRow(
    app: NotificationApp,
    loadAppIcon: suspend (String) -> Bitmap?,
    getCachedAppIcon: (String) -> Bitmap?,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(app.name) },
        leadingContent = { NotificationAppIcon(app, loadAppIcon, getCachedAppIcon) },
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
    )
}

/**
 * 앱 아이콘을 메모리 캐시에서 우선 표시하고, 캐시에 없으면 비동기로 로드하는 공용 아이콘 Composable.
 * 아이콘을 불러올 수 없고 [showInitial]이 true이면 앱 이름 첫 글자를 원형 배지로 대체 표시한다.
 *
 * @param app 아이콘을 조회할 대상 앱 정보([NotificationApp.packageName]으로 아이콘 로드, [NotificationApp.name]으로 이니셜 생성)
 * @param loadAppIcon 패키지명을 전달받아 앱 아이콘 [Bitmap]을 비동기로 로드하는 함수
 * @param getCachedAppIcon 패키지명을 전달받아 메모리 캐시된 앱 아이콘을 즉시 조회하는 함수 (초기값 용도)
 * @param size 아이콘(또는 대체 원형 배지)의 가로·세로 크기 (기본값 `36.dp`)
 * @param showInitial 아이콘을 불러오지 못했을 때 앱 이름 첫 글자 배지를 표시할지 여부 (`false`이면 빈 공간 유지)
 */
@Composable
internal fun NotificationAppIcon(
    app: NotificationApp,
    loadAppIcon: suspend (String) -> Bitmap?,
    getCachedAppIcon: (String) -> Bitmap? = { null },
    size: Dp = 36.dp,
    showInitial: Boolean = true,
) {
    val cached = remember(app.packageName) { getCachedAppIcon(app.packageName) }
    val icon by produceState(initialValue = cached, key1 = app.packageName) {
        if (value == null) {
            value = loadAppIcon(app.packageName)
        }
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(
            bitmap = remember(bitmap) { bitmap.asImageBitmap() },
            contentDescription = null,
            modifier = Modifier.size(size),
        )
    } else if (showInitial) {
        Surface(
            modifier = Modifier.size(size),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(app.name.take(1), style = MaterialTheme.typography.labelLarge)
            }
        }
    } else {
        Box(modifier = Modifier.size(size))
    }
}

/**
 * 개별 알림 카드에 오른쪽 스와이프(`StartToEnd`) 삭제 제스처를 감싸는 래퍼 Composable.
 * 스와이프가 완료되면 [onDelete] 콜백을 호출해 DB에서 알림을 제거한다.
 *
 * @param notification 카드에 렌더링할 저장된 알림 데이터([SavedNotification])
 * @param dateFormat 알림 수신 시각(`postedAt`)을 표시 문자열로 변환할 공용 [DateFormat]
 * @param observePicture 알림 ID를 전달받아 첨부 이미지·Large Icon 변화를 관찰하는 Flow 생성 함수
 * @param getCachedPicture 알림 ID를 전달받아 메모리 캐시된 이미지를 즉시 조회하는 함수
 * @param loadAppIcon 패키지명을 전달받아 앱 아이콘 [Bitmap]을 비동기로 로드하는 함수
 * @param getCachedAppIcon 패키지명을 전달받아 메모리 캐시된 앱 아이콘을 즉시 조회하는 함수
 * @param deleteErrors DB 삭제 실패 시 해당 알림 ID와 일치하면 스와이프 상태를 원복하기 위한 실패 이벤트 Flow
 * @param onClick 알림 카드를 탭했을 때 원본 알림 화면 또는 해당 앱을 실행하는 콜백
 * @param onImageLongClick 알림 카드의 이미지를 길게 눌렀을 때 해당 [Bitmap]을 갤러리에 저장하는 콜백
 * @param onDelete 오른쪽 스와이프가 임계값(75%)을 넘어 완료되었을 때 알림 삭제를 요청하는 콜백
 * @param modifier 리스트 아이템 애니메이션(`animateItem`) 등 외부에서 전달받는 레이아웃 [Modifier]
 */
@Composable
private fun SwipeToDismissNotificationCard(
    notification: SavedNotification,
    dateFormat: DateFormat,
    observePicture: (Long) -> Flow<NotificationImagesUi>,
    getCachedPicture: (Long) -> NotificationImagesUi?,
    loadAppIcon: suspend (String) -> Bitmap?,
    getCachedAppIcon: (String) -> Bitmap?,
    deleteErrors: Flow<Long?>,
    onClick: () -> Unit,
    onImageLongClick: (Bitmap) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 실수로 살짝 스와이프해 삭제되는 것을 막기 위해 카드 너비의 75% 이상(거의 끝까지) 밀어야 삭제 확정.
    // rememberSwipeToDismissBoxState는 rememberSaveable을 사용해 삭제 취소로 같은 notification.id가
    // 복구될 때 이전 StartToEnd 상태를 복원해 재삭제 루프가 생기므로, 비저장 remember로 생성한다.
    val dismissState = remember(notification.id) {
        SwipeToDismissBoxState(
            initialValue = SwipeToDismissBoxValue.Settled,
            positionalThreshold = { totalDistance -> totalDistance * 0.75f },
        )
    }
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.StartToEnd) {
            onDelete()
        }
    }
    // DB 삭제가 실패하면 밀려난 카드를 원래 위치로 되돌려 UI와 DB 상태를 일치시킨다.
    LaunchedEffect(deleteErrors, notification.id) {
        deleteErrors.collect { failedId ->
            if (failedId == notification.id && dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                dismissState.reset()
            }
        }
    }
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = false,
        backgroundContent = {
            val isSwiping = dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd ||
                dismissState.currentValue == SwipeToDismissBoxValue.StartToEnd ||
                dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            if (isSwiping) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(24.dp))
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = stringResource(R.string.delete_confirm),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    ) {
        NotificationCard(
            notification = notification,
            dateFormat = dateFormat,
            observePicture = observePicture,
            getCachedPicture = getCachedPicture,
            loadAppIcon = loadAppIcon,
            getCachedAppIcon = getCachedAppIcon,
            onClick = onClick,
            onImageLongClick = onImageLongClick,
        )
    }
}

/**
 * 단일 알림의 앱 아이콘, 앱 이름, 수신 시각, 제목, 본문, 우측 Large Icon, 하단 첨부 이미지를 표시하는 카드.
 * 이미지 캐시([getCachedPicture])를 초기값으로 사용해 스크롤 재진입 시 깜빡임 없이 렌더링하며,
 * 이미지를 길게 누르면 [onImageLongClick]을 호출해 기기 갤러리에 바로 저장한다.
 *
 * @param notification 카드에 표시할 개별 알림 레코드([SavedNotification])
 * @param dateFormat 알림 수신 시각(`postedAt`)을 날짜·시간 문자열로 포맷팅하는 공용 [DateFormat]
 * @param observePicture 알림 ID를 전달받아 첨부 이미지와 Large Icon을 비동기로 구독하는 Flow 생성 함수
 * @param getCachedPicture 알림 ID를 전달받아 메모리 캐시된 이미지를 초기값으로 즉시 조회하는 함수
 * @param loadAppIcon 패키지명을 전달받아 앱 아이콘 [Bitmap]을 비동기로 로드하는 함수
 * @param getCachedAppIcon 패키지명을 전달받아 메모리 캐시된 앱 아이콘을 즉시 조회하는 함수
 * @param onClick 카드 또는 이미지를 짧게 탭했을 때 원본 알림 화면/앱을 여는 콜백
 * @param onImageLongClick 우측 Large Icon 또는 하단 첨부 이미지를 길게 눌렀을 때 해당 [Bitmap]을 갤러리에 저장하는 콜백
 */
@Composable
private fun NotificationCard(
    notification: SavedNotification,
    dateFormat: DateFormat,
    observePicture: (Long) -> Flow<NotificationImagesUi>,
    getCachedPicture: (Long) -> NotificationImagesUi?,
    loadAppIcon: suspend (String) -> Bitmap?,
    getCachedAppIcon: (String) -> Bitmap?,
    onClick: () -> Unit,
    onImageLongClick: (Bitmap) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val initialImages = remember(notification.id, getCachedPicture) {
        getCachedPicture(notification.id) ?: NotificationImagesUi()
    }
    val pictureFlow = remember(notification.id, observePicture) { observePicture(notification.id) }
    val images by pictureFlow.collectAsStateWithLifecycle(initialValue = initialImages)
    val timestamp = remember(notification.postedAt, dateFormat) {
        dateFormat.format(Date(notification.postedAt))
    }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NotificationAppIcon(
                    app = NotificationApp(notification.packageName, notification.appName),
                    loadAppIcon = loadAppIcon,
                    getCachedAppIcon = getCachedAppIcon,
                    size = 26.dp,
                    showInitial = false,
                )
                Text(
                    notification.appName,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (notification.title.isNotBlank() || notification.body.isNotBlank() || images.largeIcon != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (notification.title.isNotBlank()) {
                            Text(
                                notification.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (notification.body.isNotBlank()) {
                            Text(notification.body, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    images.largeIcon?.let { iconBitmap ->
                        Image(
                            bitmap = remember(iconBitmap) { iconBitmap.asImageBitmap() },
                            contentDescription = stringResource(R.string.notification_large_icon),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = onClick,
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onImageLongClick(iconBitmap)
                                    }
                                ),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
            images.picture?.let { bitmap ->
                Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = stringResource(R.string.notification_picture),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(
                            onClick = onClick,
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onImageLongClick(bitmap)
                            }
                        ),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}
