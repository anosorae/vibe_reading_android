package com.vibereading.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ReadingTimeRepository
import java.time.Duration
import java.time.ZonedDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class StatisticsUiState(
    val isLoading: Boolean = true,
    val stats: ReadingStats = readingStatsOf(emptyList())
)

/** 统计页：与书架共用 `BookRepository.getShelfItems()` 数据源，时长来自 `reading_time_daily` 聚合。 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsViewModel(
    bookRepo: BookRepository,
    readingTimeRepo: ReadingTimeRepository,
    private val now: () -> ZonedDateTime = { ZonedDateTime.now() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(StatisticsUiState())
    val uiState: StateFlow<StatisticsUiState> = _uiState.asStateFlow()
    private val today = MutableStateFlow(now().toLocalDate())
    private var dateUpdateJob: Job? = null

    /**
     * 统计页是否可见。默认 true：ViewModel 单元测试不依赖页面生命周期即可等待首帧；
     * 页面不可见时由 [onBackground] 置 false，取消 Room 聚合流订阅，避免后台随写库反复聚合。
     */
    private val screenActive = MutableStateFlow(true)

    init {
        viewModelScope.launch {
            screenActive.flatMapLatest { active ->
                if (!active) {
                    emptyFlow<ReadingStats>()
                } else {
                    combine(
                        bookRepo.getShelfItems(),
                        readingTimeRepo.observeDailyTotals(),
                        readingTimeRepo.observeBookTotals(),
                        today
                    ) { items, daily, bookTotals, date ->
                        readingStatsOf(
                            items,
                            ReadingTimeSnapshot(
                                dailyTotals = daily.associate { it.epochDay to it.seconds },
                                bookTotals = bookTotals.associate { it.bookId to it.seconds },
                                todayEpochDay = date.toEpochDay()
                            )
                        )
                    }
                }
            }.collect { stats ->
                _uiState.update { StatisticsUiState(isLoading = false, stats = stats) }
            }
        }
    }

    /**
     * 重进 Tab / 返回前台立即刷新。仅前台可见时运行日期轮询：每轮最多等 60 秒
     * （临近午夜则等到午夜），唤醒后比较本地日期；跨午夜、系统时区变化或手动改时间
     * 都能在 1 分钟内传播到统计。
     */
    fun onForeground() {
        today.value = now().toLocalDate()
        screenActive.value = true
        dateUpdateJob?.cancel()
        dateUpdateJob = viewModelScope.launch {
            while (isActive) {
                val current = now()
                val nextMidnight = current.toLocalDate().plusDays(1).atStartOfDay(current.zone)
                val millisToMidnight = Duration.between(current, nextMidnight).toMillis().coerceAtLeast(1L)
                delay(minOf(DATE_POLL_INTERVAL_MS, millisToMidnight))
                val date = now().toLocalDate()
                if (date != today.value) today.value = date
            }
        }
    }

    fun onBackground() {
        screenActive.value = false
        dateUpdateJob?.cancel()
        dateUpdateJob = null
    }

    private companion object {
        const val DATE_POLL_INTERVAL_MS = 60_000L
    }

    class Factory(
        private val bookRepo: BookRepository,
        private val readingTimeRepo: ReadingTimeRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StatisticsViewModel(bookRepo, readingTimeRepo) as T
        }
    }
}
