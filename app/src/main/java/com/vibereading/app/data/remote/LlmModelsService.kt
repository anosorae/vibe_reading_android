package com.vibereading.app.data.remote

import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmSettings

/**
 * 模型列表服务：支持 `/models` 的服务商实现；测试假实现可只覆盖所需方法。
 * 默认失败实现让不关心模型拉取的 TranslationService 假实现无需改动。
 */
interface LlmModelsService {
    suspend fun fetchModels(settings: LlmSettings): Result<List<LlmModelInfo>> =
        Result.failure(UnsupportedOperationException("当前服务不支持获取模型列表"))
}
