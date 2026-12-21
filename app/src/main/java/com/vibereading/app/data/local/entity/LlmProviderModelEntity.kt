package com.vibereading.app.data.local.entity

import androidx.room.Entity

/**
 * 按 `providerId + apiBase` 缓存的远程模型列表（含模型元数据）。
 *
 * 同一服务商只配置一次连接后，拉取到的全部模型可跨会话直接切换使用；
 * 不在内置目录中的自定义网关模型也因此能在重启后继续出现在模型选择页。
 */
@Entity(
    tableName = "llm_provider_models",
    primaryKeys = ["providerId", "apiBase", "modelId"]
)
data class LlmProviderModelEntity(
    val providerId: String,
    val apiBase: String,
    val modelId: String,
    val name: String,
    val contextWindow: Int?,
    val maxOutputTokens: Int?,
    val reasoningSupported: Boolean?,
    val reasoningToggle: Boolean,
    /** 逗号分隔的推理档位 `ReasoningEffort.value`，保持展示顺序。 */
    val efforts: String,
    val supportsTemperature: Boolean?,
    val supportsTopP: Boolean?,
    val sortIndex: Int
)
