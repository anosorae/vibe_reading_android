#!/usr/bin/env python3
"""
检查 App 侧 UI 约定（app/src/main/java/com/vibereading/app/ui/AGENTS.md「UI 设计系统 / 方案 A」）。

只做高信号的结构性守卫，不替代视觉验收（真机/模拟器截图）：
1. App 侧 UI 禁止直接写 `Color(0x...)`（书籍封面插画色板与主题定义除外）；
2. 禁止 `TopAppBar` 及其变体（`CenterAlignedTopAppBar`/`MediumTopAppBar`/`LargeTopAppBar`）；
   一级页用 `AppPageTitle`，二级页用 `DetailPageHeader`；
3. `SettingsDetailScaffold` / `DetailPageHeader` 调用不得传入 `subtitle`（二级页不挂说明小字）；
4. `ModalBottomSheet` 只允许出现在阅读器与 `AppDesign.kt`（App 侧统一走 `AppBottomSheet`）；
5. App 侧（`ui/reader/` 除外）禁止 `OutlinedButton(`；
6. 原始 `DropdownMenu(` 只允许出现在 `AppContextMenu.kt` 的 `AppDropdownMenu` 定义内
   （以及 `ui/reader/` 的阅读器独立皮肤）；
7. `isSystemInDarkTheme()` 只允许用于 `ui/theme/Theme.kt` 解析全局主题，其余位置必须用
   `LocalIsDarkTheme`。

匹配前先做源码清洗：注释（`//`、`/* */`，Kotlin 支持嵌套块注释）与字符串/字符字面量
（含三引号原始字符串与 `${...}` 模板）都替换为空格，并保持原文长度与换行，避免 KDoc
或字符串里的示例代码误报、同时保留准确行号。行尾 suppression 注释在清洗前的行注释
视图中单独识别。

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
TOP_APP_BAR = re.compile(
    r"\b(?:CenterAlignedTopAppBar|MediumTopAppBar|LargeTopAppBar|TopAppBar)\s*\("
)
MODAL_SHEET = re.compile(r"\bModalBottomSheet\s*\(")
DETAIL_SCOPE_CALL = re.compile(r"\bSettingsDetailScaffold\s*\(")
DETAIL_HEADER_CALL = re.compile(r"\bDetailPageHeader\s*\(")
OUTLINED_BUTTON = re.compile(r"\bOutlinedButton\s*\(")
RAW_DROPDOWN_MENU = re.compile(r"(?<![A-Za-z0-9_])DropdownMenu\s*\(")
SYSTEM_DARK_THEME = re.compile(r"\bisSystemInDarkTheme\s*\(")
FUN_PREFIX = re.compile(r"\bfun\s+$")


def _line_of(text: str, index: int) -> int:
    return text.count("\n", 0, index) + 1


def _rel(path: Path, root: Path) -> str:
    try:
        return path.relative_to(root).as_posix()
    except ValueError:
        return path.as_posix()


def _blank_into(target: list[str], source: str, start: int, end: int) -> None:
    for i in range(start, end):
        if source[i] not in "\r\n":
            target[i] = " "


def sanitize_source(source: str) -> tuple[str, str]:
    """返回 (清洗后的代码, 仅保留行注释的视图)，两者与原文等长且换行位置一致。

    - code：注释、字符串/字符字面量（含三引号与 `${...}` 模板）全部替换为空格；
    - comments：仅保留 `//` 行注释，其余替换为空格，供行尾 suppression 判定使用
      （这样字符串里出现的 `// ui-check: ignore` 不会误当注释）。
    """
    n = len(source)
    code = list(source)
    comments = ["\n" if ch == "\n" else "\r" if ch == "\r" else " " for ch in source]

    def skip_line_comment(i: int) -> int:
        j = source.find("\n", i)
        return n if j < 0 else j

    def skip_block_comment(i: int) -> int:
        depth = 0
        j = i
        while j < n:
            if source.startswith("/*", j):
                depth += 1
                j += 2
            elif source.startswith("*/", j):
                depth -= 1
                j += 2
                if depth == 0:
                    return j
            else:
                j += 1
        return n

    def skip_template_expr(i: int) -> int:
        depth = 1
        j = i
        while j < n:
            if source.startswith("//", j):
                j = skip_line_comment(j)
            elif source.startswith("/*", j):
                j = skip_block_comment(j)
            elif source.startswith('"""', j):
                j = skip_raw_string(j)
            elif source[j] == '"':
                j = skip_quoted(j, '"')
            elif source[j] == "'":
                j = skip_quoted(j, "'")
            elif source[j] == "{":
                depth += 1
                j += 1
            elif source[j] == "}":
                depth -= 1
                j += 1
                if depth == 0:
                    return j
            else:
                j += 1
        return n

    def skip_raw_string(i: int) -> int:
        j = i + 3
        while j < n:
            if source.startswith("${", j):
                j = skip_template_expr(j + 2)
            elif source.startswith('"""', j):
                # 连续 3 个以上引号作为结束（允许原始字符串以引号结尾）
                while j < n and source[j] == '"':
                    j += 1
                return j
            else:
                j += 1
        return n

    def skip_quoted(i: int, quote: str) -> int:
        j = i + 1
        while j < n:
            ch = source[j]
            if ch == "\\":
                j += 2
            elif ch == quote:
                return j + 1
            elif quote == '"' and source.startswith("${", j):
                j = skip_template_expr(j + 2)
            elif ch == "\n":
                # 非法未闭合字符串：在换行处止损，避免吞掉后续整份源码
                return j
            else:
                j += 1
        return min(j, n)

    i = 0
    while i < n:
        if source.startswith("//", i):
            j = skip_line_comment(i)
            _blank_into(code, source, i, j)
            for k in range(i, j):
                if source[k] not in "\r\n":
                    comments[k] = source[k]
            i = j
        elif source.startswith("/*", i):
            j = skip_block_comment(i)
            _blank_into(code, source, i, j)
            i = j
        elif source.startswith('"""', i):
            j = skip_raw_string(i)
            _blank_into(code, source, i, j)
            i = j
        elif source[i] == '"':
            j = skip_quoted(i, '"')
            _blank_into(code, source, i, j)
            i = j
        elif source[i] == "'":
            j = skip_quoted(i, "'")
            _blank_into(code, source, i, j)
            i = j
        else:
            i += 1
    return "".join(code), "".join(comments)


