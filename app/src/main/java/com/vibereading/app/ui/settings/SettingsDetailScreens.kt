package com.vibereading.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.ui.components.DetailPageHeader
import com.vibereading.app.ui.components.LlmEditorActions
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
                .verticalScroll(scrollState)
        ) {
            DetailPageHeader(
                title = title,
                onBack = onBack,
                modifier = Modifier.padding(top = 6.dp)
            )
            Spacer(Modifier.height(2.dp))
            content()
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

@Composable
internal fun LlmSettingsDetailScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit
) {
    val state by vm.uiState.collectAsState()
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
            override fun updateAutoTranslateNext(enabled: Boolean) = vm.updateEditAutoTranslateNext(enabled)
            override fun updateTemperature(value: Float) = vm.updateEditTemperature(value)
            override fun updateTopP(value: Float) = vm.updateEditTopP(value)
            override fun save() = vm.saveProfile()
            override fun test() = vm.testConnection()
        }
    }

    // 编辑配置时系统返回先回到配置列表，不直接退出页面丢失草稿。
    BackHandler(enabled = state.llmEdit.isEditing && !state.llmEdit.isSaving) { vm.cancelEdit() }

    SettingsDetailScaffold(title = "LLM 配置", onBack = onBack) {
        LlmProfilesSection(
            state = state,
            onSelect = vm::selectProfile,
            onEdit = vm::editProfile,
            onDelete = vm::deleteProfile,
            onAdd = vm::addProfile,
            onCancelEdit = vm::cancelEdit,
            actions = editorActions
        )
        Spacer(Modifier.height(24.dp))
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
