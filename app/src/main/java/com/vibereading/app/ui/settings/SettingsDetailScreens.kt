package com.vibereading.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.ui.components.AppLayout
import com.vibereading.app.ui.components.DetailPageHeader
import com.vibereading.app.ui.components.GlassCircleButton
import com.vibereading.app.ui.components.LlmActiveModelPickerPanel
import com.vibereading.app.ui.components.LlmActiveModelRow
import com.vibereading.app.ui.components.LlmEditorActions
import com.vibereading.app.ui.components.LlmGroupSection
import com.vibereading.app.ui.components.LlmHeaderTextAction
import com.vibereading.app.ui.components.LlmModelPickerPanel
import com.vibereading.app.ui.components.LlmProfileEditor
import com.vibereading.app.ui.components.LlmProfileList
import com.vibereading.app.ui.components.LlmProviderPickerPanel
import com.vibereading.app.ui.components.SoftCard
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets

/**
 * 二级页脚手架：紧凑导航头（玻璃圆形返回钮 + 行内标题）+ 纵向滚动内容，
 * 与一级页「大标题 + 白卡」的设计语言一致。标题下不挂说明小字。
 */
@Composable
internal fun SettingsDetailScaffold(
    title: String,
    onBack: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    headerActions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    val stableInsets = LocalStableSystemBarInsets.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = stableInsets,
        floatingActionButton = floatingActionButton
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            // 二级页 inline 标题栏固定，不随内容滚动（对齐 iOS push 后的导航栏）
            DetailPageHeader(
                title = title,
                onBack = onBack,
                modifier = Modifier.padding(top = 6.dp),
                actions = headerActions
            )
            Spacer(Modifier.height(2.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(scrollState)
            ) {
                content()
            }
        }
    }
}

/**
 * 惰性列表版二级页脚手架：同样的紧凑导航头 + [LazyColumn]，首项固定为导航头，
 * 其余内容由调用方以 lazy item/items 声明，避免长列表一次性组合全部条目。
 */
@Composable
internal fun SettingsDetailLazyScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: LazyListState = rememberLazyListState(),
    floatingActionButton: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit
) {
    val stableInsets = LocalStableSystemBarInsets.current
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = stableInsets,
        floatingActionButton = floatingActionButton
    ) { padding ->
        LazyColumn(
            state = scrollState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            item(key = "settings-detail-header") {
                Column {
                    DetailPageHeader(
                        title = title,
                        onBack = onBack,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                }
            }
            content()
        }
    }
}

private enum class LlmDetailPicker { PROVIDER, MODEL, ACTIVE_MODEL }

