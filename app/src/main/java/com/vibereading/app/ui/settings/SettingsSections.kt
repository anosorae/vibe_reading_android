package com.vibereading.app.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.AppAccent
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ThemeMode
import com.vibereading.app.domain.model.ThemeSettings
import com.vibereading.app.ui.components.AppLayout
import com.vibereading.app.ui.components.AppSectionCaption
import com.vibereading.app.ui.components.AppSegmentedControl
import com.vibereading.app.ui.components.AppSwitch
import com.vibereading.app.ui.components.LlmProfileEditor
import com.vibereading.app.ui.components.LlmProfileList
import com.vibereading.app.ui.components.LlmTranslationParams
import com.vibereading.app.ui.components.SoftCard
import com.vibereading.app.ui.theme.IndigoColors
import com.vibereading.app.ui.theme.InkColors
import com.vibereading.app.ui.theme.LocalIsDarkTheme
import com.vibereading.app.ui.theme.LotusColors
import com.vibereading.app.ui.theme.MossColors
import com.vibereading.app.ui.theme.VibeColors

/**
 * 分组卡片外壳（方案 A）：小字分组标题在卡片左上方的**卡片外**，
 * 卡片内只有纯列表行，不再放分区说明、图标或副标题。
 */
@Composable
internal fun SettingsSection(
    title: String? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppLayout.PagePadding)
    ) {
        if (title != null) {
            AppSectionCaption(
                title,
                modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 6.dp)
            )
        }
        SoftCard(corner = AppLayout.CardCorner, contentPadding = contentPadding) {
            content()
        }
    }
}

@Composable
internal fun ThemeSettingsSection(
    theme: ThemeSettings,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAccentChange: (AppAccent) -> Unit
) {
    SettingsSection(title = "外观") {
        val modes = listOf(
            ThemeMode.SYSTEM to "跟随系统",
            ThemeMode.LIGHT to "浅色",
            ThemeMode.DARK to "深色"
        )
        ThemeRow(label = "主题模式") {
            AppSegmentedControl(
                options = modes.map { it.second },
                selectedIndex = modes.indexOfFirst { it.first == theme.themeMode }.coerceAtLeast(0),
                onSelect = { onThemeModeChange(modes[it].first) },
                fontSize = 11.5.sp,
                lineHeight = 15.sp
            )
        }

        SectionDivider()

        val dark = LocalIsDarkTheme.current
        val accents = listOf(
            Triple(AppAccent.INDIGO, "黛蓝", if (dark) IndigoColors.AccentLight else IndigoColors.Accent),
            Triple(AppAccent.MOSS, "苔绿", if (dark) MossColors.AccentLight else MossColors.Accent),
            Triple(AppAccent.VIBE, "原木", if (dark) VibeColors.SiennaLight else VibeColors.Sienna),
            Triple(AppAccent.LOTUS, "藕荷", if (dark) LotusColors.AccentLight else LotusColors.Accent),
            Triple(AppAccent.INK, "墨白", if (dark) InkColors.AccentLight else InkColors.Accent)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 5.dp)
        ) {
            Text(
                "主题色",
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                accents.forEach { (accent, label, color) ->
                    AccentDot(
                        label = label,
                        color = color,
                        isSelected = theme.accent == accent,
                        onClick = { onAccentChange(accent) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun LlmOverviewSection(
    state: SettingsUiState,
    onOpenLlmSettings: () -> Unit,
    onOpenTranslationParams: () -> Unit,
    onToggleThinking: (Boolean) -> Unit,
    onToggleExplainThinking: (Boolean) -> Unit
) {
    SettingsSection(title = "翻译与 AI") {
        SettingsNavigationRow(
            title = "LLM 配置",
            value = state.profiles.firstOrNull { it.id == state.activeProfileId }?.model
                ?: state.llmSettings.model,
            onClick = onOpenLlmSettings
        )
        SectionDivider()
        SettingsNavigationRow(
            title = "翻译参数",
            onClick = onOpenTranslationParams
        )
        SectionDivider()
        SettingsSwitchRow(
            title = "思考模式",
            checked = state.llmSettings.enableThinking,
            onCheckedChange = onToggleThinking
        )
        SectionDivider()
        SettingsSwitchRow(
            title = "解释时思考",
            checked = state.llmSettings.enableExplainThinking,
            onCheckedChange = onToggleExplainThinking
        )
    }
}

/** 阅读与工具卡：替换净化、局域网网页阅读、日志三行。 */
@Composable
internal fun ReadingToolsSection(
    running: Boolean,
    url: String?,
    onOpenRules: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onCopyUrl: (String) -> Unit,
    onRegenerateToken: () -> Unit,
    onOpenLogs: () -> Unit
) {
    SettingsSection(title = "阅读与工具") {
        SettingsNavigationRow(
            title = "替换净化",
            onClick = onOpenRules
        )
        SectionDivider()
        SettingsSwitchRow(
            title = "局域网网页阅读",
            checked = running,
            onCheckedChange = onToggle
        )
        if (running && url != null) {
            CompanionAddressBlock(
                url = url,
                onCopyUrl = onCopyUrl,
                onRegenerateToken = onRegenerateToken
            )
        }
        SectionDivider()
        SettingsNavigationRow(
            title = "日志",
            onClick = onOpenLogs
        )
    }
}

/** 伴读地址 + 重新生成 Token：只保留可点击的地址条和操作行，不放说明小字。 */
@Composable
private fun CompanionAddressBlock(
    url: String,
    onCopyUrl: (String) -> Unit,
    onRegenerateToken: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { onCopyUrl(url) }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "局域网地址",
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        url,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Icon(
                    Icons.Outlined.ContentCopy,
                    contentDescription = "复制地址",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onRegenerateToken)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.Refresh,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "重新生成 Token",
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
internal fun LlmProfilesSection(
    state: SettingsUiState,
    editName: String,
    editApiKey: String,
    editApiBase: String,
    editModel: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onAdd: () -> Unit,
    onCancelEdit: () -> Unit,
    onUpdateName: (String) -> Unit,
    onUpdateApiKey: (String) -> Unit,
    onUpdateApiBase: (String) -> Unit,
    onUpdateModel: (String) -> Unit,
    onToggleShowApiKey: () -> Unit,
    onSave: () -> Unit,
    onTest: () -> Unit,
    showHeader: Boolean = true
) {
    val editing = expanded && state.editingProfile != null
    val caption = when {
        editing && state.isNewProfile -> "新建配置"
        editing -> "编辑配置"
        else -> "配置档案"
    }
    SettingsSection(title = caption) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showHeader) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onExpandedChange(!expanded) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "LLM 配置",
                        fontSize = 16.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    val rotation by animateFloatAsState(
                        targetValue = if (expanded) 90f else 0f,
                        label = "chevron"
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = if (expanded) "收起" else "展开",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.rotate(rotation).size(18.dp)
                    )
                }
                if (expanded) SectionDivider()
            }

            if (expanded) {
                if (state.editingProfile != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onCancelEdit)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回配置列表",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "返回配置列表",
                            fontSize = 14.5.sp,
                            lineHeight = 19.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    SectionDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        LlmProfileEditor(
                            editName = editName,
                            editApiKey = editApiKey,
                            editApiBase = editApiBase,
                            editModel = editModel,
                            showApiKey = state.showApiKey,
                            testResult = state.testResult,
                            testSuccess = state.testSuccess,
                            onUpdateName = onUpdateName,
                            onUpdateApiKey = onUpdateApiKey,
                            onUpdateApiBase = onUpdateApiBase,
                            onUpdateModel = onUpdateModel,
                            onToggleShowApiKey = onToggleShowApiKey,
                            onSave = onSave,
                            onTest = onTest,
                            isSaving = state.isSaving,
                            isTesting = state.isTesting,
                            saveError = state.saveError
                        )
                    }
                } else {
                    LlmProfileList(
                        profiles = state.profiles,
                        activeProfileId = state.activeProfileId,
                        onSelect = onSelect,
                        onEdit = onEdit,
                        onDelete = onDelete,
                        onAdd = onAdd
                    )
                }
            }
        }
    }
}

