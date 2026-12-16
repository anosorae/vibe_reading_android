package com.vibereading.app.ui.bookshelf

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 书架专属的字号刻度（方案 A · 晴空 iOS 极简）。
 *
 * 采用系统无衬线字体（Android 原生字形），以 12.5 / 11 / 10.5sp 的轻量层级替代
 * 旧版密排的 9.5 / 8.5sp 极小字，保证 3 列书封下书名与进度仍清晰可读。
 * 共享刻度（页面大标题、设置行）仍走 `AppPageTitle` / `AppTypography`，不在此重复。
 */
internal object ShelfTypography {
    /** 一级页大标题（书架） */
    val pageTitle = TextStyle(
        fontSize = 34.sp,
        lineHeight = 41.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp
    )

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

    /** 网格卡片书名 */
    val cardTitle = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold
    )

    /** 卡片次要行（章节数、列表行元信息） */
    val cardMeta = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium
    )

    /** 卡片百分比等数字 */
    val cardNumeric = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Bold
    )

    /** 列表行书名 */
    val rowTitle = TextStyle(
        fontSize = 16.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp
    )

    /** 列表行次级信息（当前章/未开始） */
    val rowMeta = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    )

    /** 列表行进度百分比 */
    val rowNumeric = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold
    )

    /** 底栏图标下的标签 */
    val navLabel = TextStyle(
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
}
