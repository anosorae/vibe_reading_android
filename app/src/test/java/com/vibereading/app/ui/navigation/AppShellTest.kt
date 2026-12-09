package com.vibereading.app.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppShellTest {
    @get:Rule val compose = createComposeRule()

    private fun setContentWithBar(stableInsets: WindowInsets) {
        compose.setContent {
            MaterialTheme {
                GlassBottomBar(
                    stableInsets = stableInsets,
                    selectedTab = AppTab.BOOKSHELF,
                    onSelect = {},
                    captureLayer = rememberGraphicsLayer(),
                    captureTick = remember { mutableIntStateOf(0) }
                )
            }
        }
    }

    @Test
    fun `bottom navigation exposes three tabs`() {
        setContentWithBar(WindowInsets(0))
        compose.onNodeWithText("书架").assertIsDisplayed()
        compose.onNodeWithText("统计").assertIsDisplayed()
        compose.onNodeWithText("我的").assertIsDisplayed()
    }

    @Test
    fun `bottom navigation remains visible above gesture navigation inset`() {
        setContentWithBar(WindowInsets(bottom = 24.dp))
        compose.onNodeWithText("书架").assertIsDisplayed()
        compose.onNodeWithText("统计").assertIsDisplayed()
        compose.onNodeWithText("我的").assertIsDisplayed()
    }

    @Test
    fun `swiping app tab pager moves between pages`() {
        lateinit var pagerState: PagerState
        compose.setContent {
            MaterialTheme {
                val state = rememberPagerState { AppTab.entries.size }
                pagerState = state
                AppTabPager(state = state, modifier = Modifier.fillMaxSize()) { tab ->
                    Text(tab.label)
                }
            }
        }

        compose.onNodeWithText("书架").assertIsDisplayed()

        compose.onRoot().performTouchInput { swipeLeft() }
        // 手势后 Pager 还要跑一段吸附动画；waitForIdle 在 CI 负载下可能先返回，
        // 直接断言 currentPage 会偶发拿到 0。等到真正落页再断言。
        compose.waitUntil(timeoutMillis = 5_000) { pagerState.currentPage == 1 }
        compose.onNodeWithText("统计").assertIsDisplayed()

        compose.onRoot().performTouchInput { swipeRight() }
        compose.waitUntil(timeoutMillis = 5_000) { pagerState.currentPage == 0 }
        compose.onNodeWithText("书架").assertIsDisplayed()
    }
}
