package com.example.noticollector.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/** 현재 앱에 실제로 적용된 다크 테마 여부를 하위 Composable에 전달하는 CompositionLocal */
val LocalIsDarkTheme = staticCompositionLocalOf { false }

/** Android 12 미만 또는 Dynamic Color 비활성 시 사용하는 다크 색상표 */
private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80
)

/** Android 12 미만 또는 Dynamic Color 비활성 시 사용하는 라이트 색상표 */
private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40
)

/**
 * 앱 전체에 Material 3 색상표와 타이포그래피를 적용하는 루트 테마 Composable.
 *
 * @param darkTheme 시스템 다크 모드 사용 여부
 * @param dynamicColor Android 12(API 31) 이상에서 배경화면 기반 Dynamic Color 적용 여부
 * @param content 테마가 적용될 하위 UI 트리
 */
@Composable
fun NotiCollectorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
