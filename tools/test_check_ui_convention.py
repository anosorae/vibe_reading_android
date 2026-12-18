#!/usr/bin/env python3
import tempfile
import unittest
from pathlib import Path

from check_ui_convention import check_file, sanitize_source, scan


def write(root: Path, rel: str, content: str) -> Path:
    path = root / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    return path


class CheckUiConventionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def test_flags_raw_hex_color_outside_theme(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "val c = Color(0xFF112233)\n",
        )
        findings = check_file(f, self.root)
        self.assertEqual(1, len(findings))
        self.assertIn("Color(0x", findings[0][1])

    def test_allows_theme_and_cover_palette(self):
        theme = write(
            self.root,
            "com/vibereading/app/ui/theme/Color.kt",
            "val c = Color(0xFF112233)\n",
        )
        cover = write(
            self.root,
            "com/vibereading/app/ui/bookshelf/BookCover.kt",
            "val c = Color(0xFF112233)\n",
        )
        self.assertEqual([], check_file(theme, self.root))
        self.assertEqual([], check_file(cover, self.root))

    def test_flags_top_app_bar(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "TopAppBar(title = { Text(\"x\") })\n",
        )
        self.assertEqual(1, len(check_file(f, self.root)))

    def test_flags_all_top_app_bar_variants(self):
        for name in (
            "TopAppBar",
            "CenterAlignedTopAppBar",
            "MediumTopAppBar",
            "LargeTopAppBar",
        ):
            with self.subTest(name=name):
                f = write(
                    self.root,
                    f"com/vibereading/app/ui/settings/{name}.kt",
                    f"{name}(title = {{ Text(\"x\") }})\n",
                )
                findings = check_file(f, self.root)
                self.assertEqual(1, len(findings))
                self.assertIn("TopAppBar", findings[0][1])

    def test_flags_modal_sheet_outside_reader(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/bookshelf/Sheet.kt",
            "ModalBottomSheet(onDismissRequest = {}) {}\n",
        )
        self.assertEqual(1, len(check_file(f, self.root)))

    def test_allows_modal_sheet_in_reader_and_app_design(self):
        reader = write(
            self.root,
            "com/vibereading/app/ui/reader/Sheet.kt",
            "ModalBottomSheet(onDismissRequest = {}) {}\n",
        )
        design = write(
            self.root,
            "com/vibereading/app/ui/components/AppDesign.kt",
            "ModalBottomSheet(onDismissRequest = {}) {}\n",
        )
        self.assertEqual([], check_file(reader, self.root))
        self.assertEqual([], check_file(design, self.root))

    def test_flags_detail_scaffold_subtitle_argument(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "SettingsDetailScaffold(title = \"x\", subtitle = \"y\", onBack = {})\n",
        )
        self.assertEqual(1, len(check_file(f, self.root)))

    def test_allows_detail_scaffold_declaration(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "fun SettingsDetailScaffold(title: String, subtitle: String? = null) {}\n",
        )
        self.assertEqual([], check_file(f, self.root))

    def test_positional_arguments_are_not_misread_as_subtitle(self):
        scaffold = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "SettingsDetailScaffold(\"标题\", onBack = {}) {}\n",
        )
        header = write(
            self.root,
            "com/vibereading/app/ui/settings/Header.kt",
            "DetailPageHeader(\"标题\", {})\n",
        )
        self.assertEqual([], check_file(scaffold, self.root))
        self.assertEqual([], check_file(header, self.root))

    def test_flags_detail_header_subtitle_argument_and_allows_declaration(self):
        call = write(
            self.root,
            "com/vibereading/app/ui/settings/Call.kt",
            "DetailPageHeader(title = \"x\", subtitle = \"y\", onBack = {})\n",
        )
        declaration = write(
            self.root,
            "com/vibereading/app/ui/settings/Decl.kt",
            "fun DetailPageHeader(\n"
            "    title: String,\n"
            "    onBack: () -> Unit,\n"
            "    subtitle: String? = null\n"
            ") {}\n",
        )
        self.assertEqual(1, len(check_file(call, self.root)))
        self.assertEqual([], check_file(declaration, self.root))

    def test_nested_detail_header_does_not_trigger_outer_scaffold_subtitle(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "SettingsDetailScaffold(title = \"x\", onBack = { DetailPageHeader(title = \"a\", subtitle = \"b\") })\n",
        )
        findings = check_file(f, self.root)
        self.assertEqual(1, len(findings))
        self.assertIn("DetailPageHeader", findings[0][1])

    def test_comments_and_strings_do_not_trigger_and_keep_line_numbers(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "// val c = Color(0xFF112233)\n"
            "/* Color(0xFF112233)\n"
            "   OutlinedButton(onClick = {}) {} */\n"
            "/* 外层 /* 嵌套 Color(0xFF112233) */ 仍在注释 */\n"
            "val a = \"Color(0xFF112233) OutlinedButton(\"\n"
            "val b = \"\"\"Color(0xFF112233)\n"
            "DropdownMenu(expanded = true) {}\n"
            "\"\"\"\n"
            "val t = \"前缀 ${foo(\"Color(0xFF112233)\")} 后缀\"\n"
            "val c = Color(0xFF445566)\n",
        )
        findings = check_file(f, self.root)
        self.assertEqual([10], [line for line, _ in findings])
        self.assertIn("Color(0x", findings[0][1])

    def test_sanitize_source_preserves_length_and_newlines(self):
        source = '// x\nval s = """a\nb"""\nval c = \'x\'\n'
        code, comments = sanitize_source(source)
        self.assertEqual(len(source), len(code))
        self.assertEqual(len(source), len(comments))
        newline_positions = [i for i, ch in enumerate(source) if ch == "\n"]
        self.assertEqual(newline_positions, [i for i, ch in enumerate(code) if ch == "\n"])
        self.assertEqual(newline_positions, [i for i, ch in enumerate(comments) if ch == "\n"])

    def test_flags_outlined_button_outside_reader(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "OutlinedButton(onClick = {}) { Text(\"x\") }\n",
        )
        findings = check_file(f, self.root)
        self.assertEqual(1, len(findings))
        self.assertIn("OutlinedButton", findings[0][1])

    def test_allows_outlined_button_in_reader(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/reader/components/Sheet.kt",
            "OutlinedButton(onClick = {}) { Text(\"x\") }\n",
        )
        self.assertEqual([], check_file(f, self.root))

    def test_flags_raw_dropdown_menu_outside_app_dropdown_definition(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "DropdownMenu(expanded = true, onDismissRequest = {}) {}\n",
        )
        findings = check_file(f, self.root)
        self.assertEqual(1, len(findings))
        self.assertIn("DropdownMenu", findings[0][1])

    def test_allows_app_dropdown_menu_calls_and_items(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "AppDropdownMenu(expanded = true, onDismissRequest = {}) {\n"
            "    DropdownMenuItem(text = {}, onClick = {})\n"
            "}\n",
        )
        self.assertEqual([], check_file(f, self.root))

    def test_allows_raw_dropdown_menu_only_inside_app_dropdown_definition(self):
        valid = write(
            self.root,
            "com/vibereading/app/ui/components/AppContextMenu.kt",
            "fun AppDropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit) {\n"
            "    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {}\n"
            "}\n",
        )
        reader = write(
            self.root,
            "com/vibereading/app/ui/reader/Page.kt",
            "DropdownMenu(expanded = true, onDismissRequest = {}) {}\n",
        )
        self.assertEqual([], check_file(valid, self.root))
        self.assertEqual([], check_file(reader, self.root))
        mixed = write(
            self.root,
            "com/vibereading/app/ui/components/AppContextMenu.kt",
            "fun AppDropdownMenu(expanded: Boolean) {\n"
            "    DropdownMenu(expanded = expanded, onDismissRequest = {}) {}\n"
            "}\n"
            "fun Other() {\n"
            "    DropdownMenu(expanded = true, onDismissRequest = {}) {}\n"
            "}\n",
        )
        findings = check_file(mixed, self.root)
        self.assertEqual([5], [line for line, _ in findings])

    def test_ignore_comment_requires_reason(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "val c = Color(0xFF112233) // ui-check: ignore 第三方品牌色\n",
        )
        self.assertEqual([], check_file(f, self.root))

    def test_ignore_comment_without_reason_does_not_suppress(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "val c = Color(0xFF112233) // ui-check: ignore\n",
        )
        self.assertEqual(1, len(check_file(f, self.root)))

    def test_ignore_text_inside_string_does_not_suppress(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "val c = Color(0xFF112233) + \"// ui-check: ignore 理由\"\n",
        )
        self.assertEqual(1, len(check_file(f, self.root)))

    def test_ignore_comment_works_for_new_rules(self):
        outlined = write(
            self.root,
            "com/vibereading/app/ui/settings/Outlined.kt",
            "OutlinedButton(onClick = {}) {} // ui-check: ignore 第三方按钮\n",
        )
        menu = write(
            self.root,
            "com/vibereading/app/ui/settings/Menu.kt",
            "DropdownMenu(expanded = true, onDismissRequest = {}) {} // ui-check: ignore 特例\n",
        )
        self.assertEqual([], check_file(outlined, self.root))
        self.assertEqual([], check_file(menu, self.root))

    def test_scan_covers_main_activity_and_app_sources(self):
        write(
            self.root,
            "com/vibereading/app/MainActivity.kt",
            "TopAppBar(title = {})\n",
        )
        write(
            self.root,
            "com/vibereading/app/data/Repository.kt",
            "class Repository\n",
        )
        findings = scan(self.root)
        self.assertEqual(1, len(findings))
        self.assertEqual("com/vibereading/app/MainActivity.kt", findings[0][0])

    def test_flags_system_dark_theme_outside_theme_file(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "val dark = isSystemInDarkTheme()\n",
        )
        findings = check_file(f, self.root)
        self.assertEqual(1, len(findings))
        self.assertIn("isSystemInDarkTheme", findings[0][1])

    def test_allows_system_dark_theme_only_in_theme_file_and_ignores_comments_strings(self):
        theme = write(
            self.root,
            "com/vibereading/app/ui/theme/Theme.kt",
            "val dark = isSystemInDarkTheme()\n",
        )
        commented = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            '// isSystemInDarkTheme()\nval text = "isSystemInDarkTheme()"\n',
        )
        self.assertEqual([], check_file(theme, self.root))
        self.assertEqual([], check_file(commented, self.root))


if __name__ == "__main__":
    unittest.main()