@Composable
internal fun LlmSettingsDetailScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit
) {
    val state by vm.uiState.collectAsState()
    val edit = state.llmEdit
    val busy = edit.isSaving || edit.isTesting
    var picker by remember { mutableStateOf<LlmDetailPicker?>(null) }
    val scrollState = rememberScrollState()

    // 退出编辑（保存成功/取消/新建保存）后清理选择页，避免残留到下一次编辑会话
    LaunchedEffect(edit.sessionId, edit.isEditing) {
        if (!edit.isEditing) picker = null
    }
    // 列表 ↔ 编辑 ↔ 选择页切换时复位滚动位置
    LaunchedEffect(picker, edit.isEditing, edit.sessionId) {
        scrollState.scrollTo(0)
    }

    val goBack: () -> Unit = {
        when {
            picker != null -> picker = null
            edit.isEditing -> if (!busy) vm.cancelEdit()
            else -> onBack()
        }
    }
    // 系统返回按层级回退：选择页 → 编辑页 → 列表/上一页；保存/测试飞行中不打断
    BackHandler(enabled = picker != null || edit.isEditing) {
        when {
            picker != null -> picker = null
            edit.isEditing && !busy -> vm.cancelEdit()
        }
    }

    val title = when {
        picker == LlmDetailPicker.PROVIDER -> "选择服务商"
        picker == LlmDetailPicker.MODEL || picker == LlmDetailPicker.ACTIVE_MODEL -> "选择模型"
        edit.isEditing && edit.isNewProfile -> "新建服务商"
        edit.isEditing -> "编辑服务商"
        else -> "LLM 配置"
    }

    val editorActions = remember(vm) {
        object : LlmEditorActions {
            override fun updateName(value: String) = vm.updateEditName(value)
            override fun updateApiKey(value: String) = vm.updateEditApiKey(value)
            override fun updateApiBase(value: String) = vm.updateEditApiBase(value)
            override fun updateModel(value: String) = vm.updateEditModel(value)
            override fun selectProvider(providerId: String) = vm.selectEditProvider(providerId)
            override fun selectModel(modelId: String) = vm.selectEditModel(modelId)
            override fun fetchModels() = vm.fetchEditModels()
            override fun updateContextWindow(value: Int) = vm.updateEditContextWindow(value)
            override fun updateChapterMaxChars(value: Int) = vm.updateEditChapterMaxChars(value)
            override fun updateMaxOutputTokens(value: Int) = vm.updateEditMaxOutputTokens(value)
            override fun updateReasoningEffort(effort: ReasoningEffort) = vm.updateEditReasoningEffort(effort)
            override fun updateExplainReasoningEffort(effort: ReasoningEffort) =
                vm.updateEditExplainReasoningEffort(effort)
            override fun updateReasoningEffortCustom(value: String) =
                vm.updateEditReasoningEffortCustom(value)
            override fun updateExplainReasoningEffortCustom(value: String) =
                vm.updateEditExplainReasoningEffortCustom(value)
            override fun updateAutoTranslateNext(enabled: Boolean) = vm.updateEditAutoTranslateNext(enabled)
            override fun updateTemperature(value: Float) = vm.updateEditTemperature(value)
            override fun updateTopP(value: Float) = vm.updateEditTopP(value)
            override fun save() = vm.saveProfile()
            override fun test() = vm.testConnection()
        }
    }

    SettingsDetailScaffold(
        title = title,
        onBack = goBack,
        scrollState = scrollState,
        headerActions = {
            when {
                picker == null && !edit.isEditing -> {
                    GlassCircleButton(
                        icon = Icons.Filled.Add,
                        contentDescription = "添加服务商",
                        onClick = vm::addProfile,
                        size = 38.dp,
                        iconSize = 18.dp
                    )
                }
                picker == null && edit.isEditing -> {
                    LlmHeaderTextAction(
                        label = "保存",
                        onClick = vm::saveProfile,
                        enabled = !busy,
                        loading = edit.isSaving
                    )
                }
            }
        }
    ) {
        when {
            picker == LlmDetailPicker.PROVIDER -> {
                LlmProviderPickerPanel(
                    selectedProviderId = edit.draft.providerId,
                    onSelect = { providerId ->
                        vm.selectEditProvider(providerId)
                        picker = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppLayout.PagePadding)
                        .padding(top = 8.dp)
                )
                Spacer(Modifier.height(28.dp))
            }
            picker == LlmDetailPicker.MODEL -> {
                LlmModelPickerPanel(
                    state = edit,
                    actions = editorActions,
                    onPicked = { picker = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppLayout.PagePadding)
                        .padding(top = 8.dp)
                )
                Spacer(Modifier.height(28.dp))
            }
            picker == LlmDetailPicker.ACTIVE_MODEL -> {
                LlmActiveModelPickerPanel(
                    providerId = state.llmSettings.providerId,
                    selectedModelId = state.llmSettings.model,
                    modelsState = state.llmModels,
                    onFetchModels = vm::fetchActiveModels,
                    onSelectModel = vm::selectActiveModel,
                    onPicked = { picker = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppLayout.PagePadding)
                        .padding(top = 8.dp)
                )
                Spacer(Modifier.height(28.dp))
            }
            edit.isEditing -> {
                LlmProfileEditor(
                    state = edit,
                    actions = editorActions,
                    onOpenProviderPicker = { picker = LlmDetailPicker.PROVIDER },
                    onOpenModelPicker = { picker = LlmDetailPicker.MODEL },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppLayout.PagePadding)
                        .padding(top = 8.dp),
                    showName = true,
                    showAutoTranslateNext = true
                )
                Spacer(Modifier.height(28.dp))
            }
            else -> {
                // 当前服务商下的模型全部直接可切换，不需要为每个模型添加一份配置
                LlmGroupSection(
                    title = "翻译模型",
                    modifier = Modifier.padding(horizontal = AppLayout.PagePadding).padding(top = 8.dp)
                ) {
                    LlmActiveModelRow(
                        providerId = state.llmSettings.providerId,
                        selectedModelId = state.llmSettings.model,
                        modelsState = state.llmModels,
                        onClick = {
                            vm.reloadActiveModels()
                            picker = LlmDetailPicker.ACTIVE_MODEL
                        }
                    )
                }
                Spacer(Modifier.height(16.dp))
                SettingsSection(title = "服务商") {
                    LlmProfileList(
                        profiles = state.profiles,
                        activeProfileId = state.activeProfileId,
                        onSelect = vm::selectProfile,
                        onEdit = vm::editProfile,
                        onDelete = vm::deleteProfile
                    )
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
internal fun TranslationParamsDetailScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit
) {
    val state by vm.uiState.collectAsState()

    SettingsDetailScaffold(title = "翻译参数", onBack = onBack) {
        TranslationParamsSection(
            llmSettings = state.llmSettings,
            onUpdateContextWindow = vm::updateContextWindow,
            onUpdateChapterMaxChars = vm::updateChapterMaxChars,
            onUpdateMaxOutputTokens = vm::updateMaxOutputTokens,
            onUpdateTemperature = vm::updateTemperature,
            onUpdateTopP = vm::updateTopP
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    SettingsDetailScaffold(title = "关于", onBack = onBack) {
        Spacer(Modifier.height(2.dp))
        SettingsIdentityCard()
        AboutInfoCard()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AboutInfoCard() {
    SoftCard(
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            "译读是一款双语阅读器：导入 TXT 或 EPUB 书籍，逐章调用 LLM 生成译文，在中文与英文模式之间自由切换。",
            fontSize = 13.5.sp,
            lineHeight = 21.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
