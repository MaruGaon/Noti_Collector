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

/**
 * 설치된 앱 및 알림 이력이 있는 앱별로 알림 수집 ON/OFF 여부를 설정하는 화면.
 *
 * - 상단 검색창으로 앱 이름 또는 패키지명을 실시간 필터링할 수 있다.
 * - 각 행 전체에 [toggleable]을 적용해 스위치 외 영역을 탭해도 수집 상태를 전환할 수 있다.
 * - [imePadding]과 [rememberSaveable]을 적용해 키보드 표시 및 화면 회전 시에도 쾌적하게 동작한다.
 *
 * @param state 앱 목록과 저장 실패 여부를 담은 설정 화면 UI 상태
 * @param onIntent 설정 닫기·스위치 변경 이벤트를 ViewModel로 전달하는 콜백
 * @param loadAppIcon 앱 아이콘 비동기 로더
 * @param modifier 외부에서 전달받는 레이아웃 Modifier (주로 Scaffold의 `innerPadding`)
 * @param getCachedAppIcon 메모리 캐시된 앱 아이콘 즉시 조회 함수
 */
@Composable
fun NotificationSettingsScreen(
    state: NotificationSettingsState,
    onIntent: (NotificationHistoryIntent) -> Unit,
    loadAppIcon: suspend (String) -> Bitmap?,
    modifier: Modifier = Modifier,
    getCachedAppIcon: (String) -> Bitmap? = { null },
) {
    /** 뒤로가기 버튼 및 시스템 백 제스처에서 공통 사용하는 설정 화면 종료 콜백 */
    val close = { onIntent(NotificationHistoryIntent.SettingsClosed) }
    /** 앱 목록 필터링용 검색어 (화면 회전 등 구성 변경 시에도 유지됨) */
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
        /** 앱 표시 이름 또는 패키지명에 검색어가 포함된 항목만 추린 결과 목록 */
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
                        // 행 전체가 toggleable로 클릭을 처리하므로 Switch 자체 콜백은 null로 둔다.
                        Switch(checked = app.enabled, onCheckedChange = null)
                    }
                }
            }
        }
    }
}
