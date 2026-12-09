#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""生成译读桌面图标资产（矢量 XML + 各密度 PNG）。

设计取向（参考微信读书图标的极简语言）：**蓝底 + 两个白色大色块**——
贴底出血的白色摊开书（背景层）+ 上方一枚白色对话气泡（前景层，气泡里是加粗的
「文」「A」，一眼说明这是双语阅读器）。不加细线、不加阴影、不做页面纹理，
小尺寸下也不会糊。

单一几何源：书本、气泡、字形、渐变只在这里定义一次，同时产出：

  res/drawable/ic_launcher_background.xml   adaptive 背景层（108dp 满铺，含贴底的书）
  res/drawable/ic_launcher_foreground.xml   adaptive 前景层（108dp，气泡 + 字形）
  res/drawable/ic_launcher_monochrome.xml   Android 13+ 主题图标单色层
  res/drawable/ic_splash_icon.xml           系统启动页方块图标（预缩居中，抵消平台裁剪）
  res/drawable/ic_brand_icon.xml            品牌页方块图标（与上同源的全图版本）
  res/drawable/ic_brand_mark.xml            App 内单色书本标（24dp 视口）
  res/mipmap-anydpi-v26/ic_launcher.xml     adaptive icon（含 monochrome）
  res/mipmap-anydpi-v26/ic_launcher_round.xml
  res/mipmap-*/ic_launcher.png / ic_launcher_round.png

硬约束（脚本内断言，违反直接失败，不静默跳过）：

  1. 前景层墨迹（含描边半宽）全部落在中心 66dp 安全圆内；
     背景层的书是贴底出血的，按设计就该被系统蒙版裁切，不参与这条断言；
  2. 前景层必须是 108dp vector —— 历史上它是 ``<inset 22dp>`` 包 24dp 矢量，
     固有尺寸只有 68dp 且 inset 是绝对 dp，系统启动页把图标放大绘制时
     inset 不跟着缩放，导致图标被裁切、偏大偏位；
  3. 产出的 PNG 不是纯色 —— 曾有一版各密度 PNG 是纯蓝方块占位。

用法::

    python tools/build_launcher_icon.py           # 生成并校验
    python tools/build_launcher_icon.py --check   # 只校验几何，不写文件
    python tools/build_launcher_icon.py --preview # 渲染桌面观感预览到系统临时目录
