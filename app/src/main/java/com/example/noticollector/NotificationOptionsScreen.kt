package com.example.noticollector

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.noticollector.ui.theme.LocalIsDarkTheme

/** One UI 설정 화면의 둥근 카드 모서리 반경 */
internal val OneUiCardShape = RoundedCornerShape(26.dp)

/** One UI 설정 화면의 배경색 (라이트: 연한 회색 톤, 다크: 어두운 배경) */
@Composable
internal fun oneUiSettingsBackground(): Color =
    if (LocalIsDarkTheme.current) {
        MaterialTheme.colorScheme.background
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

/** One UI 설정 화면의 그룹 카드 배경색 (라이트: 순백, 다크: 다크 서피스) */
@Composable
internal fun oneUiSettingsCardColor(): Color =
    if (LocalIsDarkTheme.current) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }

/**
 * 검색창 우측 메뉴 버튼을 눌렀을 때 열리는 삼성 One UI 스타일의 앱 옵션(설정) 메인 화면.
 *
 * 앞으로 보관 기간 자동 삭제, 키워드 차단, 앱 잠금 등 새 옵션을 [OneUiSettingsGroup]과
 * [OneUiSettingsItem]을 사용해 일관된 디자인으로 확장할 수 있다.
 *
 * @param retentionPeriod 현재 설정된 알림 보관 기간 ([NotificationRetentionPeriod], '알림 보관 기간' 항목의 부제로 표시)
 * @param themeMode 현재 설정된 화면 테마 모드 ([AppThemeMode], '화면 테마' 항목의 부제로 표시)
 * @param onIntent 옵션 닫기 및 하위 설정 화면(수집 앱 관리, 보관 기간, 화면 테마 설정) 이동 이벤트를 ViewModel로 전달하는 콜백
 * @param modifier 외부에서 전달받는 레이아웃 [Modifier] (주로 `Scaffold`의 `innerPadding`)
 */
@Composable
fun NotificationOptionsScreen(
    retentionPeriod: NotificationRetentionPeriod,
    themeMode: AppThemeMode,
    onIntent: (NotificationHistoryIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val close = { onIntent(NotificationHistoryIntent.SettingsClosed) }
    BackHandler(onBack = close)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(oneUiSettingsBackground())
    ) {
        // 상단 뒤로가기 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = close) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.settings_back),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // One UI 스타일의 넉넉한 상단 대형 타이틀 영역
            item(key = "options_header") {
                Text(
                    text = stringResource(R.string.options_title),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 12.dp)
                        .semantics { heading() }
                )
            }
            // 첫 번째 옵션 그룹: 알림 수집 및 보관 관리
            item(key = "options_group_collection") {
                OneUiSettingsGroup {
                    OneUiSettingsItem(
                        iconRes = R.drawable.ic_notifications,
                        iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                        title = stringResource(R.string.options_collection_apps_title),
                        subtitle = stringResource(R.string.options_collection_apps_subtitle),
                        onClick = { onIntent(NotificationHistoryIntent.CollectionSettingsOpened) }
                    )
                    OneUiSettingsDivider()
                    OneUiSettingsItem(
                        iconRes = R.drawable.ic_schedule,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                        title = stringResource(R.string.options_retention_title),
                        subtitle = stringResource(retentionPeriod.labelRes()),
                        onClick = { onIntent(NotificationHistoryIntent.RetentionSettingsOpened) }
                    )
                }
            }
            // 두 번째 옵션 그룹: 화면 테마 설정
            item(key = "options_group_display") {
                OneUiSettingsGroup {
                    OneUiSettingsItem(
                        iconRes = R.drawable.ic_palette,
                        iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                        title = stringResource(R.string.options_theme_title),
                        subtitle = stringResource(themeMode.labelRes()),
                        onClick = { onIntent(NotificationHistoryIntent.ThemeSettingsOpened) }
                    )
                }
            }
        }
    }
}

/**
 * 삼성 One UI 스타일의 '알림 보관 기간' 선택 화면.
 * 제한 없음(기본), 30일, 60일, 1년, 3년 중 하나를 라디오 버튼으로 선택한다.
 *
 * @param selectedPeriod 현재 선택되어 있는 알림 보관 기간 ([NotificationRetentionPeriod], 라디오 버튼 선택 상태 표시에 사용)
 * @param onIntent 보관 기간 선택([NotificationHistoryIntent.RetentionPeriodSelected]) 및 화면 닫기 이벤트를 ViewModel로 전달하는 콜백
 * @param modifier 외부에서 전달받는 레이아웃 [Modifier] (주로 `Scaffold`의 `innerPadding`)
 */
