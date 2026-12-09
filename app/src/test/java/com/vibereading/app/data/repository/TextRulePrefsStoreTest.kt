package com.vibereading.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.log.AppLog
import com.vibereading.app.newPreferenceStore
import com.vibereading.app.newTempPreferenceFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class TextRulePrefsStoreTest {
    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: TextRulePrefsStore
    private lateinit var file: File

    @Before
    fun setUp() {
        AppLog.clear()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        file = newTempPreferenceFile("text-rules")
        dataStore = newPreferenceStore(scope, file)
        store = TextRulePrefsStore(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
        file.delete()
        AppLog.clear()
    }

    @Test
    fun `defaults to enabled with no rules`() = runBlocking {
        assertTrue(store.enabled.first())
        assertTrue(store.rules.first().isEmpty())
    }

    @Test
    fun `save and read round trip preserves rule fields`() = runBlocking {
        val rules = listOf(
            ReplaceRule(
                id = 7L, name = "去广告", pattern = "请收藏本站", replacement = "",
                scope = "书名A", excludeScope = "禁书", scopeTitle = true, scopeContent = true,
                isEnabled = true, isRegex = false, order = 1
            )
        )
        store.saveRules(rules)
        assertEquals(rules, store.rules.first())
        store.setEnabled(false)
        assertEquals(false, store.enabled.first())
    }

    @Test
    fun `corrupt json falls back to empty and logs`() = runBlocking {
        dataStore.updateData { prefs ->
            val mutable = prefs.toMutablePreferences()
            mutable[stringPreferencesKey("text_replace_rules")] = "{坏 JSON"
            mutable
        }
        assertTrue(store.rules.first().isEmpty())
        assertTrue(AppLog.logs.any { "替换净化规则" in it.message })
    }

    @Test
    fun `import accepts bare Legado rule array with legacy field names`() {
        val json = """[{"replaceSummary":"去广告","regex":"请收藏本站","replacement":"","useTo":"书名A","enable":true,"serialNumber":3,"isRegex":false,"scopeContent":true}]"""
        val rules = store.fromJson(json)
        assertEquals(1, rules.size)
        assertEquals("去广告", rules[0].name)
        assertEquals("请收藏本站", rules[0].pattern)
        assertEquals("书名A", rules[0].scope)
        // 导入后按 order 重排为 1..N，serialNumber 只用于排序
        assertEquals(1, rules[0].order)
    }

    @Test
    fun `import sorts by serial number and reindexes order`() {
        val json = """[
            {"replaceSummary":"后","regex":"a","serialNumber":2},
            {"replaceSummary":"前","regex":"b","serialNumber":1}
        ]"""
        val rules = store.fromJson(json)
        assertEquals(listOf("前", "后"), rules.map { it.name })
        assertEquals(listOf(1, 2), rules.map { it.order })
    }

    @Test
    fun `import fills Legado defaults for missing optional fields`() {
        val json = """[{"replaceSummary":"极简规则","regex":"广告"}]"""
        val rule = store.fromJson(json).single()
        assertEquals("", rule.replacement)
        assertEquals(null, rule.scope)
        assertEquals(null, rule.excludeScope)
        assertEquals(false, rule.scopeTitle)
        assertTrue(rule.scopeContent)
        assertTrue(rule.isEnabled)
        assertTrue(rule.isRegex)
    }

    @Test
    fun `import makes duplicate ids unique and drops empty patterns`() {
        val json = """[
            {"id":5,"pattern":"a","order":1},
            {"id":5,"pattern":"b","order":2},
            {"id":0,"pattern":"c","order":3},
            {"id":9,"pattern":"","order":4}
        ]"""
        val rules = store.fromJson(json)
        assertEquals(listOf("a", "b", "c"), rules.map { it.pattern })
        assertEquals(rules.size, rules.map { it.id }.toSet().size)
    }

    @Test
    fun `export json is pretty printed and can be imported back`() = runBlocking {
        val rules = listOf(
            ReplaceRule(id = 1L, name = "规则", pattern = "甲", replacement = "乙", order = 1)
        )
        val json = store.toJson(rules)
        assertTrue(json.contains("\n"))
        assertEquals(rules, store.fromJson(json))
        store.saveRules(store.fromJson(json))
        assertEquals(rules, store.rules.first())
    }

    @Test
    fun `import tolerates utf8 bom`() {
        val rules = store.fromJson("\uFEFF[{\"pattern\":\"a\",\"replacement\":\"b\"}]")
        assertEquals(listOf("a"), rules.map { it.pattern })
    }

    @Test
    fun `import accepts a single rule object`() {
        val rule = store.fromJson(
            """{"name":"单条规则","pattern":"广告","replacement":"","group":"去广告"}"""
        ).single()
        assertEquals("单条规则", rule.name)
        assertEquals("广告", rule.pattern)
        assertEquals("去广告", rule.groupName)
    }

    @Test
    fun `import keeps only the first group of legado multi group value`() {
        val rule = store.fromJson("""[{"pattern":"a","group":"分组A,分组B"}]""").single()
        assertEquals("分组A", rule.group)
    }

    @Test
    fun `blank group is normalized to ungrouped`() {
        val rule = store.fromJson("""[{"pattern":"a","group":"  "}]""").single()
        assertEquals(null, rule.groupName)
    }

    @Test
    fun `group round trips through save and read`() = runBlocking {
        val rules = listOf(
            ReplaceRule(id = 1L, name = "甲", group = "去广告", pattern = "a", order = 1),
            ReplaceRule(id = 2L, name = "乙", group = null, pattern = "b", order = 2)
        )
        store.saveRules(rules)
        assertEquals(listOf("去广告", null), store.rules.first().map { it.groupName })
    }

    @Test
    fun `import rejects newer version`() {
        val json = """{"version":99,"rules":[]}"""
        val err = runCatching { store.fromJson(json) }.exceptionOrNull()
        assertTrue(err != null && "版本" in (err.message ?: ""))
    }
}
