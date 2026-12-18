#!/usr/bin/env python3
"""
检查 catch / runCatching 错误路径的日志约定，以及散落的直接日志 / printStackTrace（AGENTS.md）。

启发式检查，不替代代码审查：catch 与 onFailure 应落日志或重新抛出；
单表达式 `runCatching { probe() }.getOrNull()` 的可空探测保留为合法用法，但含嵌套块/多语句
的复杂 runCatching 直接 `.getOrNull()` 且没有 onFailure/附近 AppLog/ignore 时仍视为吞异常。
同时禁止业务代码直接使用 `android.util.Log` / `Log.x(...)`（日志基础设施 `log/` 包除外）
与无参 `printStackTrace()`。
特殊的正常回退、日志设施自身失败或确需的例外，可在对应块/行写 `// log-check: ignore 原因`，
必须说明理由且只豁免对应作用域（块或行）。

用法：python tools/check_log_convention.py [--dir app/src/main/java]
有疑似点返回 1，干净返回 0。
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import sys


LOG_CALL = re.compile(
    r"\b(?:AppLog\s*\.\s*(?:put|putNotSave)|LogUtils\s*\.\s*(?:d|e|logDeviceInfo)|"
    r"logger\s*\.\s*(?:log|warning|severe|info)|"
    r"android\s*\.\s*util\s*\.\s*Log\s*\.\s*[vdiew]|"
    r"Log\s*\.\s*[vdiew])\s*\("
)
SUPPRESSION = re.compile(r"//\s*log-check:\s*ignore[ \t]+\S[^\r\n]*$")
DIRECT_ANDROID_LOG = re.compile(r"\bandroid\s*\.\s*util\s*\.\s*Log\b")
DIRECT_LOG_CALL = re.compile(r"(?<![A-Za-z0-9_])Log\s*\.\s*[vdiewtf]\s*\(")
PRINT_STACK_TRACE = re.compile(r"\.\s*printStackTrace\s*\(\s*\)")
LOG_INFRA_PREFIX = "com/vibereading/app/log/"


@dataclass(frozen=True)
class Finding:
    line: int
    kind: str
    snippet: tuple[str, ...]


def _blank(text: str) -> str:
    return "".join(char if char in "\r\n" else " " for char in text)


def _mask_non_code(code: str) -> tuple[str, list[tuple[int, int]]]:
    out = []
    comments = []
    index = 0
    while index < len(code):
        end = index
        if code.startswith('//', index):
            end = code.find('\n', index)
            if end < 0:
                end = len(code)
            comments.append((index, end))
        elif code.startswith('/*', index):
            end = index + 2
            depth = 1
            while end < len(code) and depth:
                if code.startswith('/*', end):
                    depth += 1
                    end += 2
                elif code.startswith('*/', end):
                    depth -= 1
                    end += 2
                else:
                    end += 1
        elif code.startswith('"""', index):
            close = code.find('"""', index + 3)
            end = len(code) if close < 0 else close + 3
        elif code[index] in ('"', "'"):
            quote = code[index]
            end = index + 1
            while end < len(code):
                if code[end] == '\\':
                    end += 2
                elif code[end] == quote:
                    end += 1
                    break
                else:
                    end += 1
            end = min(end, len(code))
        if end > index:
            out.append(_blank(code[index:end]))
            index = end
        else:
            out.append(code[index])
            index += 1
    return "".join(out), comments


def strip_strings_code(code: str) -> str:
    """屏蔽字符串、字符字面量与注释，同时保持原文坐标和换行。"""
    return _mask_non_code(code)[0]


def _skip_space(src: str, index: int) -> int:
    while index < len(src) and src[index].isspace():
        index += 1
    return index


def _closing(src: str, start: int) -> int | None:
    close = {'(': ')', '{': '}', '[': ']'}.get(src[start])
    if close is None:
        return None
    depth = 0
    for index in range(start, len(src)):
        if src[index] == src[start]:
            depth += 1
        elif src[index] == close:
            depth -= 1
            if depth == 0:
                return index
    return None


