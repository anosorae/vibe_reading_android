---
name: android-verify
description: Use after any code change in VibeReading to build the debug APK, install the ABI-matched package, launch the app on the Android emulator, and for UI changes capture light/dark and primary/secondary screen screenshots with the android-emulator MCP tools.
---

# Android 改动验证流程

本流程是根 `AGENTS.md` 硬约束 2/3 的操作步骤。约束本身以根 `AGENTS.md` 与主题文档为准，本文件只描述执行顺序。

## 1. 先跑静态检查与单测

按改动范围运行（命令与细则见 `docs/AGENTS-build.md`）：

- 新增 `catch` / `runCatching`：`python tools/check_log_convention.py`
- 改动 App 侧 UI：`python tools/check_ui_convention.py`
- 改动 `ui/theme/` 配色：`python tools/check_theme_contrast.py`
- 单测：`./gradlew.bat :app:testDebugUnitTest`
- 改动了检查器：`python -B -m unittest discover -s tools -p 'test_check_*.py'`

Windows 下使用 `./gradlew.bat`，并确认 `JAVA_HOME` 指向 JDK 17（不是 Android Studio 自带 JBR/JDK 25）。

## 2. 构建、选 ABI、安装、启动

1. 优先使用 android-emulator MCP：先调用 `android_preflight` 和 `android_discover_project`，再调用 `android_build_and_run`；或分别调用 `android_build_app`、`android_install_app`、`android_launch_app`。
2. 若手动安装，构建 debug APK（`./gradlew.bat :app:assembleDebug`）后读取 `app/build/outputs/apk/debug/output-metadata.json`，按设备 ABI 选择对应 APK：
   - x86_64 模拟器通常使用 `app-x86_64-debug.apk`；
   - 没有匹配设备时使用 `app-universal-debug.apk`。
3. 确认应用成功启动，而不是只看构建和单测通过。

## 3. UI 改动验收

涉及 UI 改动时，不要只看构建与单测：

1. 在模拟器逐页进入所有受影响页面。
2. 分别检查浅色与深色主题；覆盖一级页面与二级页面。
3. 若涉及主题 / 配色改动，检查主要控件与弹层在浅色、深色下都可读。
4. 发现问题后修复并重新执行本流程，直到页面验收通过。

## 4. 完成标准

- 相关静态检查与单测通过；
- debug APK 构建成功、ABI 匹配安装成功、应用可启动；
- UI 改动完成模拟器逐页截图验收（浅色/深色、一级/二级）；
- 向用户报告实际执行的验证与结果；失败时如实说明失败项与日志，不省略。
