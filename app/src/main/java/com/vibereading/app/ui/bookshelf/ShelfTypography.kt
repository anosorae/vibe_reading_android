package com.vibereading.app.ui.bookshelf

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 书架专属的字号刻度（方案 A · 晴空 iOS 极简）。
 *
 * 采用系统无衬线字体（Android 原生字形），以 14.5 / 13 / 12 / 10.5sp 的清晰层级替代
 * 旧版密排的极小字：网格书名允许两行，列表行三行文字靠字号与留白区分，不靠颜色抢眼。
 * 共享刻度（页面大标题、设置行）仍走 `AppPageTitle` / `AppTypography`，不在此重复。
 */
internal object ShelfTypography {
    /** 筛选/分组玻璃胶囊标签 */
    val pillLabel = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold
    )

    /** 次级玻璃胶囊标签（分组） */
    val pillSecondary = pillLabel.copy(fontWeight = FontWeight.Medium)

    /** 搜索框输入与占位 */
    val searchText = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)

    /** 网格卡片书名：两行，字重克制，与封面一起承担主要视觉重量 */
    val cardTitle = TextStyle(
        fontSize = 14.5.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Medium
    )

    /** 网格卡片进度小字（单行次要色） */
    val cardMeta = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    )

    /** 列表行书名 */
    val rowTitle = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.1).sp
    )

    /** 列表行次级信息（当前章/未开始） */
    val rowMeta = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    )

    /** 列表行第二行进度说明（补充百分比与总章数） */
    val rowMetaSecondary = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    )

    /** 书籍操作菜单书本头：书名 */
    val menuTitle = TextStyle(
        fontSize = 14.5.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold
    )

    /** 书籍操作菜单书本头：章节与译文计数 */
    val menuMeta = TextStyle(
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Normal
    )

    /** 空态标题（书架空态等） */
    val emptyTitle = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold
    )

    /** 空态说明与无结果提示 */
    val emptyBody = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    )

    /** 分组管理行：分组名 */
    val groupTitle = TextStyle(
        fontSize = 15.5.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    )

    /** 分组管理行：书籍数 */
    val groupMeta = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    )

    /** 底栏图标下的标签 */
    val navLabel = TextStyle(
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
}
