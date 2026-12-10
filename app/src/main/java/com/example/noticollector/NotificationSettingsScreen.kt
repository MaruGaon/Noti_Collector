package com.example.noticollector

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 설치된 앱 및 알림 이력이 있는 앱별로 알림 수집 ON/OFF 여부를 설정하는 삼성 One UI 스타일 화면.
 *
 * - 상단 캡슐형 검색창으로 앱 이름 또는 패키지명을 실시간 필터링할 수 있다.
 * - 앱 목록을 One UI 스타일의 둥근 카드 형태로 렌더링하며, 각 행 전체에 [toggleable]을 적용한다.
 * - [imePadding]과 [rememberSaveable]을 적용해 키보드 표시 및 화면 회전 시에도 쾌적하게 동작한다.
 *
 * @param state 설치된 앱·수집 규칙 목록과 저장 실패 여부를 담은 [NotificationSettingsState]
 * @param onIntent 설정 화면 닫기 및 앱별 수집 스위치 토글 이벤트를 ViewModel로 전달하는 콜백
 * @param loadAppIcon 패키지명을 전달받아 앱 아이콘 [Bitmap]을 비동기로 로드하는 함수
 * @param modifier 외부에서 전달받는 레이아웃 [Modifier] (주로 `Scaffold`의 `innerPadding`)
 * @param getCachedAppIcon 패키지명을 전달받아 메모리 캐시된 앱 아이콘을 즉시 조회하는 함수 (초기값 용도)
 */
@Composable
fun NotificationSettingsScreen(
    state: NotificationSettingsState,
    onIntent: (NotificationHistoryIntent) -> Unit,
    loadAppIcon: suspend (String) -> Bitmap?,
    modifier: Modifier = Modifier,
    getCachedAppIcon: (String) -> Bitmap? = { null },
) {
    /** 뒤로가기 버튼 및 시스템 백 제스처에서 공통 사용하는 옵션 메인 화면 복귀 콜백 */
    val close = { onIntent(NotificationHistoryIntent.CollectionSettingsClosed) }
    /** 앱 목록 필터링용 검색어 (화면 회전 등 구성 변경 시에도 유지됨) */
    var searchQuery by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = close)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(oneUiSettingsBackground())
            .imePadding()
    ) {
        // 상단 뒤로가기 + 화면 제목 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = close) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.settings_back),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = stringResource(R.string.options_collection_apps_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
        }
        // One UI 스타일의 테두리 없는 캡슐형 검색창
        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_settings_apps_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = oneUiSettingsCardColor(),
                unfocusedContainerColor = oneUiSettingsCardColor(),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )
        Text(
            stringResource(R.string.collection_settings_description),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.saveFailed) {
            Text(
                stringResource(R.string.collection_settings_save_failed),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp)
            ) {
                itemsIndexed(filteredApps, key = { _, app -> app.packageName }) { index, app ->
                    val isFirst = index == 0
                    val isLast = index == filteredApps.lastIndex
                    val itemShape = when {
                        isFirst && isLast -> OneUiCardShape
                        isFirst -> RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
                        isLast -> RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp)
                        else -> RoundedCornerShape(0.dp)
                    }
                    val notificationApp = NotificationApp(app.packageName, app.appName)
                    Surface(
                        shape = itemShape,
                        color = oneUiSettingsCardColor(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 64.dp)
                                    .toggleable(value = app.enabled, role = Role.Switch) { enabled ->
                                        onIntent(
                                            NotificationHistoryIntent.CollectionChanged(
                                                notificationApp, enabled
                                            )
                                        )
                                    }
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                NotificationAppIcon(notificationApp, loadAppIcon, getCachedAppIcon)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        app.appName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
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
                            if (!isLast) {
                                OneUiSettingsDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
