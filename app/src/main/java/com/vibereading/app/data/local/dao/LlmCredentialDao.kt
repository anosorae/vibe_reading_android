package com.vibereading.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.vibereading.app.data.local.entity.LlmCredentialEntity
import kotlinx.coroutines.flow.Flow

/** 按服务商 + API Base 记忆的 API Key 存取。 */
@Dao
interface LlmCredentialDao {

    @Query("SELECT apiKey FROM llm_credentials WHERE providerId = :providerId AND apiBase = :apiBase LIMIT 1")
    suspend fun getApiKey(providerId: String, apiBase: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(credential: LlmCredentialEntity)

    @Query("DELETE FROM llm_credentials WHERE providerId = :providerId AND apiBase = :apiBase")
    suspend fun delete(providerId: String, apiBase: String)

    @Query("SELECT * FROM llm_credentials ORDER BY providerId ASC, apiBase ASC")
    suspend fun getAll(): List<LlmCredentialEntity>

    @Query("SELECT * FROM llm_credentials ORDER BY providerId ASC, apiBase ASC")
    fun observeAll(): Flow<List<LlmCredentialEntity>>

    @Query("DELETE FROM llm_credentials")
    suspend fun clear()
}
