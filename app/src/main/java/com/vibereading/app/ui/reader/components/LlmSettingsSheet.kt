package com.vibereading.app.ui.reader.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.ui.components.LlmEditorActions
import com.vibereading.app.ui.components.LlmProfileEditor
import com.vibereading.app.ui.components.LlmProfileList
import com.vibereading.app.ui.components.LlmReasoningSelector
import com.vibereading.app.ui.components.LlmSectionTitle
import com.vibereading.app.ui.components.LlmSwitchRow
import com.vibereading.app.ui.components.LlmTranslationParams
import com.vibereading.app.ui.reader.LlmEditState

/**
 * 阅读器内翻译设置面板：
 * - 非编辑态：配置列表（切换/编辑）、活跃配置推理强度快捷选择、提前预译开关、折叠的翻译参数；
 * - 编辑态：与设置页共用的完整配置表单（服务商预设、BYOK、拉取模型、上下文/推理强度、保存/测试）。
 */
data class LlmSettingsSheetUiState(
    val llmSettings: LlmSettings,
    val profiles: List<LlmProfile>,
    val activeProfileId: Long?,
    val edit: LlmEditState
)

interface LlmSettingsSheetActions {
    val editor: LlmEditorActions
    fun switchProfile(id: Long)
    fun editProfile(id: Long)
    fun cancelEdit()
    fun dismiss()
    fun updateActiveReasoningEffort(effort: ReasoningEffort)
    fun updateActiveExplainReasoningEffort(effort: ReasoningEffort)
    fun updateActiveAutoTranslateNext(enabled: Boolean)
    fun updateActiveContextWindow(value: Int)
    fun updateActiveChapterMaxChars(value: Int)
    fun updateActiveMaxOutputTokens(value: Int)
    fun updateActiveTemperature(value: Float)
    fun updateActiveTopP(value: Float)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LlmSettingsSheet(
    state: LlmSettingsSheetUiState,
    actions: LlmSettingsSheetActions,
    accentColor: Color
) {
    var paramsExpanded by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val chevronRotation by animateFloatAsState(
        targetValue = if (paramsExpanded) 90f else 0f,
        label = "paramsChevron"
    )

    ModalBottomSheet(
        onDismissRequest = actions::dismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        // material3 1.4.0 的 sheet 会按当前 offset 消耗 top inset 回灌给内容测量：
        // offset → 顶部 insets padding → sheet 测量高度 → 锚点位置 → snap 回 offset，
        // 内容接近满屏时构成测量反馈环，表现为面板持续抖动（相差恰为一个状态栏高度）。
        // 固定只保留底部 inset，切断 offset 对内容测量的耦合。
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
        ) {
            Text(
                "翻译设置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            // ── LLM 配置 ──
            LlmSectionTitle("LLM 配置")

            Spacer(Modifier.height(10.dp))

            if (state.edit.isEditing) {
                // ── 编辑配置二级页面 ──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { actions.cancelEdit() }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "返回配置列表",
                        style = MaterialTheme.typography.bodyMedium,
                        color = accentColor,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(Modifier.height(8.dp))

                LlmProfileEditor(
                    state = state.edit,
                    actions = actions.editor,
                    showName = false,
                    showAutoTranslateNext = true
                )
            } else {
                // ── 配置列表 ──
                LlmProfileList(
                    profiles = state.profiles,
                    activeProfileId = state.activeProfileId,
                    onSelect = actions::switchProfile,
                    onEdit = actions::editProfile
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

                // ── 活跃配置的快捷行为开关（低风险快捷调整，完整配置走编辑表单）──
                LlmSectionTitle("翻译行为")

                Spacer(Modifier.height(6.dp))

                val activeInfo = LlmProviderCatalog.findModel(
                    state.llmSettings.providerId,
                    state.llmSettings.model
                )
                val choices = LlmProviderCatalog.reasoningChoices(activeInfo)
                LlmReasoningSelector(
                    title = "翻译推理强度",
                    choices = choices,
                    selected = state.llmSettings.reasoningEffort.takeIf { it in choices } ?: ReasoningEffort.DEFAULT,
                    onSelect = actions::updateActiveReasoningEffort
                )
                LlmReasoningSelector(
                    title = "解释推理强度",
                    choices = choices,
                    selected = state.llmSettings.explainReasoningEffort.takeIf { it in choices } ?: ReasoningEffort.DEFAULT,
                    onSelect = actions::updateActiveExplainReasoningEffort
                )
                Spacer(Modifier.height(4.dp))
                LlmSwitchRow(
                    title = "提前翻译下一章",
                    description = "英文阅读时自动预译未译的下一章",
                    checked = state.llmSettings.autoTranslateNext,
                    onCheckedChange = actions::updateActiveAutoTranslateNext
                )

                // ── 翻译参数（低频数值项，折叠收起）──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { paramsExpanded = !paramsExpanded }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "翻译参数",
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = if (paramsExpanded) "收起" else "展开",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.rotate(chevronRotation).size(20.dp)
                    )
                }

                AnimatedVisibility(visible = paramsExpanded) {
                    LlmTranslationParams(
                        contextWindow = state.llmSettings.contextWindow,
                        chapterMaxChars = state.llmSettings.chapterMaxChars,
                        maxOutputTokens = state.llmSettings.maxOutputTokens,
                        temperature = state.llmSettings.temperature,
                        topP = state.llmSettings.topP,
                        onUpdateContextWindow = actions::updateActiveContextWindow,
                        onUpdateChapterMaxChars = actions::updateActiveChapterMaxChars,
                        onUpdateMaxOutputTokens = actions::updateActiveMaxOutputTokens,
                        onUpdateTemperature = actions::updateActiveTemperature,
                        onUpdateTopP = actions::updateActiveTopP
                    )
                }
            }
        }
    }
}