@Composable
internal fun TranslationParamsSection(
    llmSettings: LlmSettings,
    onUpdateChapterMaxChars: (Int) -> Unit,
    onUpdateMaxOutputTokens: (Int) -> Unit,
    onUpdateTemperature: (Float) -> Unit,
    onUpdateTopP: (Float) -> Unit
) {
    SettingsSection(title = "模型参数", contentPadding = PaddingValues(0.dp)) {
        // 思考模式/解释时思考在「翻译与 AI」一级分区里，这里只放数值类高级参数
        LlmTranslationParams(
            llmSettings = llmSettings,
            onUpdateChapterMaxChars = onUpdateChapterMaxChars,
            onUpdateMaxOutputTokens = onUpdateMaxOutputTokens,
            onUpdateTemperature = onUpdateTemperature,
            onUpdateTopP = onUpdateTopP
        )
    }
}

/**
 * 外观卡的行骨架：标签居左，行尾控件（分段胶囊/色点）由调用方给出。
 */
@Composable
private fun ThemeRow(
    label: String,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        content()
    }
}

@Composable
internal fun SettingsNavigationRow(
    title: String,
    value: String? = null,
    horizontalPadding: Dp = AppLayout.RowHorizontalPadding,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (value != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                value,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 130.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    horizontalPadding: Dp = AppLayout.RowHorizontalPadding,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = horizontalPadding, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(Modifier.width(10.dp))
        AppSwitch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun SectionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    )
}

@Composable
private fun AccentDot(
    label: String,
    color: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .semantics { contentDescription = "主题色：$label" },
        contentAlignment = Alignment.Center
    ) {
        // 选中态 = 主色描边环 + 4dp 空隙 + 22dp 色点，空隙透出卡片底色
        Box(
            modifier = Modifier
                .size(if (isSelected) 30.dp else 22.dp)
                .border(
                    width = if (isSelected) 2.dp else 0.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = CircleShape
                )
                .padding(if (isSelected) 4.dp else 0.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}
