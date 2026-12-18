import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import check_log_convention as checker


class LogConventionCheckerTest(unittest.TestCase):
    def test_run_catching_reports_the_actual_call_line(self):
        code = "package demo\n\nfun test() {\n    val text = runCatching { load() }.getOrDefault(\"\")\n}\n"
        findings = checker.inspect_code(code)
        self.assertEqual([4], [finding.line for finding in findings])
        self.assertIn("runCatching", findings[0].kind)

    def test_literals_and_comments_preserve_offsets_and_are_not_code(self):
        code = '''// runCatching { ignored() }
val raw = """catch (e: Exception) { ignored() }
runCatching { ignored() }"""
val brace = '{'
val text = "escaped \\" runCatching { ignored() }"
fun test() {
    try { load() } catch (e: Exception) { fallback() }
}
'''
        masked = checker.strip_strings_code(code)
        self.assertEqual(len(code), len(masked))
        self.assertEqual([i for i, char in enumerate(code) if char == "\n"],
                         [i for i, char in enumerate(masked) if char == "\n"])
        self.assertEqual([7], [finding.line for finding in checker.inspect_code(code)])

    def test_comment_and_message_mentions_do_not_count_as_logging(self):
        code = '''try { load() } catch (e: Exception) {
    // AppLog.put("失败", e)
    val hint = "LogUtils logger throw"
    cache.put("fallback", "value")
}'''
        self.assertEqual(1, len(checker.inspect_code(code)))

    def test_nested_catches_are_checked_separately(self):
        code = '''try { load() } catch (e: Exception) {
    AppLog.put("主路径失败", e)
    try { fallback() } catch (fallbackError: Exception) { empty() }
}'''
        self.assertEqual([3], [finding.line for finding in checker.inspect_code(code)])

    def test_nested_logging_does_not_hide_an_unlogged_outer_catch(self):
        code = '''try { load() } catch (e: Exception) {
    try { fallback() } catch (fallbackError: Exception) { AppLog.put("回退失败", fallbackError) }
}'''
        self.assertEqual([1], [finding.line for finding in checker.inspect_code(code)])

    def test_empty_failure_blocks_are_not_silently_ignored(self):
        self.assertEqual(1, len(checker.inspect_code('try { load() } catch (e: Exception) {}')))
        self.assertEqual(1, len(checker.inspect_code('runCatching { load() }.onFailure { }')))

    def test_rethrow_and_real_logging_are_handled(self):
        self.assertEqual([], checker.inspect_code('try { load() } catch (e: Exception) { throw e }'))
        self.assertEqual([], checker.inspect_code('try { load() } catch (e: Exception) { AppLog.put("失败", e) }'))
        self.assertEqual([], checker.inspect_code('try { load() } catch (e: Exception) { AppLog.putNotSave("日志设施失败", e) }'))
        self.assertEqual([], checker.inspect_code('try { load() } catch (e: Exception) { logger.log(Level.SEVERE, "失败", e) }'))
        self.assertEqual([], checker.inspect_code('try { load() } catch (e: Exception) { LogUtils.e("Test", "失败") }'))
        self.assertEqual([], checker.inspect_code('runCatching { load() }.onFailure { LogUtils.d("Test", "失败") }'))

    def test_long_failure_chain_is_not_limited_to_120_characters(self):
        code = 'runCatching { load() }\n    /* ' + '说明' * 100 + ' */\n    .onFailure {\n        AppLog.put("读取失败", it)\n    }'
        self.assertEqual([], checker.inspect_code(code))

    def test_unrelated_failure_chain_does_not_hide_an_earlier_failure(self):
        code = 'runCatching { load() }\nother.onFailure { AppLog.put("别处失败", it) }'
        self.assertEqual([1], [finding.line for finding in checker.inspect_code(code)])

    def test_failure_callback_without_log_is_still_a_finding(self):
        code = 'runCatching { load() }.onFailure { state = "failed" }.getOrNull()'
        self.assertEqual(1, len(checker.inspect_code(code)))

    def test_nullable_probes_are_allowed_only_on_the_same_chain(self):
        self.assertEqual([], checker.inspect_code('runCatching { probe() }.getOrNull()'))
        self.assertEqual(1, len(checker.inspect_code('runCatching { load() }\nother.getOrNull()')))

    def test_complex_run_catching_get_or_null_requires_logging(self):
        code = (
            "fun load(): String? = runCatching {\n"
            "    runBlocking {\n"
            "        repository.read()\n"
            "    }\n"
            "}.getOrNull()\n"
        )
        findings = checker.inspect_code(code)
        self.assertEqual([1], [finding.line for finding in findings])
        self.assertIn("getOrNull", findings[0].kind)

    def test_complex_get_or_null_allows_suppression_nearby_log_or_on_failure(self):
        suppressed = (
            "fun load(): String? = runCatching {\n"
            "    // log-check: ignore 启动阶段允许静默回退到系统主题\n"
            "    runBlocking { repository.read() }\n"
            "}.getOrNull()\n"
        )
        logged_after = (
            "fun load(): String? {\n"
            "    val value = runCatching { runBlocking { repository.read() } }.getOrNull()\n"
            "    if (value == null) AppLog.put(\"读取失败\")\n"
            "    return value\n"
            "}\n"
        )
        handled_chain = (
            "fun load(): String? = runCatching { runBlocking { repository.read() } }\n"
            "    .onFailure { AppLog.put(\"读取失败\", it) }\n"
            "    .getOrNull()\n"
        )
        self.assertEqual([], checker.inspect_code(suppressed))
        self.assertEqual([], checker.inspect_code(logged_after))
        self.assertEqual([], checker.inspect_code(handled_chain))

    def test_multi_statement_run_catching_get_or_null_is_reported(self):
        findings = checker.inspect_code("fun load() = runCatching { prepare(); read() }.getOrNull()\n")
        self.assertEqual(1, len(findings))
        self.assertIn("getOrNull", findings[0].kind)

    def test_documented_suppression_is_narrow_and_requires_a_reason(self):
        code = '''try { decode() } catch (e: Exception) {
    // log-check: ignore UTF-8 不匹配时按契约尝试 GB18030，并非导入错误
    fallback()
}
try { load() } catch (e: Exception) { fallback() }'''
        self.assertEqual([5], [finding.line for finding in checker.inspect_code(code)])
        self.assertEqual(1, len(checker.inspect_code('try { load() } catch (e: Exception) {\n// log-check: ignore\nfallback()\n}')))
        self.assertEqual(1, len(checker.inspect_code('try { load() } catch (e: Exception) { val text = "// log-check: ignore reason" }')))

    def test_nested_suppression_does_not_hide_an_outer_failure(self):
        code = '''try { load() } catch (e: Exception) {
    try { fallback() } catch (fallbackError: Exception) {
        // log-check: ignore 独立兼容回退
        empty()
    }
}'''
        self.assertEqual([1], [finding.line for finding in checker.inspect_code(code)])

    def test_kotlin_nested_comments_and_parenthesized_failure_lambdas(self):
        code = '''/* 外层 /* catch (e: Exception) {} */ runCatching { } */
runCatching({ load() }).onFailure({ AppLog.put("读取失败", it) })'''
        self.assertEqual([], checker.inspect_code(code))
        self.assertEqual([2], [finding.line for finding in checker.inspect_code('/* 注释 */\nrunCatching({ load() })')])

    def test_run_catching_success_log_or_captured_throw_is_not_failure_handling(self):
        self.assertEqual(1, len(checker.inspect_code('runCatching { throw e }.getOrDefault(0)')))
        self.assertEqual(1, len(checker.inspect_code('runCatching { load(); AppLog.put("成功") }.getOrDefault(0)')))
        self.assertEqual([], checker.inspect_code('runCatching { load() }.onFailure { throw it }'))

    def test_outer_result_handler_does_not_handle_a_nested_run_catching(self):
        code = 'f(runCatching { x() }).onFailure { AppLog.put("其他结果失败", it) }'
        self.assertEqual(1, len(checker.inspect_code(code)))

    def test_get_or_else_with_failure_log_is_handled(self):
        self.assertEqual([], checker.inspect_code('runCatching { x() }.getOrElse { AppLog.put("读取失败", it); 0 }'))
        self.assertEqual(1, len(checker.inspect_code('runCatching { x() }.getOrElse { 0 }')))

    def test_failure_log_can_be_followed_by_a_default_value(self):
        code = 'runCatching { readText() }.onFailure { AppLog.put("读取失败", it) }.getOrElse { "读取失败" }'
        self.assertEqual([], checker.inspect_code(code))

    def test_failure_comment_in_another_block_does_not_suppress_run_catching(self):
        code = 'runCatching { load() }\nother.onFailure {\n// log-check: ignore best effort\n}'
        self.assertEqual(1, len(checker.inspect_code(code)))

    def test_direct_android_log_and_short_log_calls_are_flagged(self):
        code = 'import android.util.Log\nfun f() { Log.e("tag", "msg") }\n'
        findings = checker.inspect_code(code)
        self.assertEqual([1, 2], [finding.line for finding in findings])
        self.assertTrue(all("Log" in finding.kind for finding in findings))

        full_path = checker.inspect_code('fun f() { android.util.Log.e("tag", "msg") }\n')
        self.assertEqual(1, len(full_path))

    def test_log_infrastructure_package_is_allowed(self):
        code = 'fun f() { android.util.Log.e("tag", "msg") }\nfun g() { Log.w("tag", "msg") }\n'
        self.assertEqual([], checker.inspect_code(code, "com/vibereading/app/log/AppLog.kt"))
        self.assertEqual(2, len(checker.inspect_code(code, "com/vibereading/app/ui/Page.kt")))

    def test_print_stack_trace_requires_no_args_and_can_be_suppressed(self):
        self.assertEqual(1, len(checker.inspect_code("fun f(e: Exception) { e.printStackTrace() }\n")))
        self.assertEqual(
            [],
            checker.inspect_code("fun f(e: Exception, w: java.io.PrintWriter) { e.printStackTrace(w) }\n"),
        )
        suppressed = "fun f(e: Exception) { e.printStackTrace() } // log-check: ignore 日志设施自检\n"
        self.assertEqual([], checker.inspect_code(suppressed))
        no_reason = "fun f(e: Exception) { e.printStackTrace() } // log-check: ignore\n"
        self.assertEqual(1, len(checker.inspect_code(no_reason)))

    def test_direct_log_call_in_comment_or_string_is_not_flagged(self):
        code = '// Log.e("tag", "comment")\nval s = "android.util.Log.e(\\"tag\\", \\"msg\\")"\n'
        self.assertEqual([], checker.inspect_code(code))

    def test_cli_reports_relative_path_and_failure_exit_code(self):
        with tempfile.TemporaryDirectory() as directory:
            Path(directory, "Sample.kt").write_text('runCatching { load() }', encoding="utf-8")
            with patch("sys.argv", ["check_log_convention.py", "--dir", directory]), patch("builtins.print") as output:
                self.assertEqual(1, checker.main())
            rendered = "\n".join(str(call.args[0]) for call in output.call_args_list)
            self.assertIn("Sample.kt:1", rendered)


if __name__ == "__main__":
    unittest.main()
