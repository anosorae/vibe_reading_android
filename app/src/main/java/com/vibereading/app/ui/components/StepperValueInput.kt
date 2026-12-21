package com.vibereading.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.pow

/** 「单章字符上限」的合法区间；输入越界在失焦/确认时夹取。 */
val CHAPTER_MAX_CHARS_RANGE: IntRange = 1000..200000

/** 「上下文窗口」的合法区间（tokens）；输入越界在失焦/确认时夹取。 */
val CONTEXT_WINDOW_RANGE: IntRange = 4096..2000000

/** 「最大输出Token」的合法区间；输入越界在失焦/确认时夹取。 */
val MAX_OUTPUT_TOKENS_RANGE: IntRange = 256..1048576

/** 翻译参数共用区间与步长（首页设置与阅读页翻译设置两处界面共用）。 */
val TEMPERATURE_RANGE: ClosedFloatingPointRange<Float> = 0f..2f
val TOP_P_RANGE: ClosedFloatingPointRange<Float> = 0f..1f
const val DECIMAL_PARAM_STEP: Float = 0.1f

/**
 * 步进式数值输入胶囊：「− / 数值 / ＋」，± 按步长增减并夹取到区间，
 * 中间数值可直接键入，区间内的值即时生效；
 * 失焦或 IME 确认时归一化：空串/非法回退为当前值，越界值夹取到边界。
 *
 * 编辑期间文本框草稿独立于父级 `value`：聚焦时父级状态刷新不会覆盖正在键入的文本；
 * 失焦/确认才回写并格式化草稿。默认整行热区 48dp，视觉胶囊仍保持紧凑；
 * [compact] 为阅读器设置面板保留原先的两列紧凑胶囊观感（28dp 高、26dp 按钮）。
 */
@Composable
fun StepperValueInput(
    value: Int,
    range: IntRange,
    step: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    fieldWidth: Dp = 68.dp,
    label: String? = null,
    compact: Boolean = false
) {
    var text by remember { mutableStateOf(value.toString()) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val maxDigits = range.endInclusive.toString().length

    // 仅在未聚焦时用外部值同步草稿；聚焦期间父级 value 变化不得覆盖用户正在键入的内容
    LaunchedEffect(value, focused) {
        if (!focused) text = value.toString()
    }

    fun commit(candidate: Int?) {
        val clamped = (candidate ?: value).coerceIn(range)
        if (clamped != value) onValueChange(clamped)
        text = clamped.toString()
    }

    StepperPill(
        modifier = modifier,
        text = text,
        onTextChange = { raw ->
            val sanitized = sanitizeIntInput(raw, maxDigits)
            text = sanitized
            sanitized.toIntOrNull()?.let { parsed ->
                if (parsed in range && parsed != value) onValueChange(parsed)
            }
        },
        fieldWidth = fieldWidth,
        label = label,
        keyboardType = KeyboardType.Number,
        canDecrement = value > range.first,
        canIncrement = value < range.last,
        onDecrement = {
            val next = (value - step).coerceIn(range)
            if (next != value) onValueChange(next)
            text = next.toString()
        },
        onIncrement = {
            val next = (value + step).coerceIn(range)
            if (next != value) onValueChange(next)
            text = next.toString()
        },
        onFocusChanged = { focused = it },
        onFocusLost = { commit(text.toIntOrNull()) },
        onDone = {
            commit(text.toIntOrNull())
            focusManager.clearFocus()
        },
        compact = compact
    )
}

/**
 * 小数版步进胶囊（采样温度 / Top P / 字间距）。
 * 内部以字符串编辑，区间内即时生效，显示与归一化按 [decimals] 位小数格式化；
 * 仅当区间下界为负数时允许输入前导负号。
 */
@Composable
fun StepperValueInput(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    decimals: Int = 1,
    fieldWidth: Dp = 52.dp,
    label: String? = null,
    compact: Boolean = false
) {
    var text by remember { mutableStateOf(formatDecimalParam(value, decimals)) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val allowNegative = range.start < 0f
    val maxLen = formatDecimalParam(range.endInclusive, decimals).length +
        if (allowNegative) 1 else 0

    // 仅在未聚焦时用外部值同步草稿；聚焦期间父级 value 变化不得覆盖用户正在键入的内容
    LaunchedEffect(value, focused, decimals) {
        if (!focused) text = formatDecimalParam(value, decimals)
    }

    fun commit(candidate: Float) {
        val clamped = candidate.coerceIn(range).roundToDecimals(decimals)
        if (clamped != value) onValueChange(clamped)
        text = formatDecimalParam(clamped, decimals)
    }

    StepperPill(
        modifier = modifier,
        text = text,
        onTextChange = { raw ->
            val filtered = sanitizeDecimalInput(raw, decimals, allowNegative, maxLen)
            text = filtered
            filtered.toFloatOrNull()?.let { parsed ->
                val rounded = parsed.roundToDecimals(decimals)
                if (rounded in range && rounded != value) onValueChange(rounded)
            }
        },
        fieldWidth = fieldWidth,
        label = label,
        keyboardType = KeyboardType.Decimal,
        canDecrement = value > range.start + 1e-4f,
        canIncrement = value < range.endInclusive - 1e-4f,
        onDecrement = { commit(value - step) },
        onIncrement = { commit(value + step) },
        onFocusChanged = { focused = it },
        onFocusLost = { commit(text.toFloatOrNull() ?: value) },
        onDone = {
            commit(text.toFloatOrNull() ?: value)
            focusManager.clearFocus()
        },
        compact = compact
    )
}

/**
 * 胶囊容器：默认是 48dp 高的触控行，背景用 drawBehind 画居中的 30dp 高圆角胶囊，
 * 左右各 48×48dp 透明点击区（中央 14dp 图标），中间数值输入垂直居中。
 * [compact] 时退回原阅读器设置的两列紧凑形态：整体 28dp 高、26dp 按钮（两列半栏放得下）。
 */
@Composable
private fun StepperPill(
    text: String,
    onTextChange: (String) -> Unit,
    fieldWidth: Dp,
    label: String?,
    keyboardType: KeyboardType,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onFocusLost: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val pillColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    // 首次挂载 onFocusChanged 会以未聚焦回调一次；记录曾聚焦，仅在 true→false 时触发失焦提交
    var wasFocused by remember { mutableStateOf(false) }

    val pillModifier = if (compact) {
        modifier
            .clip(RoundedCornerShape(50))
            .background(pillColor)
            .padding(horizontal = 2.dp, vertical = 1.dp)
    } else {
        modifier
            .height(48.dp)
            .drawBehind {
                val pillHeight = 30.dp.toPx()
                val top = (size.height - pillHeight) / 2f
                drawRoundRect(
                    color = pillColor,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, pillHeight),
                    cornerRadius = CornerRadius(pillHeight / 2f)
                )
            }
    }
    Row(
        modifier = pillModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        StepperButton(
            icon = Icons.Filled.Remove,
            contentDescription = "减少${label.orEmpty()}",
            enabled = canDecrement,
            onClick = onDecrement,
            compact = compact
        )
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier
                .width(fieldWidth)
                .semantics {
                    if (label != null) contentDescription = label
                    stateDescription = text
                }
                .onFocusChanged { state ->
                    if (state.isFocused) {
                        wasFocused = true
                        onFocusChanged(true)
                    } else if (wasFocused) {
                        wasFocused = false
                        onFocusLost()
                        onFocusChanged(false)
                    }
                },
            textStyle = TextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            ),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            singleLine = true
        )
        StepperButton(
            icon = Icons.Filled.Add,
            contentDescription = "增加${label.orEmpty()}",
            enabled = canIncrement,
            onClick = onIncrement,
            compact = compact
        )
    }
}

