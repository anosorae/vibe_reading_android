#!/usr/bin/env python3
import tempfile
import unittest
from pathlib import Path

import check_theme_contrast as checker


def build_schemes(
    light_primaries: dict[str, str] | None = None,
    dark_primaries: dict[str, str] | None = None,
) -> dict[str, dict[str, str]]:
    schemes: dict[str, dict[str, str]] = {}
    default_light = ["#101010", "#202020", "#303030", "#404040", "#505050"]
    default_dark = ["#A0A0A0", "#B0B0B0", "#C0C0C0", "#D0D0D0", "#E0E0E0"]
    for i, (label, light_name, dark_name) in enumerate(checker.ACCENT_SCHEMES):
        light_primary = (light_primaries or {}).get(label, default_light[i])
        dark_primary = (dark_primaries or {}).get(label, default_dark[i])
        schemes[light_name] = {
            "primary": light_primary,
            "surfaceContainerLowest": "#FFFFFF",
            "surface": "#F5F5F5",
        }
        schemes[dark_name] = {
            "primary": dark_primary,
            "surfaceContainerLow": "#1B272E",
        }
    return schemes


def functional_tokens() -> dict[str, str]:
    return {
        "FunctionalColors.Green": "#3E7C4F",
        "FunctionalColors.GreenLight": "#E4F0E7",
        "FunctionalColors.Orange": "#A85E1A",
        "FunctionalColors.OrangeLight": "#F7ECDF",
    }


