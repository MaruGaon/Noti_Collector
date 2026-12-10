package com.example.noticollector

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val THEME_PREFS_NAME = "noti_collector_prefs"
private const val KEY_THEME_MODE = "theme_mode"

/**
 * 앱 화면에 적용할 테마 모드 옵션.
 */
enum class AppThemeMode {
    /** 기기 시스템 다크/라이트 모드 설정을 따름 (기본값) */
    SYSTEM,
    /** 항상 라이트 모드 적용 */
    LIGHT,
    /** 항상 다크 모드 적용 */
    DARK,
}

/**
 * 사용자가 선택한 화면 테마 모드([AppThemeMode])를
 * `SharedPreferences`에 영구 저장하고 [StateFlow]로 노출하는 싱글톤 저장소.
 */
@Singleton
class NotificationThemeStore @Inject constructor(
    @param:ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(readSavedMode())

    /** 현재 적용 중인 화면 테마 모드 StateFlow */
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    /** 현재 저장된 화면 테마 모드 값을 즉시 반환한다. */
    fun current(): AppThemeMode = _themeMode.value

    /**
     * 새 화면 테마 모드를 저장하고 구독 중인 UI에 즉시 반영한다.
     *
     * @param mode `SharedPreferences`에 저장하고 적용할 새 화면 테마 모드([AppThemeMode])
     */
    fun set(mode: AppThemeMode) {
        if (_themeMode.value == mode) return
        prefs.edit { putString(KEY_THEME_MODE, mode.name) }
        _themeMode.value = mode
    }

    private fun readSavedMode(): AppThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, null) ?: return AppThemeMode.SYSTEM
        return AppThemeMode.entries.firstOrNull { it.name == raw } ?: AppThemeMode.SYSTEM
    }
}
