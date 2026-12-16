#!/usr/bin/env python3
import tempfile
import unittest
from pathlib import Path

from check_ui_convention import check_file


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

    def test_ignore_comment_requires_reason(self):
        f = write(
            self.root,
            "com/vibereading/app/ui/settings/Page.kt",
            "val c = Color(0xFF112233) // ui-check: ignore 第三方品牌色\n",
        )
        self.assertEqual([], check_file(f, self.root))


if __name__ == "__main__":
    unittest.main()
