package com.vibereading.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.vibereading.app.data.local.entity.LlmProviderModelEntity

/** 按服务商 + API Base 缓存的远程模型列表读写。 */
@Dao
interface LlmModelDao {

    @Query("SELECT * FROM llm_provider_models WHERE providerId = :providerId AND apiBase = :apiBase ORDER BY sortIndex ASC")
    suspend fun getModels(providerId: String, apiBase: String): List<LlmProviderModelEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(models: List<LlmProviderModelEntity>)

    @Query("DELETE FROM llm_provider_models WHERE providerId = :providerId AND apiBase = :apiBase")
    suspend fun deleteModels(providerId: String, apiBase: String)

    /** 用最新一次拉取结果整体替换该服务商 + Base 的缓存列表。 */
    @Transaction
    suspend fun replaceModels(
        providerId: String,
        apiBase: String,
        models: List<LlmProviderModelEntity>
    ) {
        deleteModels(providerId, apiBase)
        if (models.isNotEmpty()) insertAll(models)
    }

    @Query("SELECT * FROM llm_provider_models ORDER BY providerId ASC, apiBase ASC, sortIndex ASC")
    suspend fun getAll(): List<LlmProviderModelEntity>

    @Query("DELETE FROM llm_provider_models")
    suspend fun clear()
}
