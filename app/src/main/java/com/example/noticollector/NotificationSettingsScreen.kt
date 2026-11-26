package com.example.noticollector

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun NotificationSettingsScreen(
    state: NotificationSettingsState,
    onIntent: (NotificationHistoryIntent) -> Unit,
    loadAppIcon: suspend (String) -> Bitmap?,
    modifier: Modifier = Modifier,
    getCachedAppIcon: (String) -> Bitmap? = { null },
) {
    val close = { onIntent(NotificationHistoryIntent.SettingsClosed) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = close)
    Column(modifier.fillMaxSize().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = close) { Text(stringResource(R.string.settings_back)) }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search_settings_apps_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            stringResource(R.string.collection_settings_description),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.saveFailed) {
            Text(
                stringResource(R.string.collection_settings_save_failed),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.error
            )
        }
        val apps = state.apps
        val query = searchQuery.trim()
        val filteredApps = apps?.let { list ->
            if (query.isEmpty()) {
                list
            } else {
                list.filter {
                    it.appName.contains(query, ignoreCase = true) ||
                        it.packageName.contains(query, ignoreCase = true)
                }
            }
        }
        when {
            filteredApps == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            filteredApps.isEmpty() -> Text(
                stringResource(
                    if (query.isNotEmpty()) {
                        R.string.collection_settings_search_empty
                    } else {
                        R.string.collection_settings_empty
                    }
                ),
                modifier = Modifier.padding(16.dp)
            )
            else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(filteredApps, key = { it.packageName }) { app ->
                    val notificationApp = NotificationApp(app.packageName, app.appName)
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(value = app.enabled, role = Role.Switch) { enabled ->
                                onIntent(
                                    NotificationHistoryIntent.CollectionChanged(
                                        notificationApp, enabled
                                    )
                                )
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NotificationAppIcon(notificationApp, loadAppIcon, getCachedAppIcon)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appName, style = MaterialTheme.typography.bodyLarge)
                            if (app.appName != app.packageName) {
                                Text(
                                    app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Switch(checked = app.enabled, onCheckedChange = null)
                    }
                }
            }
        }
    }
}