def _ignored(comments: str, line_no: int) -> bool:
    lines = comments.splitlines()
    return 0 < line_no <= len(lines) and bool(SUPPRESSION.search(lines[line_no - 1]))


def allowed_hex_color(rel: str) -> bool:
    return rel.startswith("com/vibereading/app/ui/theme/") or rel.endswith(
        "ui/bookshelf/BookCover.kt"
    )


def allowed_modal_sheet(rel: str) -> bool:
    return rel.startswith("com/vibereading/app/ui/reader/") or rel.endswith(
        "ui/components/AppDesign.kt"
    )


def allowed_outlined_button(rel: str) -> bool:
    return rel.startswith("com/vibereading/app/ui/reader/")


def _call_has_named_arg(code: str, open_paren: int, name: str) -> bool:
    """检查调用括号内顶层实参是否有 `name = ...`（忽略嵌套括号/花括号与尾随 lambda）。"""
    paren = brace = bracket = 0
    start = open_paren + 1
    segments: list[str] = []
    i = start
    closed = False
    while i < len(code):
        ch = code[i]
        if ch == "(":
            paren += 1
        elif ch == ")":
            if paren == 0 and brace == 0 and bracket == 0:
                segments.append(code[start:i])
                closed = True
                break
            paren -= 1
        elif ch == "{":
            brace += 1
        elif ch == "}":
            if brace > 0:
                brace -= 1
        elif ch == "[":
            bracket += 1
        elif ch == "]":
            if bracket > 0:
                bracket -= 1
        elif ch == "," and paren == 0 and brace == 0 and bracket == 0:
            segments.append(code[start:i])
            start = i + 1
        i += 1
    if not closed:
        return False
    pattern = re.compile(rf"^\s*{re.escape(name)}\s*=")
    return any(pattern.match(segment) for segment in segments)


def _call_has_subtitle(code: str, match: re.Match[str]) -> bool:
    before = code[max(0, match.start() - 16):match.start()]
    if FUN_PREFIX.search(before):
        return False
    open_paren = code.find("(", match.start(), match.end())
    return open_paren >= 0 and _call_has_named_arg(code, open_paren, "subtitle")


