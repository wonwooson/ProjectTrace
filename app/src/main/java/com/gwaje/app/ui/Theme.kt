package com.gwaje.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.gwaje.app.domain.JobStatus

private val Light = lightColorScheme(
    primary = Color(0xFF1F4E79), onPrimary = Color.White,
    primaryContainer = Color(0xFFD5E4F3), onPrimaryContainer = Color(0xFF0B2A45),
    secondary = Color(0xFF4A6075), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE5EE), onSecondaryContainer = Color(0xFF1B2B3A),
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
    primary = Color(0xFF9CC7EE), onPrimary = Color(0xFF07304F),
    primaryContainer = Color(0xFF214566), onPrimaryContainer = Color(0xFFD5E4F3),
    secondary = Color(0xFFB4C6D6), onSecondary = Color(0xFF1F303F),
    secondaryContainer = Color(0xFF32475A), onSecondaryContainer = Color(0xFFDCE5EE),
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

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

/** 흰 글자를 얹는 경고 뱃지. 어두운 화면에서도 빨간색으로 보이게 고정한다. */
val AlertRed = Color(0xFFC62828)

/** 상태색. 색만으로 구분하지 않도록 항상 글자와 함께 쓴다. */
@Composable
fun statusColor(status: JobStatus): Color {
    val dark = isSystemInDarkTheme()
    return when (status) {
        JobStatus.WAITING -> if (dark) Color(0xFF93A1AE) else Color(0xFF6B7885)
        JobStatus.ACTIVE -> if (dark) Color(0xFF7DB7EC) else Color(0xFF2568A5)
        JobStatus.LATE -> if (dark) Color(0xFFF09A8D) else Color(0xFFB3372B)
        JobStatus.DONE -> if (dark) Color(0xFF7CC7A1) else Color(0xFF2C7A54)
    }
}