def _lambda_body(src: str, index: int) -> tuple[int, int] | None:
    index = _skip_space(src, index)
    if index < len(src) and src[index] == '(':
        close = _closing(src, index)
        if close is None:
            return None
        if not src[index + 1:close].strip():
            index = _skip_space(src, close + 1)
        else:
            body_start = _skip_space(src, index + 1)
            if body_start < close and src[body_start] == '{':
                body_end = _closing(src, body_start)
                if body_end is not None and body_end < close:
                    return body_start, body_end
            return None
    if index < len(src) and src[index] == '{':
        close = _closing(src, index)
        if close is not None:
            return index, close
    return None


def _catch_blocks(src: str):
    for match in re.finditer(r'\bcatch\s*\(', src):
        params_start = src.find('(', match.start(), match.end())
        params_end = _closing(src, params_start)
        if params_end is None:
            continue
        body = _lambda_body(src, params_end + 1)
        if body is not None:
            yield match.start(), body


def _call_end(src: str, args_start: int, body: tuple[int, int]) -> int:
    args_start = _skip_space(src, args_start)
    if src[args_start] == '(' and (close := _closing(src, args_start)) is not None:
        return close
    return body[1]


def _chain(src: str, end: int):
    index = end + 1
    while True:
        index = _skip_space(src, index)
        match = re.match(r'(?:\?\.)?\.?(?P<name>[A-Za-z_]\w*)', src[index:])
        if match is None or src[index:index + 1] not in ('.', '?'):
            return
        name = match.group('name')
        index += match.end()
        args_start = _skip_space(src, index)
        body = _lambda_body(src, args_start)
        if body is not None:
            yield name, body
            index = _call_end(src, args_start, body) + 1
        elif args_start < len(src) and src[args_start] == '(':
            args_end = _closing(src, args_start)
            if args_end is None:
                return
            yield name, None
            index = args_end + 1
        else:
            return


def _has_suppression(code: str, src: str, comments: list[tuple[int, int]], start: int, end: int) -> bool:
    for comment_start, comment_end in comments:
        if not start < comment_start < end or SUPPRESSION.fullmatch(code[comment_start:comment_end].rstrip()) is None:
            continue
        prefix = src[start + 1:comment_start]
        if prefix.count('{') == prefix.count('}'):
            return True
    return False


def _handled(src: str, start: int, end: int) -> bool:
    body = src[start + 1:end]
    excluded = [nested for _, nested in _catch_blocks(body)]
    for match in re.finditer(r'\brunCatching\b', body):
        nested = _lambda_body(body, match.end())
        if nested is not None:
            excluded.append(nested)
            excluded.extend(chain_body for _, chain_body in _chain(body, _call_end(body, match.end(), nested)) if chain_body is not None)
    visible = list(body)
    for nested_start, nested_end in excluded:
        visible[nested_start:nested_end + 1] = _blank(body[nested_start:nested_end + 1])
    visible = ''.join(visible)
    return LOG_CALL.search(visible) is not None or re.search(r'\bthrow\b', visible) is not None


def _complex_block(src: str, body: tuple[int, int]) -> bool:
    """runCatching 的 lambda 是否含嵌套块或多语句（而非单表达式探测）。"""
    inner = src[body[0] + 1:body[1]]
    return "{" in inner or "}" in inner or ";" in inner


def _nearby_log(src: str, start: int, end: int, lines_after: int = 3) -> bool:
    """同一链式语句结束后的几行内是否出现日志调用。"""
    limit = end
    for _ in range(lines_after):
        newline = src.find("\n", limit)
        if newline < 0:
            limit = len(src)
            break
        limit = newline + 1
    return LOG_CALL.search(src[start:limit]) is not None


def _line_suppressed(code: str, comments: list[tuple[int, int]], index: int) -> bool:
    """同一行是否有带理由的 `// log-check: ignore 原因` 行注释。"""
    line = code.count('\n', 0, index) + 1
    for start, end in comments:
        if code.count('\n', 0, start) + 1 != line:
            continue
        if SUPPRESSION.fullmatch(code[start:end].rstrip()):
            return True
    return False