"""

from __future__ import annotations

import math
import re
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"

# ── 画布与安全区（dp） ──────────────────────────────────────────────────────
CANVAS = 108.0
CENTER = CANVAS / 2
SAFE_RADIUS = 33.0  # 中心 66dp 安全圆；常见蒙版可见范围是 72dp（半径 36dp）

# ── 配色 ────────────────────────────────────────────────────────────────────
BG_TOP = (0x4A, 0xA3, 0xFF)      # 顶部：亮品牌蓝
BG_BOTTOM = (0x0B, 0x6F, 0xDF)   # 底部：App 默认强调色 IndigoColors.Accent 附近
WHITE = (0xFF, 0xFF, 0xFF)
GLYPH = (0x0A, 0x6F, 0xDE)
BUBBLE_SHADOW = (0x05, 0x2A, 0x5E)
BUBBLE_SHADOW_ALPHA = 0.14
BUBBLE_SHADOW_OFFSET = 2.0

# ── 书（背景层，贴底出血） ──────────────────────────────────────────────────
# 摊开书的经典轮廓（微信读书式）：浅笑形弧线，**两侧高、书脊低**。弧线分左右
# 两页、两段三次贝塞尔镜像拼接：近外缘控制点取外缘高度（起笔水平），近书脊
# 控制点高于谷底，使两侧弧线在书脊处以约 19° 斜率交汇成柔和折线——保留左右
# 书页的分割感，但远缓于旧版 71° 的尖刺 V 缺口；全程 y 单调下凹，无驼峰。
BOOK_OUTER_Y = 70.0        # 两页外缘处的顶边高度
BOOK_SPINE_Y = 80.0        # 书脊谷底的顶边高度（左右页弧线的交汇点）
BOOK_CTRL_OUTER_X = 18.0   # 左页弧近外缘控制点 x（右页镜像）
BOOK_CTRL_SPINE_X = 38.0   # 左页弧近书脊控制点 x（右页镜像）
BOOK_CTRL_SPINE_Y = 74.5   # 左页弧近书脊控制点 y（高于谷底 → 书脊折线斜率约 19°/侧）

# ── 气泡（前景层） ──────────────────────────────────────────────────────────
BUBBLE_LEFT, BUBBLE_TOP = 31.0, 26.0
BUBBLE_RIGHT, BUBBLE_BOTTOM = 77.0, 58.0
BUBBLE_RADIUS = 12.0
BUBBLE_TAIL = [(41.0, 56.0), (35.0, 67.0), (52.0, 57.0)]

# ── 字形：气泡里的「文」「A」，加粗圆头描边 ─────────────────────────────────
STROKE = 2.6
WEN = [
    ((43.8, 34.5), (45.2, 37.6)),   # 点
    ((37.5, 40.2), (50.5, 40.2)),   # 横
    ((47.6, 40.6), (38.4, 49.5)),   # 撇
    ((40.4, 40.6), (49.6, 49.5)),   # 捺
]
LETTER_A = [
    ((64.0, 34.8), (57.6, 49.5)),   # 左斜
    ((64.0, 34.8), (70.4, 49.5)),   # 右斜
    ((59.5, 45.2), (68.5, 45.2)),   # 横档
]

# ── 其它画布 ────────────────────────────────────────────────────────────────
# 两份自包含方块图标共用同一几何、同一 288 单位视口，只有画面摆放不同：
# - ic_brand_icon.xml（品牌页用）：画面铺满视口，Overlay 按 192dp 全图渲染；
# - ic_splash_icon.xml（系统启动页用）：平台启动页把视口按 288dp 显示并居中
#   裁剪到 192dp 图标框（实测：改固有尺寸/改视口都不改变该口径，特征点整体
#   外扩 1.5 倍），故画面预缩到视口中心 192 单位，裁剪窗口恰好框住全图。
# 两份最终在屏幕上呈现同一张全图（192dp），交接时无比例突变。
SPLASH_CANVAS = 288.0      # 视口尺寸（单位）
SPLASH_ART = 192.0         # 全图画面在视口中的边长（单位，与呈现尺寸 dp 一致）
SPLASH_ICON_DP = 192.0     # 两份矢量的固有尺寸（dp）
SPLASH_CORNER = 0.22       # 圆角占画面边长比例（iOS 观感）

MIPMAP_SIZES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}
SUPERSAMPLE = 4


class Transform:
    """108dp 空间 → 目标视口的等比映射。"""

    def __init__(self, scale: float, offset_x: float, offset_y: float) -> None:
        self.scale = scale
        self.offset_x = offset_x
        self.offset_y = offset_y

    def __call__(self, point) -> tuple[float, float]:
        return (
            self.offset_x + point[0] * self.scale,
            self.offset_y + point[1] * self.scale,
        )


IDENTITY = Transform(1.0, 0.0, 0.0)
# 品牌页全图：108dp 空间 → 视口，画面铺满（ic_brand_icon）
FULL = Transform(SPLASH_CANVAS / CANVAS, 0.0, 0.0)
# 系统启动页预缩图：画面缩到视口中心的 SPLASH_ART 单位（四周透明边，平台
# 居中裁剪时不显示），裁剪后正好呈现全图（ic_splash_icon）
SPLASH_OFFSET = (SPLASH_CANVAS - SPLASH_ART) / 2
SPLASH = Transform(SPLASH_ART / CANVAS, SPLASH_OFFSET, SPLASH_OFFSET)

# 桌面图标专用局部变换：自适应图标只看中心约 72dp（66dp 安全圆），与启动页
# 方块是两种呈现——气泡按 0.75 缩进安全圆并居中，书页上提 6dp 使蒙版内
# 可见带更厚；书底仍延长到画布底边（背景层出血，不留蓝条）。启动页/品牌页
# 方块（FULL/SPLASH）不受影响，仍是用户认可的全图构图。
LAUNCHER_FG_SCALE = 0.75
LAUNCHER_FG = Transform(
    LAUNCHER_FG_SCALE,
    CENTER * (1 - LAUNCHER_FG_SCALE),
    CENTER * (1 - LAUNCHER_FG_SCALE),
)
LAUNCHER_BG = Transform(1.0, 0.0, -6.0)


# ── 几何校验 ────────────────────────────────────────────────────────────────
def foreground_ink_points() -> list[tuple[float, float]]:
    """前景层所有墨迹顶点（气泡圆角矩形 + 尾巴 + 字形端点）。"""
    pts: list[tuple[float, float]] = list(BUBBLE_TAIL)
    # 圆角矩形的极值点：四条边的中点 + 四个圆角弧的远端
    pts += [
        ((BUBBLE_LEFT + BUBBLE_RIGHT) / 2, BUBBLE_TOP),
        ((BUBBLE_LEFT + BUBBLE_RIGHT) / 2, BUBBLE_BOTTOM),
        (BUBBLE_LEFT, (BUBBLE_TOP + BUBBLE_BOTTOM) / 2),
        (BUBBLE_RIGHT, (BUBBLE_TOP + BUBBLE_BOTTOM) / 2),
    ]
    for cx, cy in (
        (BUBBLE_LEFT + BUBBLE_RADIUS, BUBBLE_TOP + BUBBLE_RADIUS),
        (BUBBLE_RIGHT - BUBBLE_RADIUS, BUBBLE_TOP + BUBBLE_RADIUS),
        (BUBBLE_LEFT + BUBBLE_RADIUS, BUBBLE_BOTTOM - BUBBLE_RADIUS),
        (BUBBLE_RIGHT - BUBBLE_RADIUS, BUBBLE_BOTTOM - BUBBLE_RADIUS),
    ):
        for step in range(0, 91, 15):
            rad = math.radians(step)
            for sx, sy in ((1, -1), (-1, -1), (1, 1), (-1, 1)):
                pts.append((cx + sx * BUBBLE_RADIUS * math.cos(rad),
                            cy + sy * BUBBLE_RADIUS * math.sin(rad)))
    for segs in (WEN, LETTER_A):
        for a, b in segs:
            pts += [a, b]
    return pts


def assert_safe_zone() -> float:
    """按桌面图标实际前景（LAUNCHER_FG 变换后）测量墨迹到中心的最远距离。"""
    half_stroke = STROKE * LAUNCHER_FG_SCALE / 2
    worst = max(
        math.hypot(x - CENTER, y - CENTER)
        for x, y in (LAUNCHER_FG(p) for p in foreground_ink_points())
    ) + half_stroke
    if worst > SAFE_RADIUS:
        raise SystemExit(
            f"前景墨迹超出 66dp 安全圆：最远点距中心 {worst:.2f}dp > {SAFE_RADIUS}dp"
        )
    return worst


# ── 路径与 XML ──────────────────────────────────────────────────────────────
def fmt(value: float) -> str:
    text = f"{value:.2f}".rstrip("0").rstrip(".")
    return text if text else "0"


def pt(p) -> str:
    return f"{fmt(p[0])},{fmt(p[1])}"


def poly_path(points, tf: Transform) -> str:
    return "M" + " L".join(pt(tf(p)) for p in points) + " Z"


def line_path(segments, tf: Transform) -> str:
    return " ".join(f"M{pt(tf(a))} L{pt(tf(b))}" for a, b in segments)


def book_path(tf: Transform, extend_bottom: bool = False) -> str:
    """贴底出血的摊开书：浅笑形弧顶边（两侧高、书脊柔和折线谷底）+ 画布底边。

    extend_bottom=True 时底边直接钉在画布底边、不随 tf 平移（桌面背景层书页
    上提时仍出血到底；方块图标传 False，底边随画面变换走）。
    """
    left = (0.0, BOOK_OUTER_Y)
    ctrl_l1 = (BOOK_CTRL_OUTER_X, BOOK_OUTER_Y)
    ctrl_l2 = (BOOK_CTRL_SPINE_X, BOOK_CTRL_SPINE_Y)
    spine = (CENTER, BOOK_SPINE_Y)
    ctrl_r1 = (CANVAS - BOOK_CTRL_SPINE_X, BOOK_CTRL_SPINE_Y)
    ctrl_r2 = (CANVAS - BOOK_CTRL_OUTER_X, BOOK_OUTER_Y)
    right = (CANVAS, BOOK_OUTER_Y)
    bottom_r = (CANVAS, CANVAS) if extend_bottom else tf((CANVAS, CANVAS))
    bottom_l = (0.0, CANVAS) if extend_bottom else tf((0.0, CANVAS))
    return (
        f"M{pt(tf(left))} "
        f"C{pt(tf(ctrl_l1))} {pt(tf(ctrl_l2))} {pt(tf(spine))} "
        f"C{pt(tf(ctrl_r1))} {pt(tf(ctrl_r2))} {pt(tf(right))} "
        f"L{pt(bottom_r)} L{pt(bottom_l)} Z"
    )


def assert_path_bbox(data: str, expected, label: str) -> None:
    """断言路径全部点（含曲线控制点）的包围盒落在期望矩形内。

    只支持生成器实际产出的绝对命令 M/H/V/C/Z。控制点包围盒是曲线
    包围盒的上界（凸包性质），全点检查因此保守且充分——角点变量用错
    那次 bug 里圆弧终点跑到 y=192（远超底边 58），生成期就该在这里拦下，
    而不是等上真机才看到一块畸形白斑。容差取 fmt() 的两位小数舍入量级。
    """
    left, top, right, bottom = expected
    arity = {"M": 2, "H": 1, "V": 1, "C": 6, "Z": 0}
    points: list[tuple[float, float]] = []
    cur_x = cur_y = 0.0
    cmd = ""
    nums: list[float] = []

    def flush() -> None:
        nonlocal cur_x, cur_y
        if cmd == "M":
            cur_x, cur_y = nums[0], nums[1]
            points.append((cur_x, cur_y))
        elif cmd == "H":
            cur_x = nums[0]
            points.append((cur_x, cur_y))
        elif cmd == "V":
            cur_y = nums[0]
            points.append((cur_x, cur_y))
        elif cmd == "C":
            for i in (0, 2, 4):
                points.append((nums[i], nums[i + 1]))
            cur_x, cur_y = nums[4], nums[5]

    for tok in re.findall(r"[MHVCZ]|-?\d+(?:\.\d+)?", data):
        if tok.isalpha():
            if nums:
                flush()
                nums = []
            cmd = tok
        else:
            nums.append(float(tok))
            if len(nums) == arity[cmd]:
                flush()
                nums = []
    if nums:
        flush()

    xs = [p[0] for p in points]
    ys = [p[1] for p in points]
    eps = 0.05
    if min(xs) < left - eps or max(xs) > right + eps or min(ys) < top - eps or max(ys) > bottom + eps:
        raise SystemExit(
            f"{label} 路径包围盒 ({min(xs):.2f},{min(ys):.2f})-({max(xs):.2f},{max(ys):.2f}) "
            f"超出期望矩形 ({left:.2f},{top:.2f})-({right:.2f},{bottom:.2f})：{data}"
        )


def rounded_rect_path(left, top, right, bottom, radius, tf: Transform) -> str:
    """圆角矩形路径。圆角用三次贝塞尔近似（kappa=0.5523），不用 A 圆弧：
    圆弧指令在平台 VectorDrawable 上更容易写错且难以自检，贝塞尔可做包围盒断言。"""
    tl, tr = tf((left, top)), tf((right, top))
    br, bl = tf((right, bottom)), tf((left, bottom))
    r = radius * tf.scale
    k = r * 0.5523
    data = (
        f"M{fmt(tl[0] + r)},{fmt(tl[1])} "
        f"H{fmt(tr[0] - r)} "
        f"C{fmt(tr[0] - r + k)},{fmt(tr[1])} {fmt(tr[0])},{fmt(tr[1] + r - k)} {fmt(tr[0])},{fmt(tr[1] + r)} "
        f"V{fmt(br[1] - r)} "
        f"C{fmt(br[0])},{fmt(br[1] - r + k)} {fmt(br[0] - r + k)},{fmt(br[1])} {fmt(br[0] - r)},{fmt(br[1])} "
        f"H{fmt(bl[0] + r)} "
        f"C{fmt(bl[0] + r - k)},{fmt(bl[1])} {fmt(bl[0])},{fmt(bl[1] - r + k)} {fmt(bl[0])},{fmt(bl[1] - r)} "
        f"V{fmt(tl[1] + r)} "
        f"C{fmt(tl[0])},{fmt(tl[1] + r - k)} {fmt(tl[0] + r - k)},{fmt(tl[1])} {fmt(tl[0] + r)},{fmt(tl[1])} Z"
    )
    assert_path_bbox(data, (tl[0], tl[1], br[0], br[1]), "rounded_rect")
    return data


def argb(rgb, alpha: float = 1.0) -> str:
    return "#" + f"{int(round(alpha * 255)):02X}" + "".join(f"{c:02X}" for c in rgb)


VECTOR_HEADER = (
    '<?xml version="1.0" encoding="utf-8"?>\n'
    '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
    '    xmlns:aapt="http://schemas.android.com/aapt"\n'
    '    android:width="{size}dp"\n'
    '    android:height="{size}dp"\n'
    '    android:viewportWidth="{size}"\n'
    '    android:viewportHeight="{size}">\n'
)


def vertical_gradient_block(top_rgb, bottom_rgb, size: float, start_y: float = 0.0) -> str:
    return (
        '        <aapt:attr name="android:fillColor">\n'
        "            <gradient\n"
        '                android:type="linear"\n'
        '                android:startX="0"\n'
        f'                android:startY="{fmt(start_y)}"\n'
        f'                android:endX="0"\n'
        f'                android:endY="{fmt(start_y + size)}"\n'
        f'                android:startColor="{argb(top_rgb)}"\n'
        f'                android:endColor="{argb(bottom_rgb)}" />\n'
        "        </aapt:attr>\n"
    )


def fill_path(path_data: str, color) -> str:
    return (
        "    <path\n"
        f'        android:fillColor="{argb(color)}"\n'
        f'        android:pathData="{path_data}" />\n'
    )


def stroke_path(path_data: str, color, width: float) -> str:
    return (
        "    <path\n"
        '        android:fillColor="#00000000"\n'
        f'        android:strokeColor="{argb(color)}"\n'
        f'        android:strokeWidth="{fmt(width)}"\n'
        '        android:strokeLineCap="round"\n'
        '        android:strokeLineJoin="round"\n'
        f'        android:pathData="{path_data}" />\n'
    )


def background_layers(tf: Transform, book_extend_bottom: bool = False) -> str:
    size = CANVAS * tf.scale
    return (
        f'    <path android:pathData="M0,0 H{fmt(size)} V{fmt(size)} H0 Z">\n'
        + vertical_gradient_block(BG_TOP, BG_BOTTOM, size)
        + "    </path>\n"
        + fill_path(book_path(tf, book_extend_bottom), WHITE)
    )


def bubble_layers(tf: Transform) -> str:
    parts = [
        fill_path(
            rounded_rect_path(
                BUBBLE_LEFT, BUBBLE_TOP + BUBBLE_SHADOW_OFFSET,
                BUBBLE_RIGHT, BUBBLE_BOTTOM + BUBBLE_SHADOW_OFFSET,
                BUBBLE_RADIUS, tf,
            ),
            BUBBLE_SHADOW,
        ),
        fill_path(
            rounded_rect_path(
                BUBBLE_LEFT, BUBBLE_TOP, BUBBLE_RIGHT, BUBBLE_BOTTOM, BUBBLE_RADIUS, tf
            ),
            WHITE,
        ),
        fill_path(poly_path(BUBBLE_TAIL, tf), WHITE),
    ]
    return "".join(parts)


def glyph_layers(tf: Transform) -> str:
    return "".join(
        stroke_path(line_path(segs, tf), GLYPH, STROKE * tf.scale)
        for segs in (WEN, LETTER_A)
    )


def build_background_xml() -> str:
    return (
        VECTOR_HEADER.format(size=fmt(CANVAS))
        + "    <!-- 背景层：品牌蓝竖向渐变 + 贴底出血的白色摊开书（书页上提适配蒙版可见区） -->\n"
        + background_layers(LAUNCHER_BG, book_extend_bottom=True)
        + "</vector>\n"
    )


def build_foreground_xml() -> str:
    return (
        VECTOR_HEADER.format(size=fmt(CANVAS))
        + "    <!-- 前景层：白色对话气泡 + 加粗的「文」「A」（缩进安全圆适配蒙版）；必须是 108dp vector，禁止用 inset 包壳 -->\n"
        + bubble_layers(LAUNCHER_FG)
        + glyph_layers(LAUNCHER_FG)
        + "</vector>\n"
    )


def build_monochrome_xml() -> str:
    return (
        VECTOR_HEADER.format(size=fmt(CANVAS))
        + "    <!-- Android 13+ 主题图标：系统按壁纸取色整体着色，只给书与气泡的剪影 -->\n"
        + fill_path(book_path(LAUNCHER_BG, extend_bottom=True), WHITE)
        + fill_path(
            rounded_rect_path(
                BUBBLE_LEFT, BUBBLE_TOP, BUBBLE_RIGHT, BUBBLE_BOTTOM, BUBBLE_RADIUS, LAUNCHER_FG
            ),
            WHITE,
        )
        + fill_path(poly_path(BUBBLE_TAIL, LAUNCHER_FG), WHITE)
        + "</vector>\n"
    )


def _square_icon_xml(tf: Transform, left: float, top: float, size: float, comment: str) -> str:
    """自包含方块图标：圆角矩形渐变底 + 书 + 气泡 + 字形，画面 bounds 为 (left, top, size)。"""
    corner = size * SPLASH_CORNER
    r = fmt(corner)
    right = left + size
    bottom = top + size
    far_x = fmt(right - corner)
    far_y = fmt(bottom - corner)
    rounded = (
        f"M{fmt(left + corner)},{fmt(top)} H{far_x} A{r},{r} 0 0 1 {fmt(right)},{fmt(top + corner)} V{far_y} "
        f"A{r},{r} 0 0 1 {far_x},{fmt(bottom)} H{fmt(left + corner)} A{r},{r} 0 0 1 {fmt(left)},{far_y} V{fmt(top + corner)} "
        f"A{r},{r} 0 0 1 {fmt(left + corner)},{fmt(top)} Z"
    )
    header = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    xmlns:aapt="http://schemas.android.com/aapt"\n'
        f'    android:width="{fmt(SPLASH_ICON_DP)}dp"\n'
        f'    android:height="{fmt(SPLASH_ICON_DP)}dp"\n'
        f'    android:viewportWidth="{fmt(SPLASH_CANVAS)}"\n'
        f'    android:viewportHeight="{fmt(SPLASH_CANVAS)}">\n'
    )
    return (
        header
        + comment
        + f'    <path android:pathData="{rounded}">\n'
        + vertical_gradient_block(BG_TOP, BG_BOTTOM, size, start_y=top)
        + "    </path>\n"
        + fill_path(book_path(tf), WHITE)
        + bubble_layers(tf)
        + glyph_layers(tf)
        + "</vector>\n"
    )


def build_splash_icon_xml() -> str:
    """系统启动页用：画面预缩居中，平台居中裁剪后正好呈现完整全图。"""
    return _square_icon_xml(
        SPLASH, SPLASH_OFFSET, SPLASH_OFFSET, SPLASH_ART,
        "    <!-- 系统启动页：画面预缩居中，平台居中裁剪后正好呈现全图 -->\n",
    )


def build_brand_icon_xml() -> str:
    """品牌页用：全图铺满视口，Overlay 按 192dp 全图渲染，与启动页呈现一致。"""
    return _square_icon_xml(
        FULL, 0.0, 0.0, SPLASH_CANVAS,
        "    <!-- 品牌页：与启动页同源的全图方块图标 -->\n",
    )


def build_brand_mark_xml() -> str:
    """App 内单色书本标：24dp 视口里的「海鸥翼」摊开书（设置页身份卡 30dp 使用）。"""
    return (
        VECTOR_HEADER.format(size="24")
        + "    <!-- App 内单色书本标（设置页身份卡 30dp 使用） -->\n"
        + fill_path(
            "M1,7.5 Q6.5,3.2 11,7.5 L12,10 L13,7.5 Q17.5,3.2 23,7.5 "
            "V18.5 Q17.5,14.2 13,18.5 L12,21 L11,18.5 Q6.5,14.2 1,18.5 Z",
            WHITE,
        )
        + "</vector>\n"
    )


def build_adaptive_xml() -> str:
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@drawable/ic_launcher_background" />\n'
        '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
        '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
        "</adaptive-icon>\n"
    )


# ── 位图渲染 ────────────────────────────────────────────────────────────────
def vertical_gradient(size: int, top, bottom) -> Image.Image:
    strip = Image.new("RGB", (1, size))
    pixels = strip.load()
    for y in range(size):
        t = y / max(1, size - 1)
        pixels[0, y] = tuple(int(round(top[i] + (bottom[i] - top[i]) * t)) for i in range(3))
    return strip.resize((size, size), Image.NEAREST)


def flatten_book() -> list[tuple[float, float]]:
    """把书的顶边曲线采样成折线（PNG 渲染用，与 book_path 同源同曲线）。"""
    steps = 24
    left = (0.0, BOOK_OUTER_Y)
    ctrl_l1 = (BOOK_CTRL_OUTER_X, BOOK_OUTER_Y)
    ctrl_l2 = (BOOK_CTRL_SPINE_X, BOOK_CTRL_SPINE_Y)
    spine = (CENTER, BOOK_SPINE_Y)
    ctrl_r1 = (CANVAS - BOOK_CTRL_SPINE_X, BOOK_CTRL_SPINE_Y)
    ctrl_r2 = (CANVAS - BOOK_CTRL_OUTER_X, BOOK_OUTER_Y)
    right = (CANVAS, BOOK_OUTER_Y)

    def cubic(p0, p1, p2, p3):
        out = []
        for i in range(1, steps + 1):
            t = i / steps
            u = 1 - t
            out.append((
                u ** 3 * p0[0] + 3 * u ** 2 * t * p1[0] + 3 * u * t ** 2 * p2[0] + t ** 3 * p3[0],
                u ** 3 * p0[1] + 3 * u ** 2 * t * p1[1] + 3 * u * t ** 2 * p2[1] + t ** 3 * p3[1],
            ))
        return out

    pts = [left]
    pts += cubic(left, ctrl_l1, ctrl_l2, spine)
    pts += cubic(spine, ctrl_r1, ctrl_r2, right)
    pts += [(CANVAS, CANVAS), (0.0, CANVAS)]
    return pts


def draw_capsule(draw: ImageDraw.ImageDraw, p1, p2, width: float, fill) -> None:
    draw.line([p1, p2], fill=fill, width=int(round(width)))
    r = width / 2
    for x, y in (p1, p2):
        draw.ellipse([x - r, y - r, x + r, y + r], fill=fill)


def render_icon(size: int, shape: str, crop_to_visible: bool = False) -> Image.Image:
    """按 108dp 空间的几何渲染一张位图。shape: square / rounded / circle。

    crop_to_visible=True 时只画中心 72dp（桌面蒙版实际可见的范围），用于预览。
    """
    big = size * SUPERSAMPLE
    span = 72.0 if crop_to_visible else CANVAS
    scale = big / span
    origin = (CANVAS - span) / 2 if crop_to_visible else 0.0

    def tf(p):
        return ((p[0] - origin) * scale, (p[1] - origin) * scale)

    canvas = vertical_gradient(big, BG_TOP, BG_BOTTOM).convert("RGBA")
    layer = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)

    # 与桌面矢量图层同构图：书页上提（底边不跟随平移）、气泡缩进安全圆
    book_pts = flatten_book()
    book_pts = [LAUNCHER_BG(p) for p in book_pts[:-2]] + book_pts[-2:]
    draw.polygon([tf(p) for p in book_pts], fill=WHITE + (255,))

    def ltf(p):
        return LAUNCHER_FG(p)

    shadow_box = [
        tf(ltf((BUBBLE_LEFT, BUBBLE_TOP + BUBBLE_SHADOW_OFFSET))),
        tf(ltf((BUBBLE_RIGHT, BUBBLE_BOTTOM + BUBBLE_SHADOW_OFFSET))),
    ]
    draw.rounded_rectangle(
        [shadow_box[0][0], shadow_box[0][1], shadow_box[1][0], shadow_box[1][1]],
        radius=BUBBLE_RADIUS * LAUNCHER_FG_SCALE * scale,
        fill=BUBBLE_SHADOW + (int(BUBBLE_SHADOW_ALPHA * 255),),
    )
    bubble_box = [tf(ltf((BUBBLE_LEFT, BUBBLE_TOP))), tf(ltf((BUBBLE_RIGHT, BUBBLE_BOTTOM)))]
    draw.rounded_rectangle(
        [bubble_box[0][0], bubble_box[0][1], bubble_box[1][0], bubble_box[1][1]],
        radius=BUBBLE_RADIUS * LAUNCHER_FG_SCALE * scale,
        fill=WHITE + (255,),
    )
    draw.polygon([tf(ltf(p)) for p in BUBBLE_TAIL], fill=WHITE + (255,))

    for segs in (WEN, LETTER_A):
        for a, b in segs:
            draw_capsule(draw, tf(ltf(a)), tf(ltf(b)), STROKE * LAUNCHER_FG_SCALE * scale, GLYPH + (255,))

    composed = Image.alpha_composite(canvas, layer).convert("RGB")
    icon = composed.resize((size, size), Image.LANCZOS)

    if shape == "square":
        return icon.convert("RGBA")

    mask = Image.new("L", (big, big), 0)
    mask_draw = ImageDraw.Draw(mask)
    if shape == "rounded":
        mask_draw.rounded_rectangle(
            [0, 0, big - 1, big - 1], radius=big * SPLASH_CORNER, fill=255
        )
    else:
        mask_draw.ellipse([0, 0, big - 1, big - 1], fill=255)
    icon = icon.convert("RGBA")
    icon.putalpha(mask.resize((size, size), Image.LANCZOS))
    return icon


# ── 写出与校验 ──────────────────────────────────────────────────────────────
def write(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    print(f"  写入 {path.relative_to(ROOT)}")


def verify_written() -> None:
    """写盘后回读，守住「前景层是 108dp vector、没有 inset」这条回归线。"""
    fg = (RES / "drawable" / "ic_launcher_foreground.xml").read_text(encoding="utf-8")
    if "<inset" in fg:
        raise SystemExit("ic_launcher_foreground.xml 出现了 inset 元素：前景层必须是无包装的 108dp vector")
    if 'android:width="108dp"' not in fg or 'android:viewportWidth="108"' not in fg:
        raise SystemExit("ic_launcher_foreground.xml 不是 108dp 画布")

    splash = (RES / "drawable" / "ic_splash_icon.xml").read_text(encoding="utf-8")
    if 'android:width="192dp"' not in splash:
        raise SystemExit("ic_splash_icon.xml 固有尺寸不是 192dp（应与品牌页可见窗口一致）")

    for density, size in MIPMAP_SIZES.items():
        for name in ("ic_launcher.png", "ic_launcher_round.png"):
            path = RES / f"mipmap-{density}" / name
            with Image.open(path) as img:
                if img.size != (size, size):
                    raise SystemExit(f"{path.name}@{density} 尺寸 {img.size} ≠ {size}×{size}")
                colors = img.convert("RGB").getcolors(maxcolors=1 << 20)
                if colors is None or len(colors) < 50:
                    raise SystemExit(f"{path.name}@{density} 近似纯色，疑似占位图")


def render_preview(out_dir: Path) -> None:
    """渲染桌面实际观感预览（圆形 / 超椭圆蒙版只取中心 72dp）到系统临时目录。"""
    out_dir.mkdir(parents=True, exist_ok=True)
    for name, shape in (("launcher-circle", "circle"), ("launcher-squircle", "rounded")):
        render_icon(256, shape, crop_to_visible=True).save(out_dir / f"{name}.png")
    render_icon(256, "rounded").save(out_dir / "square-rounded.png")
    render_icon(256, "circle").save(out_dir / "round.png")
    for path in sorted(out_dir.glob("*.png")):
        print(f"  预览 {path}")


def main() -> int:
    check_only = "--check" in sys.argv
    worst = assert_safe_zone()
    print(f"安全区校验通过：前景最远墨迹距中心 {worst:.2f}dp ≤ {SAFE_RADIUS}dp")

    if check_only:
        print("--check：仅校验几何，未写文件")
        return 0

    if "--preview" in sys.argv:
        render_preview(Path(tempfile.gettempdir()) / "vibereading-icon-preview")
        return 0

    print("生成矢量资源：")
    write(RES / "drawable" / "ic_launcher_background.xml", build_background_xml())
    write(RES / "drawable" / "ic_launcher_foreground.xml", build_foreground_xml())
    write(RES / "drawable" / "ic_launcher_monochrome.xml", build_monochrome_xml())
    write(RES / "drawable" / "ic_splash_icon.xml", build_splash_icon_xml())
    write(RES / "drawable" / "ic_brand_icon.xml", build_brand_icon_xml())
    write(RES / "drawable" / "ic_brand_mark.xml", build_brand_mark_xml())
    write(RES / "mipmap-anydpi-v26" / "ic_launcher.xml", build_adaptive_xml())
    write(RES / "mipmap-anydpi-v26" / "ic_launcher_round.xml", build_adaptive_xml())

    print("生成位图资源：")
    for density, size in MIPMAP_SIZES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        render_icon(size, "rounded").save(folder / "ic_launcher.png")
        render_icon(size, "circle").save(folder / "ic_launcher_round.png")
        print(f"  写入 mipmap-{density}/ic_launcher.png、ic_launcher_round.png（{size}×{size}）")

    verify_written()
    print("回读校验通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())
