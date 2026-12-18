package com.vibereading.app.ui.bookshelf

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 书架版面的唯一度量来源（方案 A · 晴空 iOS 极简）。
 *
 * 网格与列表共用同一套视觉语言：封面直接落在页面上、不套白色卡片容器。
 * 网格是 3 列封面流（页面左右 20dp、列间距 14dp、行间距 26dp、封面 10dp 圆角），
 * 封面下只保留两行书名与一行灰色进度小字，不再画进度条和主色百分比。
 * 列表是 52dp 宽封面的无分隔线列表行（上下 14dp 留白、图文间距 16dp），
 * 靠留白分组，不再给每一行套带投影的白色厚卡。卡片宽度不写死：列数按可用宽度推，
 * 392dp 屏上正好落到 3 列 × 108dp，与方案 A 效果图一致。
 */
internal object ShelfMetrics {
    /** 页面左右留白：网格卡片与悬浮底栏共用同一条对齐线 */
    val PagePadding = 20.dp

    /** 顶栏与排序行的左右留白：与网格、底栏共用同一条对齐线 */
    val HeaderPadding = 20.dp

    /** 网格列间距与行间距（列更紧、行更松，给两行书名与进度小字留呼吸） */
    val GridSpacing = 14.dp
    val GridRowSpacing = 26.dp

    /** 卡片宽度下限：再窄书名就只能显示一两个字 */
    val MinCardWidth = 118.dp

    /** 封面宽高比（宽/高）：方案 A 效果图 108×152 */
    const val CoverAspect = 108f / 152f

    /** 封面圆角 */
    val CardCorner = 10.dp

    /** 列表行：52dp 宽封面、8dp 圆角、上下 14dp 留白、图文间距 16dp，行间无分隔线 */
    val ListCoverWidth = 52.dp
    val ListCoverCorner = 8.dp
    val ListRowVerticalPadding = 14.dp
    val ListContentGap = 16.dp

    /** 顶栏两枚玻璃圆钮的间距（圆钮尺寸由 GlassCircleButton 默认 40dp 统一） */
    val HeaderButtonGap = 10.dp

    /**
     * 排序/分组筛选行：34dp 胶囊置于 48dp 触控热区中央。
     * 展开态顶部留白 7dp + 胶囊居中余量 7dp，使胶囊视觉顶边（距顶栏 14dp）
     * 正好与统计页首张卡片顶边对齐；向下滚动 28dp 内顶部留白与底部留白收掉、
     * 胶囊同步上提 7dp，整行 61→48dp，触控热区保持 48dp 不缩。
     */
    val SortRowTopPadding = 7.dp
    val SortRowBottomPadding = 6.dp
    val SortPillHeight = 34.dp
    val SortRowTouchHeight = 48.dp
    /** 展开态胶囊居中余量：收紧时胶囊最多上提这段距离，同时仍留在 48dp 触控热区内 */
    val SortPillMaxLift = 7.dp
    val SortRowCollapseDistance = 28.dp

    /** 液态玻璃悬浮底栏：条高 52dp（紧凑 iOS 风格，单项触控仍 ≥48dp）、全胶囊圆角 26dp、距手势区 12dp、选中胶囊内缩 4dp */
    val NavBarHeight = 52.dp
    val NavBarCorner = 26.dp
    val NavBarBottomGap = 12.dp
    val NavItemInset = 4.dp
    /** 选中胶囊圆角 =（条高 - 内缩×2）÷ 2，维持全胶囊 */
    val NavItemCorner = 22.dp

    /** 滚动呼吸：列表最后一项完整滚出玻璃底栏所需的额外余量（玻璃栏下方有内容透出） */
    val NavBarScrollBreath = 16.dp

    /** 蓝色玻璃加号按钮：54dp 圆形玻璃钮（与底栏同材质语言） */
    val NavFabSize = 54.dp
    val NavFabCorner = 27.dp
}

/**
 * 网格列数：按可用宽度推，手机至少 3 列（视觉基线就是 3 列密排），
 * 平板/折叠屏展开后自动加列。
 *
 * 列数只决定「一行几本书」；封面高度再由列宽按书封比例推出。不要把封面高度写成
 * 屏高的比例 —— 那种算法在平板上一屏 3 行会把封面拉成方块。
 */
internal fun shelfColumns(
    availableWidth: Dp,
    pagePadding: Dp = ShelfMetrics.PagePadding,
    spacing: Dp = ShelfMetrics.GridSpacing,
    minCardWidth: Dp = ShelfMetrics.MinCardWidth
): Int = maxOf(
    3,
    ((availableWidth - pagePadding * 2 + spacing) / (minCardWidth + spacing)).toInt()
)

/** 列宽：可用宽度扣掉左右留白与列间距后均分。 */
internal fun shelfCardWidth(
    availableWidth: Dp,
    columns: Int,
    pagePadding: Dp = ShelfMetrics.PagePadding,
    spacing: Dp = ShelfMetrics.GridSpacing
): Dp = (availableWidth - pagePadding * 2 - spacing * (columns - 1)) / columns

/**
 * 已读章节数 —— 封面徽标的 `N` 与正文「已读 N / M 章」共用这一个算法。
 *
 * `BookShelfItem.progress` 是「最后阅读章节的 1-based 序号 ÷ 总章数」，所以乘回去
 * **四舍五入**就还原出章节序号（用截断会在 `(3f/110f)*110f` 这类浮点误差上少 1 章）。
 * 有进度即至少 1 章，并夹在总章数以内。
 */
internal fun readChapters(progress: Float, totalChapters: Int): Int {
    if (totalChapters <= 0 || progress <= 0f) return 0
    return (progress * totalChapters).roundToInt().coerceIn(1, totalChapters)
}

/**
 * 百分比标签。设计稿六张卡片的取值（2.7%→3、0.9%→1、0.2%→0、29.2%→29、3.8%→4、13.3%→13）
 * 全部与四舍五入吻合，所以这里用 round 而不是 ceil —— 用 ceil 会把「刚开始读」显示成 1%。
 */
internal fun percentLabel(progress: Float): String =
    "${(progress.coerceIn(0f, 1f) * 100f).roundToInt()}%"

/** 网格卡片下方的灰色进度小字：单行，不显示百分比与进度条。 */
internal fun gridProgressLabel(progress: Float, totalChapters: Int): String {
    val read = readChapters(progress, totalChapters)
    return when {
        totalChapters <= 0 -> "尚未开始"
        read >= totalChapters -> "已读完"
        read > 0 -> "$read/$totalChapters 章"
        else -> "共 $totalChapters 章"
    }
}

/** 列表行第二行灰色进度说明：补充百分比与总章数。 */
internal fun listProgressLabel(progress: Float, totalChapters: Int): String {
    val read = readChapters(progress, totalChapters)
    return when {
        totalChapters <= 0 -> "尚未开始"
        read >= totalChapters -> "已读完 · 共 $totalChapters 章"
        read > 0 -> "已读 $read/$totalChapters 章 · ${percentLabel(progress)}"
        else -> "共 $totalChapters 章"
    }
}

/** 排序行滚动收紧进度：0 = 展开（与统计首卡对齐），1 = 收紧到 48dp 触控行高。 */
internal fun sortRowCollapseFraction(scrollOffsetPx: Float, distancePx: Float): Float {
    if (distancePx <= 0f || scrollOffsetPx <= 0f) return 0f
    return (scrollOffsetPx / distancePx).coerceIn(0f, 1f)
}
