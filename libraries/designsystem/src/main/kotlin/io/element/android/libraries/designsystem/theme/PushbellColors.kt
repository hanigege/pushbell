package io.element.android.libraries.designsystem.theme

import androidx.compose.ui.graphics.Color
import io.element.android.compound.tokens.generated.SemanticColors

// 仅覆盖品牌颜色，保留官方的错误、验证、安全状态和主题切换逻辑。
internal fun SemanticColors.pushbellLight(): SemanticColors = copy(
    bgCanvasDefault = Color(0xFFFFFBF7),
    bgCanvasDefaultLevel1 = Color.White,
    bgActionPrimaryRest = Color(0xFFB94B00),
    bgActionPrimaryHovered = Color(0xFFA44200),
    bgActionPrimaryPressed = Color(0xFF8E3900),
    textOnSolidPrimary = Color.White,
    textActionAccent = Color(0xFFB94B00),
    textLinkExternal = Color(0xFFB94B00),
    iconAccentPrimary = Color(0xFFB94B00),
    borderAccentPrimary = Color(0xFFB94B00),
    borderFocused = Color(0xFFB94B00),
    bgAccentRest = Color(0xFFB94B00),
    bgAccentSubtle = Color(0xFFFFE9D6),
)

internal fun SemanticColors.pushbellDark(): SemanticColors = copy(
    bgCanvasDefault = Color(0xFF211A16),
    bgCanvasDefaultLevel1 = Color(0xFF302720),
    bgActionPrimaryRest = Color(0xFFFFAD66),
    bgActionPrimaryHovered = Color(0xFFFFBF87),
    bgActionPrimaryPressed = Color(0xFFFFCA9E),
    textOnSolidPrimary = Color(0xFF211A16),
    textActionAccent = Color(0xFFFFAD66),
    textLinkExternal = Color(0xFFFFAD66),
    iconAccentPrimary = Color(0xFFFFAD66),
    borderAccentPrimary = Color(0xFFFFAD66),
    borderFocused = Color(0xFFFFAD66),
    bgAccentRest = Color(0xFFFFAD66),
    bgAccentSubtle = Color(0xFF512A10),
)
