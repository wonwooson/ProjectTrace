package com.gwaje.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.gwaje.app.domain.JobStatus

// 버튼과 선택 표시는 색 없이 밝고 어두움으로만 나타낸다. 색은 Palette 의 뜻에만 쓴다.
private val Light = lightColorScheme(
    primary = Color(0xFF16202A), onPrimary = Color.White,
    primaryContainer = Color(0xFF16202A), onPrimaryContainer = Color.White,
    secondary = Color(0xFF4A6075), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3D7DB), onSecondaryContainer = Color(0xFF16202A),
    background = Color(0xFFF5F7F9), onBackground = Color(0xFF16202A),
    surface = Color(0xFFF5F7F9), onSurface = Color(0xFF16202A),
    surfaceVariant = Color(0xFFE3E9EF), onSurfaceVariant = Color(0xFF4B5966),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFECF0F4), surfaceContainerHigh = Color(0xFFE6EBF0),
    surfaceContainerHighest = Color(0xFFE0E6EC),
    outline = Color(0xFF7A8794), outlineVariant = Color(0xFFCAD3DB),
    error = Color(0xFFB3372B), onError = Color.White,
    errorContainer = Color(0xFFFBE3DF), onErrorContainer = Color(0xFF6B1A12),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFE2E8EE), onPrimary = Color(0xFF11181F),
    primaryContainer = Color(0xFFE2E8EE), onPrimaryContainer = Color(0xFF11181F),
    secondary = Color(0xFFB4C6D6), onSecondary = Color(0xFF1F303F),
    secondaryContainer = Color(0xFF454D54), onSecondaryContainer = Color(0xFFE2E8EE),
    background = Color(0xFF11181F), onBackground = Color(0xFFE2E8EE),
    surface = Color(0xFF11181F), onSurface = Color(0xFFE2E8EE),
    surfaceVariant = Color(0xFF2C3741), onSurfaceVariant = Color(0xFFB6C2CD),
    surfaceContainerLowest = Color(0xFF0C1218), surfaceContainerLow = Color(0xFF19222A),
    surfaceContainer = Color(0xFF1D2730), surfaceContainerHigh = Color(0xFF27323C),
    surfaceContainerHighest = Color(0xFF323E49),
    outline = Color(0xFF87949F), outlineVariant = Color(0xFF3C4954),
    error = Color(0xFFF2A398), onError = Color(0xFF5C130C),
    errorContainer = Color(0xFF6E241B), onErrorContainer = Color(0xFFFBE3DF),
)

/** 색의 뜻. 한 색에 한 가지 뜻만 둔다. 버튼과 선택 표시에는 이 색들을 쓰지 않는다. */
class Palette(
    /** 기한이 지남 */
    val late: Color,
    /** 진행, 할 일, 조치 대기, 확인 대기 */
    val active: Color,
    val done: Color,
    /** 대기, 취소, 참고 정보 */
    val wait: Color,
    /** 오늘 마감과 주의. 밝은 화면에서도 노랑으로 보이도록 바탕색으로만 쓰고 [onWarn] 글자를 얹는다. */
    val warn: Color = Color(0xFFF7D54A),
    val onWarn: Color = Color(0xFF1A1A1A),
    /** 흰 글자를 얹는 지연 뱃지 */
    val lateSolid: Color = Color(0xFFC62828),
)

/** [safe] 는 적색약, 녹색약, 청색약에서도 네 상태가 구분되도록 밝기 차이를 키운 색이다. 바꾸면 PaletteTest 로 확인한다. */
fun palette(dark: Boolean, safe: Boolean): Palette = when {
    dark && safe -> Palette(late = Color(0xFFF95302), active = Color(0xFF74B3FC), done = Color(0xFF9EF3CF), wait = Color(0xFF8C8F93))
    dark -> Palette(late = Color(0xFFF09A8D), active = Color(0xFF7DB7EC), done = Color(0xFF7CC7A1), wait = Color(0xFF93A1AE))
    safe -> Palette(late = Color(0xFFDD2C20), active = Color(0xFF0D3E76), done = Color(0xFF1A8148), wait = Color(0xFF515B63))
    else -> Palette(late = Color(0xFFB3372B), active = Color(0xFF2568A5), done = Color(0xFF2C7A54), wait = Color(0xFF6B7885))
}

val LocalPalette = staticCompositionLocalOf { palette(dark = false, safe = false) }

@Composable
fun AppTheme(safeColors: Boolean = false, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val p = palette(dark, safeColors)
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = (if (dark) Dark else Light).copy(error = p.late), content = content)
    }
}

/** 상태색. 색만으로 구분하지 않도록 항상 글자와 함께 쓴다. */
@Composable
fun statusColor(status: JobStatus): Color = LocalPalette.current.let {
    when (status) {
        JobStatus.WAITING -> it.wait
        JobStatus.ACTIVE -> it.active
        JobStatus.LATE -> it.late
        JobStatus.DONE -> it.done
    }
}