/** 胶囊两端的步进按钮：默认 48×48dp 触控区；compact 保留 26dp 旧观感，到达边界时置灰。 */
@Composable
private fun StepperButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = if (compact) {
            Modifier.size(26.dp)
        } else {
            Modifier
                .size(48.dp)
                .clip(CircleShape)
        }
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.35f)
        )
    }
}

internal fun sanitizeIntInput(raw: String, maxDigits: Int): String {
    val digits = raw.filter(Char::isDigit).take(maxDigits)
    return if (digits.isEmpty()) "" else digits.dropWhile { it == '0' }.ifEmpty { "0" }
}

/**
 * 清洗小数草稿：仅保留数字与至多一个小数点、小数位截断到 [decimals]；
 * 只有 [allowNegative] 为真时才允许首字符 '-'（用于字间距等跨零参数）。
 */
internal fun sanitizeDecimalInput(
    raw: String,
    decimals: Int,
    allowNegative: Boolean,
    maxLen: Int
): String {
    val negative = allowNegative && raw.startsWith('-')
    val body = if (negative) raw.substring(1) else raw
    val builder = StringBuilder()
    var dotSeen = false
    for (c in body) {
        when {
            c.isDigit() -> builder.append(c)
            c == '.' && !dotSeen && decimals > 0 -> {
                dotSeen = true
                builder.append(c)
            }
        }
    }
    val bodyLimit = (maxLen - if (negative) 1 else 0).coerceAtLeast(0)
    var s = builder.toString().take(bodyLimit)
    val dotIndex = s.indexOf('.')
    if (dotIndex >= 0 && s.length - dotIndex - 1 > decimals) {
        s = s.substring(0, dotIndex + 1 + decimals)
    }
    return if (negative) "-$s" else s
}

internal fun formatDecimalParam(value: Float, decimals: Int): String {
    // 避免 -0.0f 被格式化出 "-0.0"：零值统一按正零展示
    val normalized = if (value == 0f) 0f else value
    return String.format(Locale.US, "%.${decimals}f", normalized)
}

private fun Float.roundToDecimals(decimals: Int): Float {
    val factor = 10.0.pow(decimals)
    return (Math.round(this * factor) / factor).toFloat()
}
