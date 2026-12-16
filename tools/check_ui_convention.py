#!/usr/bin/env python3
"""
检查 App 侧 UI 约定（AGENTS.md「UI 设计系统 / 方案 A」）。

只做高信号的结构性守卫，不替代视觉验收（真机/模拟器截图）：
1. App 侧 UI 禁止直接写 `Color(0x...)`（书籍封面插画色板与主题定义除外）；
2. 禁止 `TopAppBar`（一级页用 `AppPageTitle`，二级页用 `DetailPageHeader`）；
3. `SettingsDetailScaffold` 调用不得传入 `subtitle`（二级页不挂说明小字）；
4. `ModalBottomSheet` 只允许出现在阅读器与 `AppDesign.kt`（App 侧统一走 `AppBottomSheet`）。

某一行确属例外时在行尾写 `// ui-check: ignore 原因`，必须说明理由。
用法：python tools/check_ui_convention.py [--dir app/src/main/java]
发现违规则返回 1，干净返回 0。
"""
from __future__ import annotations

import argparse
from pathlib import Path
import re
import sys

SUPPRESSION = re.compile(r"//\s*ui-check:\s*ignore[ \t]+\S[^\r\n]*$")
HEX_COLOR = re.compile(r"Color\s*\(\s*0x[0-9A-Fa-f]+")
TOP_APP_BAR = re.compile(r"\bTopAppBar\s*\(")
MODAL_SHEET = re.compile(r"\bModalBottomSheet\s*\(")
DETAIL_SCOPE_CALL = re.compile(r"\bSettingsDetailScaffold\s*\(")


def _ignored(text: str, line_no: int) -> bool:
    lines = text.splitlines()
    return 0 < line_no <= len(lines) and bool(SUPPRESSION.search(lines[line_no - 1]))


def _line_of(text: str, index: int) -> int:
    return text.count("\n", 0, index) + 1


def _rel(path: Path, root: Path) -> str:
    try:
        return path.relative_to(root).as_posix()
    except ValueError:
        return path.as_posix()


def allowed_hex_color(rel: str) -> bool:
    return rel.startswith("com/vibereading/app/ui/theme/") or rel.endswith(
        "ui/bookshelf/BookCover.kt"
    )


def allowed_modal_sheet(rel: str) -> bool:
    return rel.startswith("com/vibereading/app/ui/reader/") or rel.endswith(
        "ui/components/AppDesign.kt"
    )


def _detail_scope_has_subtitle(text: str, open_paren: int) -> bool:
    depth = 0
    for i in range(open_paren, len(text)):
        ch = text[i]
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return re.search(r"\bsubtitle\s*=", text[open_paren:i]) is not None
    return False


def check_file(path: Path, root: Path) -> list[tuple[int, str]]:
    text = path.read_text(encoding="utf-8", errors="replace")
    rel = _rel(path, root)
    findings: list[tuple[int, str]] = []

    if not allowed_hex_color(rel):
        for m in HEX_COLOR.finditer(text):
            line = _line_of(text, m.start())
            if not _ignored(text, line):
                findings.append((line, "禁止在 App 侧 UI 直接写 Color(0x...)；请用主题 colorScheme token"))

    for m in TOP_APP_BAR.finditer(text):
        line = _line_of(text, m.start())
        if not _ignored(text, line):
            findings.append((line, "App 侧禁止 TopAppBar；一级页用 AppPageTitle，二级页用 DetailPageHeader"))

    if not allowed_modal_sheet(rel):
        for m in MODAL_SHEET.finditer(text):
            line = _line_of(text, m.start())
            if not _ignored(text, line):
                findings.append((line, "App 侧底部弹层必须使用 AppBottomSheet（白底 24dp 圆角）"))

    for m in DETAIL_SCOPE_CALL.finditer(text):
        before = text[max(0, m.start() - 12):m.start()]
        if re.search(r"\bfun\s+$", before):
            continue
        open_paren = text.find("(", m.start(), m.end())
        if open_paren >= 0 and _detail_scope_has_subtitle(text, open_paren):
            line = _line_of(text, m.start())
            if not _ignored(text, line):
                findings.append((line, "SettingsDetailScaffold 不再接受副标题；二级页标题下不挂说明小字"))

    return findings


def scan(root: Path) -> list[tuple[str, int, str]]:
    ui_root = root / "com" / "vibereading" / "app" / "ui"
    results: list[tuple[str, int, str]] = []
    if not ui_root.is_dir():
        return results
    for path in sorted(ui_root.rglob("*.kt")):
        for line, message in check_file(path, root):
            results.append((_rel(path, root), line, message))
    return results


def _root_from_arg(arg: str) -> Path:
    p = Path(arg)
    # 接受两种用法：app/src/main/java 或 app/src/main/java/com
    if (p / "com" / "vibereading" / "app" / "ui").is_dir():
        return p
    if p.name == "com" and (p / "vibereading" / "app" / "ui").is_dir():
        return p.parent
    return p


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dir", default="app/src/main/java", help="Java/Kotlin 源码根目录")
    args = parser.parse_args(argv)
    root = _root_from_arg(args.dir)
    findings = scan(root)
    if not findings:
        print("干净：未发现 App 侧 UI 约定违例。")
        return 0
    for rel, line, message in findings:
        print(f"{rel}:{line}: {message}")
    return 1


if __name__ == "__main__":
    sys.exit(main())
