package com.vibereading.app.data.local.entity

import androidx.room.Entity

/**
 * 按服务商 + API Base 记住的 API Key（BYOK 凭据表）。
 *
 * 同一服务商只需填写一次 Key，新建同服务商配置、切换模型或切回该服务商时自动复用；
 * 以 `(providerId, apiBase)` 为复合主键，避免把旧服务商的 Key 误发往另一台主机。
 */
@Entity(
    tableName = "llm_credentials",
    primaryKeys = ["providerId", "apiBase"]
)
data class LlmCredentialEntity(
    val providerId: String,
    val apiBase: String,
    val apiKey: String
)