def inspect_code(code: str, rel_path: str = "") -> list[Finding]:
    src, comments = _mask_non_code(code)
    findings = []

    def handled(body: tuple[int, int]) -> bool:
        return _handled(src, *body) or _has_suppression(code, src, comments, *body)

    def report(call: int, kind: str, body: tuple[int, int]):
        start, end = body
        snippet = tuple(line.strip() for line in code[start:end + 1].splitlines()[:2] if line.strip())
        findings.append(Finding(code.count('\n', 0, call) + 1, kind, snippet))

    def report_line(index: int, kind: str):
        line = code.count('\n', 0, index) + 1
        lines = code.splitlines()
        snippet = (lines[line - 1].strip()[:200],) if 0 < line <= len(lines) else ()
        findings.append(Finding(line, kind, snippet))

    for call, body in _catch_blocks(src):
        if not handled(body):
            report(call, "catch 疑似吞异常（无日志/无 rethrow）", body)

    for match in re.finditer(r'\brunCatching\b', src):
        body = _lambda_body(src, match.end())
        if body is None or _has_suppression(code, src, comments, *body):
            continue
        chain = list(_chain(src, _call_end(src, match.end(), body)))
        failures = [failure_body for name, failure_body in chain if name in ('onFailure', 'getOrElse')]
        if failures:
            if any(failure_body is not None and handled(failure_body) for failure_body in failures):
                continue
        elif any(name == 'getOrNull' for name, _ in chain):
            # 单表达式可空探测保留为合法用法；复杂块直接吞成 null 且无日志时报告
            if _complex_block(src, body) and not _nearby_log(src, match.start(), body[1]):
                report(match.start(), "runCatching 复杂块直接 getOrNull（无日志/无 onFailure 处理）", body)
            continue
        report(match.start(), "runCatching 疑似吞异常（无日志/无 onFailure 处理）", body)

    if not rel_path.startswith(LOG_INFRA_PREFIX):
        android_log_spans = [m.span() for m in DIRECT_ANDROID_LOG.finditer(src)]
        for match in DIRECT_ANDROID_LOG.finditer(src):
            if not _line_suppressed(code, comments, match.start()):
                report_line(match.start(), "禁止散落 android.util.Log（请使用 AppLog/LogUtils）")
        for match in DIRECT_LOG_CALL.finditer(src):
            if any(start <= match.start() < end for start, end in android_log_spans):
                continue
            if not _line_suppressed(code, comments, match.start()):
                report_line(match.start(), "禁止散落 Log.x()（请使用 AppLog/LogUtils）")
    for match in PRINT_STACK_TRACE.finditer(src):
        if not _line_suppressed(code, comments, match.start()):
            report_line(match.start(), "禁止无参 printStackTrace()（请使用 AppLog.put 或 CrashHandler）")
    return sorted(findings, key=lambda finding: finding.line)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument('--dir', default='app/src/main/java')
    args = parser.parse_args()
    root = Path(args.dir).resolve()
    if not root.is_dir():
        parser.error(f"目录不存在：{root}")
    findings = []
    for path in sorted(root.rglob('*.kt')):
        rel = path.relative_to(root).as_posix()
        for finding in inspect_code(path.read_text(encoding='utf-8'), rel):
            findings.append((path.relative_to(root), finding))
    if not findings:
        print("干净：未发现无日志的 catch / runCatching、散落的直接日志或 printStackTrace。")
        return 0
    print("疑似违反日志约定的点（需人工确认，见 AGENTS.md / docs/AGENTS-build.md）：")
    for path, finding in findings:
        print(f"  {path}:{finding.line}  [{finding.kind}]")
        for line in finding.snippet:
            print(f"      {line}")
    print(f"\n共 {len(findings)} 处。合法回退或例外需在对应块/行内写 // log-check: ignore 原因。")
    return 1


if __name__ == '__main__':
    sys.exit(main())