class CheckThemeContrastTest(unittest.TestCase):
    def test_contrast_known_values(self):
        self.assertAlmostEqual(21.0, checker.contrast("#000000", "#FFFFFF"), places=1)
        self.assertAlmostEqual(1.0, checker.contrast("#123456", "#123456"), places=2)

    def test_distinct_accent_primaries_pass(self):
        schemes = build_schemes()
        self.assertEqual([], checker.check_accent_primaries(schemes))

    def test_duplicate_dark_primary_is_reported(self):
        schemes = build_schemes(dark_primaries={"Moss": "#B0B0B0"})
        failures = checker.check_accent_primaries(schemes)
        self.assertEqual(1, len(failures))
        self.assertIn("dark primary 重复", failures[0])
        self.assertIn("indigoDarkColorScheme", failures[0])
        self.assertIn("mossDarkColorScheme", failures[0])

    def test_duplicate_light_primary_is_reported(self):
        schemes = build_schemes(light_primaries={"Ink": "#101010"})
        failures = checker.check_accent_primaries(schemes)
        self.assertEqual(1, len(failures))
        self.assertIn("light primary 重复", failures[0])
        self.assertIn("vibeColorScheme", failures[0])
        self.assertIn("inkColorScheme", failures[0])

    def test_missing_scheme_is_reported(self):
        schemes = build_schemes()
        del schemes["lotusDarkColorScheme"]
        failures = checker.check_accent_primaries(schemes)
        self.assertTrue(any("缺少 lotusDarkColorScheme" in f for f in failures))

    def test_functional_colors_pass_on_synthetic_surfaces(self):
        failures, lines = checker.check_functional_colors(functional_tokens(), build_schemes())
        self.assertEqual([], failures)
        self.assertTrue(any("Green #3E7C4F" in line for line in lines))
        self.assertTrue(any("surfaceContainerLowest" in line for line in lines))
        self.assertTrue(any("Orange #A85E1A" in line for line in lines))
        self.assertTrue(any("surfaceContainerLow " in line for line in lines))

    def test_functional_green_on_dark_card_surface_is_reported(self):
        schemes = build_schemes()
        schemes["inkDarkColorScheme"]["surfaceContainerLow"] = "#3E7C4F"
        failures, _lines = checker.check_functional_colors(functional_tokens(), schemes)
        self.assertTrue(
            any("FunctionalColors.Green on inkDarkColorScheme.surfaceContainerLow" in f for f in failures),
            failures,
        )

    def test_functional_missing_tokens_are_reported(self):
        tokens = functional_tokens()
        del tokens["FunctionalColors.Orange"]
        del tokens["FunctionalColors.GreenLight"]
        failures, _lines = checker.check_functional_colors(tokens, build_schemes())
        self.assertTrue(any("缺少 FunctionalColors.Orange" in f for f in failures))
        self.assertTrue(any("缺少 FunctionalColors.GreenLight" in f for f in failures))

    def test_functional_icon_background_contrast_is_checked(self):
        tokens = functional_tokens()
        tokens["FunctionalColors.GreenLight"] = "#3E7C4F"
        failures, _lines = checker.check_functional_colors(tokens, build_schemes())
        self.assertTrue(
            any("FunctionalColors.Green on FunctionalColors.GreenLight" in f for f in failures),
            failures,
        )

    def test_parse_palette_schemes_handles_builders_aliases_and_direct_schemes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            color = root / "Color.kt"
            color.write_text(
                "package demo\n"
                "object DemoColors {\n"
                "    val Accent = Color(0xFF112233)\n"
                "    val Bg = Color(0xFFF0F0F0)\n"
                "    val Card = Color(0xFFFFFFFF)\n"
                "}\n"
                "object DemoDarkColors {\n"
                "    val Primary = Color(0xFFAABBCC)\n"
                "    val Surface = Color(0xFF101010)\n"
                "    val ContainerLow = Color(0xFF1B272E)\n"
                "}\n",
                encoding="utf-8",
            )
            palette = root / "PaletteSchemes.kt"
            palette.write_text(
                "package demo\n"
                "private fun lightPaletteScheme(\n"
                "    primary: Color,\n"
                "    background: Color,\n"
                "    containerLow: Color\n"
                "): ColorScheme = lightColorScheme(\n"
                "    primary = primary,\n"
                "    background = background,\n"
                "    surface = background,\n"
                "    surfaceContainerLowest = containerLow\n"
                ")\n"
                "private fun darkPaletteScheme(\n"
                "    primary: Color,\n"
                "    background: Color,\n"
                "    containerLow: Color\n"
                "): ColorScheme = darkColorScheme(\n"
                "    primary = primary,\n"
                "    background = background,\n"
                "    surface = background,\n"
                "    surfaceContainerLow = containerLow\n"
                ")\n"
                "fun demoColorScheme() = lightPaletteScheme(\n"
                "    primary = DemoColors.Accent,\n"
                "    background = DemoColors.Bg,\n"
                "    containerLow = DemoColors.Card\n"
                ")\n"
                "fun demoDarkColorScheme() = darkPaletteScheme(\n"
                "    primary = DemoDarkColors.Primary,\n"
                "    background = DemoDarkColors.Surface,\n"
                "    containerLow = DemoDarkColors.ContainerLow\n"
                ")\n"
                "fun aliasDarkColorScheme() = demoDarkColorScheme()\n"
                "fun directDarkColorScheme() = darkColorScheme(\n"
                "    primary = Color(0xFF00FF00),\n"
                "    surfaceContainerLow = Color(0xFF1B272E)\n"
                ")\n",
                encoding="utf-8",
            )
            tokens = checker.parse_tokens(color)
            schemes = checker.parse_palette_schemes(tokens, palette)
            self.assertEqual("#112233", schemes["demoColorScheme"]["primary"])
            self.assertEqual("#FFFFFF", schemes["demoColorScheme"]["surfaceContainerLowest"])
            self.assertEqual("#AABBCC", schemes["demoDarkColorScheme"]["primary"])
            self.assertEqual("#1B272E", schemes["demoDarkColorScheme"]["surfaceContainerLow"])
            self.assertEqual(schemes["demoDarkColorScheme"], schemes["aliasDarkColorScheme"])
            self.assertEqual("#00FF00", schemes["directDarkColorScheme"]["primary"])

    def test_parse_schemes_handles_direct_color_scheme_functions(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            color = root / "Color.kt"
            color.write_text(
                "object DemoColors {\n"
                "    val Accent = Color(0xFF112233)\n"
                "}\n",
                encoding="utf-8",
            )
            theme = root / "Theme.kt"
            theme.write_text(
                "private fun demoColorScheme() = lightColorScheme(\n"
                "    primary = DemoColors.Accent,\n"
                "    background = Color.White,\n"
                "    scrim = Color.Black\n"
                ")\n",
                encoding="utf-8",
            )
            tokens = checker.parse_tokens(color)
            schemes = checker.parse_schemes(tokens, theme)
            self.assertEqual("#112233", schemes["demoColorScheme"]["primary"])
            self.assertEqual("#FFFFFF", schemes["demoColorScheme"]["background"])
            self.assertEqual("#000000", schemes["demoColorScheme"]["scrim"])

    def test_accent_branches_are_checked(self):
        valid = "\n".join(
            f"AppAccent.{label.upper()} -> if (dark) {dark}() else {light}()"
            for label, light, dark in checker.ACCENT_SCHEMES
        )
        self.assertEqual([], checker.check_accent_branches(valid))

        swapped = valid.replace(
            "AppAccent.MOSS -> if (dark) mossDarkColorScheme() else mossColorScheme()",
            "AppAccent.MOSS -> if (dark) indigoDarkColorScheme() else mossColorScheme()",
        )
        failures = checker.check_accent_branches(swapped)
        self.assertEqual(1, len(failures))
        self.assertIn("AppAccent.MOSS", failures[0])

        missing = valid.replace(
            "AppAccent.INK -> if (dark) inkDarkColorScheme() else inkColorScheme()", ""
        )
        failures = checker.check_accent_branches(missing)
        self.assertTrue(any("缺少 AppAccent.INK" in f for f in failures))


if __name__ == "__main__":
    unittest.main()
