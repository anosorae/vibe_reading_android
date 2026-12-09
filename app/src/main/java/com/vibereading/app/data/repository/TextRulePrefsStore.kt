package com.vibereading.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.log.AppLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 替换净化规则偏好（由 [SettingsRepository.textRules] 提供）。
 *
 * 规则是全局配置、数量少、整体编辑与导入导出，用 DataStore 里的一个 JSON blob
 * 比给 Room 加一张表更合适（无需 v16→17 迁移，导入导出天然原子）。
 */
class TextRulePrefsStore(private val store: DataStore<Preferences>) {

    private object Keys {
        val RULES = stringPreferencesKey("text_replace_rules")
        val ENABLED = booleanPreferencesKey("text_replace_enabled")
    }

    /** 规则列表；文件损坏或 JSON 非法时落日志并回退空列表。 */
    val rules: Flow<List<ReplaceRule>> = store.safeData("读取替换净化规则失败，回退空列表")
        .map { prefs -> decode(prefs[Keys.RULES]) }

    /** 总开关：默认开启，但没有规则时是 no-op。 */
    val enabled: Flow<Boolean> = store.safeData("读取替换净化开关失败，回退默认值")
        .map { prefs -> prefs[Keys.ENABLED] ?: true }

    suspend fun saveRules(rules: List<ReplaceRule>) {
        val normalized = normalize(rules)
        store.edit { it[Keys.RULES] = gson.toJson(ReplaceRuleBundle(rules = normalized)) }
    }

    suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[Keys.ENABLED] = enabled }
    }

    /** 导出为带版本容器的格式化 JSON，方便用户直接查看/编辑。 */
    fun toJson(rules: List<ReplaceRule>): String =
        prettyGson.toJson(ReplaceRuleBundle(rules = normalize(rules)))

    /**
     * 解析导入的 JSON；格式错误时抛出，由调用方提示用户并落日志。
     * 接受本 App 导出的带版本容器、Legado 导出的裸规则数组（含旧字段名），
     * 以及 Legado 的单条规则对象。
     *
     * 导入走可空字段的 DTO：Legado 的规则不一定带全部字段（例如 `scopeContent`），
     * 直接反序列化到 [ReplaceRule] 会让缺失的 Kotlin 非空字段变成 null。
     */
    fun fromJson(json: String): List<ReplaceRule> = normalize(parse(json))

    private fun parse(json: String): List<ReplaceRule> {
        // Windows 文本编辑器可能带 UTF-8 BOM；trim 不会去掉它，先剥掉再判断容器/数组。
        val trimmed = json.trim().removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) throw JsonSyntaxException("替换净化规则 JSON 为空")
        val element = try {
            JsonParser.parseString(trimmed)
        } catch (e: Exception) {
            throw JsonSyntaxException("替换净化规则 JSON 格式错误", e)
        }
        val parsed = when {
            element.isJsonArray ->
                gson.fromJson(element, Array<ReplaceRuleJson>::class.java)?.toList()
                    ?: throw JsonSyntaxException("替换净化规则 JSON 为空")

            element.isJsonObject && element.asJsonObject.has("rules") -> {
                val bundle = gson.fromJson(element, ReplaceRuleBundleJson::class.java)
                    ?: throw JsonSyntaxException("替换净化规则 JSON 为空")
                if (bundle.version > VERSION) {
                    throw JsonSyntaxException("规则版本 ${bundle.version} 高于当前支持的 $VERSION")
                }
                bundle.rules.orEmpty()
            }

            // 单个规则对象（Legado 单规则分享格式）。
            element.isJsonObject ->
                listOf(
                    gson.fromJson(element, ReplaceRuleJson::class.java)
                        ?: throw JsonSyntaxException("替换净化规则 JSON 为空")
                )

            else -> throw JsonSyntaxException("替换净化规则 JSON 格式错误")
        }
        return parsed.mapIndexed { index, dto -> dto.toModel(index) }
    }

    private fun decode(json: String?): List<ReplaceRule> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            normalize(parse(json))
        } catch (e: Exception) {
            AppLog.put("读取替换净化规则失败，已回退空列表", e)
            emptyList()
        }
    }

    /**
     * 规范化顺序与 ID：过滤空规则、按 order 稳定排序并重排为 1..N。
     *
     * ID 必须唯一——列表里的启停/编辑/删除都按 ID 定位；导入的 Legado 规则可能全部
     * 没有 ID，或与已有规则撞号。重复 ID 会让操作命中错误的那一条。
     */
    private fun normalize(rules: List<ReplaceRule>): List<ReplaceRule> {
        val sorted = rules.filter { it.pattern.isNotEmpty() }.sortedBy { it.order }
        val usedIds = HashSet<Long>()
        var nextId = maxOf(1L, (sorted.maxOfOrNull { it.id } ?: 0L) + 1L)

        fun allocateId(): Long {
            while (!usedIds.add(nextId)) nextId++
            return nextId++
        }

        return sorted.mapIndexed { index, rule ->
            val id = if (rule.id > 0L && usedIds.add(rule.id)) rule.id else allocateId()
            rule.copy(
                id = id,
                order = index + 1,
                name = rule.name.trim(),
                group = ReplaceRule.normalizeGroup(rule.group),
                scope = rule.scope?.takeIf { it.isNotBlank() },
                excludeScope = rule.excludeScope?.takeIf { it.isNotBlank() }
            )
        }
    }

    /** 导出 JSON 容器：version 用于前向兼容，未知字段由 Gson 忽略。 */
    data class ReplaceRuleBundle(
        val version: Int = VERSION,
        val rules: List<ReplaceRule>? = null
    )

    /** 导入 DTO：所有字段可空，缺失时由 [toModel] 填 Legado 默认值。 */
    private data class ReplaceRuleJson(
        val id: Long? = null,
        val name: String? = null,
        val replaceSummary: String? = null,
        val group: String? = null,
        val pattern: String? = null,
        val regex: String? = null,
        val replacement: String? = null,
        val scope: String? = null,
        val useTo: String? = null,
        val excludeScope: String? = null,
        val scopeTitle: Boolean? = null,
        val scopeContent: Boolean? = null,
        val isEnabled: Boolean? = null,
        val enable: Boolean? = null,
        val enabled: Boolean? = null,
        val isRegex: Boolean? = null,
        val order: Int? = null,
        val serialNumber: Int? = null
    ) {
        fun toModel(index: Int) = ReplaceRule(
            id = id ?: 0L,
            name = name ?: replaceSummary.orEmpty(),
            group = ReplaceRule.normalizeGroup(group),
            pattern = pattern ?: regex.orEmpty(),
            replacement = replacement.orEmpty(),
            scope = scope ?: useTo,
            excludeScope = excludeScope,
            scopeTitle = scopeTitle ?: false,
            scopeContent = scopeContent ?: true,
            isEnabled = isEnabled ?: enable ?: enabled ?: true,
            isRegex = isRegex ?: true,
            order = order ?: serialNumber ?: (index + 1)
        )
    }

    private data class ReplaceRuleBundleJson(
        val version: Int = 0,
        val rules: List<ReplaceRuleJson>? = null
    )

    companion object {
        const val VERSION = 1
        private val gson = GsonBuilder().disableHtmlEscaping().create()
        private val prettyGson = GsonBuilder()
            .disableHtmlEscaping()
            .setPrettyPrinting()
            .create()
    }
}
