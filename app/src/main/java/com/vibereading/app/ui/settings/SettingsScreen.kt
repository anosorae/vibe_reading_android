package com.vibereading.app.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibereading.app.ui.components.AppAlertDialog
import com.vibereading.app.ui.components.AppPageTitle
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets

@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    onOpenLogs: () -> Unit = {},
    onOpenLlmSettings: () -> Unit = {},
    onOpenTranslationParams: () -> Unit = {},
    onOpenTextReplaceRules: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    bottomChromePadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val stableInsets = LocalStableSystemBarInsets.current
    var showRegenerateTokenConfirm by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.toggleWebCompanion(true)
        if (!granted) {
            Toast.makeText(
                context,
                "未授予通知权限：伴读会照常运行，但通知栏不会显示常驻地址",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = stableInsets
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(8.dp))
            AppPageTitle("设置", modifier = Modifier.padding(horizontal = 20.dp))
            ThemeSettingsSection(
                theme = state.theme,
                onThemeModeChange = vm::updateThemeMode,
                onAccentChange = vm::updateAccent
            )
            LlmOverviewSection(
                state = state,
                onOpenLlmSettings = onOpenLlmSettings,
                onOpenTranslationParams = onOpenTranslationParams,
                onUpdateReasoningEffort = vm::updateReasoningEffort,
                onUpdateExplainReasoningEffort = vm::updateExplainReasoningEffort,
                onUpdateReasoningEffortCustom = vm::updateReasoningEffortCustom,
                onUpdateExplainReasoningEffortCustom = vm::updateExplainReasoningEffortCustom,
                onToggleAutoTranslateNext = vm::updateAutoTranslateNext
            )
            ReadingToolsSection(
                running = state.webCompanionRunning,
                url = state.webCompanionUrl,
                onOpenRules = onOpenTextReplaceRules,
                onToggle = { enabled ->
                    val needNotifPermission = enabled &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    if (needNotifPermission) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        vm.toggleWebCompanion(enabled)
                    }
                },
                onCopyUrl = {
                    clipboard.setText(AnnotatedString(it))
                    Toast.makeText(context, "已复制地址", Toast.LENGTH_SHORT).show()
                },
                // 重新生成会让旧地址与已打开网页/书签立即失效，先二次确认再执行。
                onRegenerateToken = { showRegenerateTokenConfirm = true },
                onOpenLogs = onOpenLogs
            )
            SettingsIdentityCard(onClick = onOpenAbout, showTagline = false)
            // AppShell 的悬浮底栏覆盖在内容上方；为最后一项预留完整的滚动安全区。
            Spacer(Modifier.height(bottomChromePadding))
        }
    }

    if (showRegenerateTokenConfirm) {
        AppAlertDialog(
            title = "重新生成 Token",
            message = "旧地址、已打开的网页和书签会立即失效，需要重新复制新地址访问。",
            confirmText = "重新生成",
            destructive = true,
            onConfirm = {
                showRegenerateTokenConfirm = false
                vm.regenerateWebCompanionToken()
                Toast.makeText(
                    context,
                    "Token 已重新生成，旧地址与已打开的网页已失效",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismissRequest = { showRegenerateTokenConfirm = false }
        )
    }
}
