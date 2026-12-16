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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.vibereading.app.ui.components.AppPageTitle
import com.vibereading.app.ui.components.DetailPageHeader
import com.vibereading.app.ui.theme.LocalStableSystemBarInsets

@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    onBack: () -> Unit,
    onOpenLogs: () -> Unit = {},
    onOpenLlmSettings: () -> Unit = {},
    onOpenTranslationParams: () -> Unit = {},
    onOpenTextReplaceRules: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    showTopBar: Boolean = true,
    bottomChromePadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val state by vm.uiState.collectAsState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val stableInsets = LocalStableSystemBarInsets.current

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
                .verticalScroll(rememberScrollState())
        ) {
            if (showTopBar) {
                DetailPageHeader(
                    title = "设置",
                    onBack = onBack,
                    modifier = Modifier.padding(top = 8.dp)
                )
            } else {
                Spacer(Modifier.height(8.dp))
                AppPageTitle("设置", modifier = Modifier.padding(horizontal = 20.dp))
            }
            ThemeSettingsSection(
                theme = state.theme,
                onThemeModeChange = vm::updateThemeMode,
                onAccentChange = vm::updateAccent
            )
            LlmOverviewSection(
                state = state,
                onOpenLlmSettings = onOpenLlmSettings,
                onOpenTranslationParams = onOpenTranslationParams,
                onToggleThinking = vm::updateThinking,
                onToggleExplainThinking = vm::updateExplainThinking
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
                onRegenerateToken = {
                    vm.regenerateWebCompanionToken()
                    Toast.makeText(
                        context,
                        "Token 已重新生成，旧地址与已打开的网页已失效",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onOpenLogs = onOpenLogs
            )
            SettingsIdentityCard(onClick = onOpenAbout, showTagline = false)
            // AppShell 的悬浮底栏覆盖在内容上方；为最后一项预留完整的滚动安全区。
            Spacer(
                Modifier.height(
                    if (showTopBar) 28.dp
                    else bottomChromePadding
                )
            )
        }
    }
}
