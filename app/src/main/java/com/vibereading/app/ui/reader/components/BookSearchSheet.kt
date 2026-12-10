package com.vibereading.app.ui.reader.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibereading.app.ui.reader.BookSearchUiState
import com.vibereading.app.ui.reader.readerChromeColors

/**
 * 书内搜索结果页（对齐 Legado `SearchContentActivity`，落为阅读器内底部抽屉）：
 * 查询提交后逐章增量出结果，可停止；点击任一结果跳到命中并进入搜索条模式。
 * 「正则/净化后搜索」切换时控制器自动重搜，本地草稿状态只活在本抽屉存活期。
 * 须在 `ReaderSheetTheme` 内调用（与其他阅读器弹窗同一皮肤）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookSearchSheet(
    state: BookSearchUiState,
    accentColor: Color,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (query: String, isRegex: Boolean, usePurifiedText: Boolean) -> Unit,
    onStop: () -> Unit,
    onOptionsChanged: (isRegex: Boolean, usePurifiedText: Boolean) -> Unit,
    onHitClick: (index: Int) -> Unit
) {
    val chrome = readerChromeColors(isDark)
    var queryDraft by remember { mutableStateOf(TextFieldValue(state.query)) }
    var regexDraft by remember { mutableStateOf(state.isRegex) }
    var purifiedDraft by remember { mutableStateOf(state.usePurifiedText) }
    val listState = rememberLazyListState()

    fun submit() {
        val query = queryDraft.text.trim()
        if (query.isNotEmpty()) {
            onSubmit(query, regexDraft, purifiedDraft)
        }
    }

    // 打开结果页时滚到当前命中（复用会话重开的行为，同 Legado initSearchResultList 的 scrollToPosition）
    LaunchedEffect(state.currentIndex) {
        if (state.currentIndex in state.hits.indices) {
            listState.scrollToItem(state.currentIndex)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = chrome.sheetBg,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "全文搜索",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = chrome.text
                )
                Spacer(Modifier.weight(1f))
                if (state.query.isNotEmpty() || state.hits.isNotEmpty()) {
                    Text(
                        "共 ${state.hits.size} 处",
                        style = MaterialTheme.typography.bodySmall,
                        color = chrome.mutedText
                    )
                }
                if (state.isSearching) {
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = onStop) {
                        Icon(Icons.Filled.Stop, contentDescription = "停止搜索", tint = accentColor)
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = chrome.divider)

            // 紧凑内嵌搜索栏（44dp 高、圆角浅底无描边，与阅读器抽屉的克制配色一致）；
            // 提交收进框内右侧图标按钮，不再单排大号药丸按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .background(chrome.pillBg, RoundedCornerShape(10.dp))
                    .height(44.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = chrome.mutedText,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (queryDraft.text.isEmpty()) {
                        Text("输入关键词", color = chrome.mutedText, fontSize = 15.sp)
                    }
                    BasicTextField(
                        value = queryDraft,
                        onValueChange = { queryDraft = it },
                        singleLine = true,
                        textStyle = TextStyle(color = chrome.text, fontSize = 15.sp),
                        cursorBrush = SolidColor(accentColor),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (queryDraft.text.isNotEmpty()) {
                    IconButton(
                        onClick = { queryDraft = TextFieldValue() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "清空",
                            tint = chrome.mutedText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(
                        onClick = { submit() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = "搜索",
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = regexDraft,
                    onClick = {
                        regexDraft = !regexDraft
                        onOptionsChanged(regexDraft, purifiedDraft)
                    },
                    label = { Text("正则表达式") }
                )
                FilterChip(
                    selected = purifiedDraft,
                    onClick = {
                        purifiedDraft = !purifiedDraft
                        onOptionsChanged(regexDraft, purifiedDraft)
                    },
                    label = { Text("净化后搜索") }
                )
            }

            if (state.isSearching) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = accentColor,
                    trackColor = chrome.divider
                )
            }
            state.errorMessage?.let { message ->
                Text(
                    message,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }

            Spacer(Modifier.height(4.dp))
            when {
                state.hits.isNotEmpty() -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)
                    ) {
                        itemsIndexed(state.hits, key = { index, _ -> index }) { index, hit ->
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (index == state.currentIndex) {
                                                accentColor.copy(alpha = 0.12f)
                                            } else {
                                                Color.Transparent
                                            }
                                        )
                                        .clickable { onHitClick(index) }
                                        .padding(horizontal = 20.dp, vertical = 10.dp)
                                ) {
                                    Column {
                                        Text(
                                            hit.chapterTitle,
                                            color = accentColor,
                                            fontSize = 14.sp,
                                            fontWeight = if (hit.chapterId == state.startChapterId) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Medium
                                            }
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = buildAnnotatedString {
                                                val hitEnd = (hit.snippetHitStart + hit.snippetHitLength)
                                                    .coerceAtMost(hit.snippet.length)
                                                append(hit.snippet.substring(0, hit.snippetHitStart.coerceAtMost(hit.snippet.length)))
                                                withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)) {
                                                    append(hit.snippet.substring(hit.snippetHitStart.coerceAtMost(hit.snippet.length), hitEnd))
                                                }
                                                append(hit.snippet.substring(hitEnd))
                                            },
                                            color = chrome.text,
                                            fontSize = 14.sp,
                                            lineHeight = 20.sp
                                        )
                                    }
                                }
                                if (index < state.hits.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = chrome.divider,
                                        modifier = Modifier.padding(horizontal = 20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                !state.isSearching -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (state.query.isBlank()) "输入关键词后开始搜索" else "未找到结果",
                            color = chrome.mutedText,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("正在搜索…", color = chrome.mutedText, fontSize = 14.sp)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