def _matching_brace(code: str, open_brace: int) -> int | None:
    depth = 0
    for i in range(open_brace, len(code)):
        if code[i] == "{":
            depth += 1
        elif code[i] == "}":
            depth -= 1
            if depth == 0:
                return i
    return None


def _app_dropdown_menu_body(code: str) -> tuple[int, int] | None:
    """`fun AppDropdownMenu(...) { ... }` 的函数体范围；仅该范围允许原始 DropdownMenu。"""
    m = re.search(r"\bfun\s+AppDropdownMenu\s*\(", code)
    if not m:
        return None
    open_paren = m.end() - 1
    depth = 0
    close_paren = None
    for i in range(open_paren, len(code)):
        if code[i] == "(":
            depth += 1
        elif code[i] == ")":
            depth -= 1
            if depth == 0:
                close_paren = i
                break
    if close_paren is None:
        return None
    j = close_paren + 1
    while j < len(code) and code[j].isspace():
        j += 1
    if j < len(code) and code[j] == "{":
        end = _matching_brace(code, j)
        if end is not None:
            return j, end
    return None


def allowed_raw_dropdown_menu(rel: str, code: str, index: int) -> bool:
    if rel.startswith("com/vibereading/app/ui/reader/"):
        return True
    if not rel.endswith("ui/components/AppContextMenu.kt"):
        return False
    body = _app_dropdown_menu_body(code)
    return body is not None and body[0] <= index <= body[1]


def check_file(path: Path, root: Path) -> list[tuple[int, str]]:
    original = path.read_text(encoding="utf-8", errors="replace")
    code, comments = sanitize_source(original)
    rel = _rel(path, root)
    findings: list[tuple[int, str]] = []

    def report(index: int, message: str) -> None:
        line = _line_of(code, index)
        if not _ignored(comments, line):
            findings.append((line, message))

    if not allowed_hex_color(rel):
        for m in HEX_COLOR.finditer(code):
            report(m.start(), "禁止在 App 侧 UI 直接写 Color(0x...)；请用主题 colorScheme token")

    for m in TOP_APP_BAR.finditer(code):
        report(
            m.start(),
            "App 侧禁止 TopAppBar 及变体；一级页用 AppPageTitle，二级页用 DetailPageHeader",
        )

    if not allowed_modal_sheet(rel):
        for m in MODAL_SHEET.finditer(code):
            report(m.start(), "App 侧底部弹层必须使用 AppBottomSheet（白底 24dp 圆角）")

    for m in DETAIL_SCOPE_CALL.finditer(code):
        if _call_has_subtitle(code, m):
            report(m.start(), "SettingsDetailScaffold 不再接受副标题；二级页标题下不挂说明小字")

    for m in DETAIL_HEADER_CALL.finditer(code):
        if _call_has_subtitle(code, m):
            report(m.start(), "DetailPageHeader 不再接受副标题；二级页标题下不挂说明小字")

    if not allowed_outlined_button(rel):
        for m in OUTLINED_BUTTON.finditer(code):
            report(m.start(), "App 侧禁止 OutlinedButton；请使用设计系统的按钮规范（AppAlertDialog 等）")

    for m in RAW_DROPDOWN_MENU.finditer(code):
        if not allowed_raw_dropdown_menu(rel, code, m.start()):
            report(m.start(), "App 侧禁止直接使用 DropdownMenu；请使用 AppDropdownMenu")

    if not rel.endswith("ui/theme/Theme.kt"):
        for m in SYSTEM_DARK_THEME.finditer(code):
            report(
                m.start(),
                "禁止直接调用 isSystemInDarkTheme()；请使用 LocalIsDarkTheme（仅 ui/theme/Theme.kt 解析全局主题时允许）",
            )

    return findings


def scan(root: Path) -> list[tuple[str, int, str]]:
    app_root = root / "com" / "vibereading" / "app"
    results: list[tuple[str, int, str]] = []
    if not app_root.is_dir():
        return results
    for path in sorted(app_root.rglob("*.kt")):
        for line, message in check_file(path, root):
            results.append((_rel(path, root), line, message))
    return results


def _root_from_arg(arg: str) -> Path:
    p = Path(arg)
    # 接受两种用法：app/src/main/java 或 app/src/main/java/com
    if (p / "com" / "vibereading" / "app").is_dir():
        return p
    if p.name == "com" and (p / "vibereading" / "app").is_dir():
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
