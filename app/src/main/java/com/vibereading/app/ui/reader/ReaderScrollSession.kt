package com.vibereading.app.ui.reader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.vibereading.app.domain.parser.TextPurifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 滚动模式 chunks 构建、恢复定位、可见项跟踪和程序化跳章。 */
@Stable
class ReaderScrollSession internal constructor(val listState: LazyListState) {
    var chunks by mutableStateOf<List<ScrollItem>>(emptyList())
        internal set
    var suppressTracking by mutableStateOf(false)
        internal set
    var pendingJumpChapter by mutableStateOf<Long?>(null)
        private set
    var pendingJumpOffset by mutableStateOf(0)
        private set

    /** 最近一次由滚动可见项上报回 VM 的（章, offset）；用于区分「用户滚动回写」与外部定位。 */
    internal var lastTrackedChapterId: Long? = null
        private set
    internal var lastTrackedOffset: Int = -1
        private set

    fun jumpTo(id: Long, offset: Int = 0, navigate: (Long, Int) -> Unit) {
        pendingJumpChapter = id
        pendingJumpOffset = offset
        clearTrackedPosition()
        navigate(id, offset)
    }

    internal fun finishJump() {
        pendingJumpChapter = null
    }

    internal fun recordTrackedPosition(chapterId: Long, offset: Int) {
        lastTrackedChapterId = chapterId
        lastTrackedOffset = offset
    }

    internal fun isTrackedPosition(chapterId: Long?, offset: Int?): Boolean =
        chapterId != null && offset != null &&
            lastTrackedChapterId == chapterId && lastTrackedOffset == offset

    internal fun clearTrackedPosition() {
        lastTrackedChapterId = null
        lastTrackedOffset = -1
    }
}

@Composable
fun rememberReaderScrollSession(
    isPagerMode: Boolean,
    state: ReaderUiState,
    titleMode: Int,
    purifier: TextPurifier?,
    ruleFingerprint: String,
    updateProgress: (Long, Int) -> Unit
): ReaderScrollSession {
    // 滚动位置同样以 DB 的 chapterId+offset 为唯一事实源（见 readerProcessGeneration 注释），
    // 跨进程恢复的列表索引指向已销毁的 chunk 列表，交给定位 effect 按保存 offset 重锚。
    val listState = androidx.compose.runtime.key(readerProcessGeneration) { rememberLazyListState() }
    val session = remember(listState) { ReaderScrollSession(listState) }

    LaunchedEffect(titleMode, ruleFingerprint) {
        session.chunks = emptyList()
        session.clearTrackedPosition()
    }
    LaunchedEffect(!isPagerMode, state.chapters, titleMode, ruleFingerprint) {
        if (!isPagerMode && state.chapters.isNotEmpty()) {
            val updated = withContext(Dispatchers.Default) { buildScrollChunks(state.chapters, titleMode, purifier) }
            if (updated != session.chunks) {
                session.suppressTracking = true
                session.chunks = updated
                session.clearTrackedPosition()
            }
        }
    }
    LaunchedEffect(session.chunks, !isPagerMode, state.activeChapterId, state.position?.offset) {
        if (isPagerMode || session.chunks.isEmpty() || !state.restoreReady) return@LaunchedEffect
        // 滚动可见项上报会同步回写 state.position，从而重启本 effect；若当前位置正是
        // 刚上报的跟踪位置，说明不是外部恢复/跳转，跳过 scrollToItem——否则快速滑动时
        // 会被反复拉回旧项，并反复进入 300ms 抑制窗口导致进度停更与卡顿。
        if (session.isTrackedPosition(state.activeChapterId, state.position?.offset)) return@LaunchedEffect
        val index = session.chunks.indexInChunks(state.activeChapterId, state.position?.offset ?: 0)
            ?: return@LaunchedEffect
        session.suppressTracking = true
        listState.scrollToItem(index)
        delay(300)
        session.suppressTracking = false
    }
    LaunchedEffect(listState, session.chunks, isPagerMode) {
        if (isPagerMode) return@LaunchedEffect
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index?.let { session.chunks.getOrNull(it) }
        }.collect { visibleItem ->
            if (session.suppressTracking || session.pendingJumpChapter != null || visibleItem == null) return@collect
            session.recordTrackedPosition(visibleItem.chapterId, visibleItem.sourceStartOffset)
            updateProgress(visibleItem.chapterId, visibleItem.sourceStartOffset)
        }
    }
    // pendingJumpOffset/Chapter 进 key：同章连续跳转时 activeChapterId 不变，
    // 只靠章 id 时 effect 不重跑且 pending 永不清除（可见项跟踪会被一直抑制）
    LaunchedEffect(
        state.activeChapterId, session.chunks.size,
        session.pendingJumpChapter, session.pendingJumpOffset
    ) {
        val pending = session.pendingJumpChapter
        if (pending != null && pending == state.activeChapterId) {
            session.chunks.indexInChunks(state.activeChapterId, session.pendingJumpOffset)?.let { index ->
                session.suppressTracking = true
                listState.scrollToItem(index)
                delay(300)
                session.suppressTracking = false
            }
            session.finishJump()
        }
    }
    return session
}
