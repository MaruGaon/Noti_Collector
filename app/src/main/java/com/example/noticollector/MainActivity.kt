package com.example.noticollector

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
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
import com.example.noticollector.ui.theme.NotiCollectorTheme
import dagger.hilt.android.AndroidEntryPoint
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var launchStore: NotificationLaunchStore
    private val viewModel: NotificationHistoryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val historyStateHolder = rememberSaveableStateHolder()
            NotiCollectorTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    val settingsState = settings
                    if (settingsState == null) {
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
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                    } else {
                        NotificationSettingsScreen(
                            state = settingsState,
                            onIntent = viewModel::dispatch,
                            loadAppIcon = viewModel::loadAppIcon,
                            getCachedAppIcon = viewModel::getCachedAppIcon,
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.dispatch(
            NotificationHistoryIntent.AccessChecked(
                packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
            )
        )
    }

    private fun openNotificationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }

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
}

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
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = state.openApp != null) {
        onIntent(NotificationHistoryIntent.AppClosed)
    }
    val allListState = rememberLazyListState()
    val appOverviewListState = rememberLazyListState()
    val appDetailListState = key(state.openApp?.packageName) {
        rememberLazyListState()
    }
    val listState = when {
        state.displayMode == NotificationDisplayMode.ALL -> allListState
        state.isAppOverview -> appOverviewListState
        else -> appDetailListState
    }
    val scope = rememberCoroutineScope()
    val showScrollToTop by remember(listState) {
        derivedStateOf { listState.canScrollBackward }
    }
    var confirmDeleteAll by remember { mutableStateOf(false) }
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
            listState = listState,
        )
        if (showScrollToTop) {
            SmallFloatingActionButton(
                onClick = { scope.launch { listState.animateScrollToItem(0) } },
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

@Composable
private fun NotificationFilters(
    state: NotificationHistoryState,
    onIntent: (NotificationHistoryIntent) -> Unit,
    onDeleteAllClick: () -> Unit,
    onDeleteAppClick: (NotificationApp) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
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
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDeleteAllClick,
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
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TextButton(onClick = { onIntent(NotificationHistoryIntent.AppClosed) }) {
                    Text(stringResource(R.string.back_to_apps))
                }
                Text(
                    text = app.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                TextButton(
                    onClick = { onDeleteAppClick(app) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete_app_notifications))
                }
            }
        }
    }
}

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
    listState: LazyListState,
) {
    val configuration = LocalConfiguration.current
    val dateFormat = remember(configuration) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    }
    val lastNotificationId = state.notifications.lastOrNull()?.id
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
            NotificationFilters(state, onIntent, onDeleteAllClick, onDeleteAppClick)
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
                items(state.notifications, key = { it.id }) { notification ->
                    SwipeToDismissNotificationCard(
                        notification = notification,
                        dateFormat = dateFormat,
                        observePicture = observePicture,
                        getCachedPicture = getCachedPicture,
                        loadAppIcon = loadAppIcon,
                        getCachedAppIcon = getCachedAppIcon,
                        onClick = { onNotificationClick(notification) },
                        onDelete = { onIntent(NotificationHistoryIntent.NotificationDeleted(notification.id)) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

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

@Composable
private fun SwipeToDismissNotificationCard(
    notification: SavedNotification,
    dateFormat: DateFormat,
    observePicture: (Long) -> Flow<NotificationImagesUi>,
    getCachedPicture: (Long) -> NotificationImagesUi?,
    loadAppIcon: suspend (String) -> Bitmap?,
    getCachedAppIcon: (String) -> Bitmap?,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.StartToEnd) {
            onDelete()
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
        NotificationCard(notification, dateFormat, observePicture, getCachedPicture, loadAppIcon, getCachedAppIcon, onClick)
    }
}

@Composable
private fun NotificationCard(
    notification: SavedNotification,
    dateFormat: DateFormat,
    observePicture: (Long) -> Flow<NotificationImagesUi>,
    getCachedPicture: (Long) -> NotificationImagesUi?,
    loadAppIcon: suspend (String) -> Bitmap?,
    getCachedAppIcon: (String) -> Bitmap?,
    onClick: () -> Unit,
) {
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
                                .clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
            images.picture?.let { bitmap ->
                Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = stringResource(R.string.notification_picture),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}