@Composable
fun NotificationRetentionScreen(
    selectedPeriod: NotificationRetentionPeriod,
    onIntent: (NotificationHistoryIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val close = { onIntent(NotificationHistoryIntent.RetentionSettingsClosed) }
    BackHandler(onBack = close)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(oneUiSettingsBackground())
    ) {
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
                text = stringResource(R.string.options_retention_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
        }
        Text(
            text = stringResource(R.string.options_retention_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
        )
        OneUiSettingsGroup {
            val entries = NotificationRetentionPeriod.entries
            entries.forEachIndexed { index, period ->
                val isSelected = period == selectedPeriod
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = {
                                onIntent(NotificationHistoryIntent.RetentionPeriodSelected(period))
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null
                    )
                    Text(
                        text = stringResource(period.labelRes()),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (index != entries.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 56.dp, end = 20.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                }
            }
        }
    }
}

@StringRes
private fun NotificationRetentionPeriod.labelRes(): Int = when (this) {
    NotificationRetentionPeriod.UNLIMITED -> R.string.retention_unlimited
    NotificationRetentionPeriod.DAYS_30 -> R.string.retention_30_days
    NotificationRetentionPeriod.DAYS_60 -> R.string.retention_60_days
    NotificationRetentionPeriod.YEAR_1 -> R.string.retention_1_year
    NotificationRetentionPeriod.YEAR_3 -> R.string.retention_3_years
}

/**
 * 삼성 One UI 스타일의 '화면 테마' 선택 화면.
 * 시스템 설정(기본), 라이트 모드, 다크 모드 중 하나를 라디오 버튼으로 선택한다.
 *
 * @param selectedMode 현재 선택되어 있는 화면 테마 모드 ([AppThemeMode], 라디오 버튼 선택 상태 표시에 사용)
 * @param onIntent 화면 테마 선택([NotificationHistoryIntent.ThemeModeSelected]) 및 화면 닫기 이벤트를 ViewModel로 전달하는 콜백
 * @param modifier 외부에서 전달받는 레이아웃 [Modifier] (주로 `Scaffold`의 `innerPadding`)
 */
@Composable
fun NotificationThemeScreen(
    selectedMode: AppThemeMode,
    onIntent: (NotificationHistoryIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val close = { onIntent(NotificationHistoryIntent.ThemeSettingsClosed) }
    BackHandler(onBack = close)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(oneUiSettingsBackground())
    ) {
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
                text = stringResource(R.string.options_theme_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
        }
        Text(
            text = stringResource(R.string.options_theme_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
        )
        OneUiSettingsGroup {
            val entries = AppThemeMode.entries
            entries.forEachIndexed { index, mode ->
                val isSelected = mode == selectedMode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = {
                                onIntent(NotificationHistoryIntent.ThemeModeSelected(mode))
                            }
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null
                    )
                    Text(
                        text = stringResource(mode.labelRes()),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (index != entries.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 56.dp, end = 20.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                }
            }
        }
    }
}

@StringRes
private fun AppThemeMode.labelRes(): Int = when (this) {
    AppThemeMode.SYSTEM -> R.string.theme_system
    AppThemeMode.LIGHT -> R.string.theme_light
    AppThemeMode.DARK -> R.string.theme_dark
}

/**
 * 삼성 One UI 설정 화면의 둥근 섹션 카드 컨테이너.
 * 여러 [OneUiSettingsItem]을 묶어 그룹화할 때 사용한다.
 *
 * @param modifier 카드 컨테이너에 추가로 적용할 레이아웃 [Modifier]
 * @param content 둥근 카드 내부의 [Column]에 배치할 설정 항목([OneUiSettingsItem]) 및 구분선 Composable 슬롯
 */
@Composable
internal fun OneUiSettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        shape = OneUiCardShape,
        color = oneUiSettingsCardColor(),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/**
 * 삼성 One UI 설정 화면의 단일 메뉴 항목 (원형 아이콘 배지 + 제목/부제 + 우측 화살표).
 *
 * @param iconRes 좌측 원형 배지 안에 표시할 드로어블 아이콘 리소스 ID
 * @param iconContainerColor 좌측 원형 아이콘 배지의 배경 색상
 * @param iconTint 좌측 아이콘에 적용할 틴트(전경) 색상
 * @param title 설정 항목의 기본 제목 문자열
 * @param subtitle 제목 아래에 표시할 보조 설명 또는 현재 설정값 문자열 (`null`이나 공백이면 미표시)
 * @param onClick 해당 설정 항목 행을 탭했을 때 실행할 콜백
 */
@Composable
internal fun OneUiSettingsItem(
    @DrawableRes iconRes: Int,
    iconContainerColor: Color,
    iconTint: Color,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(iconContainerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * One UI 설정 카드 내부 항목 사이에 사용하는 들여쓰기 구분선.
 */
@Composable
internal fun OneUiSettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 74.dp, end = 20.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    )
}
