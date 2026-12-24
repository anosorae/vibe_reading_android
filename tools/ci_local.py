#!/usr/bin/env python3
"""本地一键复刻 CI 门禁：静态检查、检查器回归、Debug 构建、全量单测，发版前加 --release。"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def gradle_command(*args: str) -> list[str]:
    if os.name == "nt":
        return ["cmd", "/c", str(ROOT / "gradlew.bat"), *args]
    return [str(ROOT / "gradlew"), *args]


def run(command: list[str]) -> None:
    print("$ " + " ".join(command), flush=True)
    result = subprocess.run(command, cwd=str(ROOT))
    if result.returncode != 0:
        print(f"失败（exit {result.returncode}）：{' '.join(command)}", flush=True)
        raise SystemExit(result.returncode)


def nearest_tag() -> str | None:
    try:
        return subprocess.check_output(
            ["git", "describe", "--tags", "--abbrev=0"],
            cwd=str(ROOT),
            stderr=subprocess.DEVNULL,
            text=True,
        ).strip()
    except (OSError, subprocess.CalledProcessError):
        return None


def main() -> None:
    parser = argparse.ArgumentParser(
        description="复刻 GitHub Actions 门禁；发版前加 --release 覆盖 R8/ProGuard/lint/签名等 Release 专属路径。"
    )
    parser.add_argument(
        "--release",
        action="store_true",
        help="额外执行 :app:assembleRelease（需本地已配置签名；版本号由最近 git tag 推导）",
    )
    args = parser.parse_args()

    python = sys.executable
    steps: list[list[str]] = [
        [python, str(ROOT / "tools" / "check_ui_convention.py")],
        [python, str(ROOT / "tools" / "check_log_convention.py")],
        [python, str(ROOT / "tools" / "check_theme_contrast.py")],
        [python, "-B", "-m", "unittest", "discover", "-s", "tools", "-p", "test_check_*.py"],
        gradle_command(":app:assembleDebug"),
        gradle_command(":app:testDebugUnitTest"),
    ]
    if args.release:
        tag = nearest_tag()
        if tag:
            print(f"最近 git tag：{tag}（Release 版本号由其推导，请确认是否为目标版本）", flush=True)
        else:
            print("警告：未找到 git tag，Release 的 versionName 将回退为 0.0.0-dev", flush=True)
        steps.append(gradle_command(":app:assembleRelease"))

    for step in steps:
        run(step)
    print("本地 CI 校验通过。", flush=True)


if __name__ == "__main__":
    main()
