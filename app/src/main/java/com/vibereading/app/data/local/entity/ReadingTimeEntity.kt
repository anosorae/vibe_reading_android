package com.vibereading.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 阅读时长按天 × 按书聚合行：主键 (bookId, epochDay)，心跳增量走 UPSERT 累加秒数。
 * epochDay 取提交时刻的本地时区日期，跨午夜的会话自然拆分到各自当天。
 * 有意不建到 books 的外键：删书只清内容/进度/译文，历史阅读时长仍计入统计；
 * 已删除书的行留在表内参与按天聚合，按书聚合仅用于现存书的「累读」展示。
 */
@Entity(
    tableName = "reading_time_daily",
    indices = [Index("bookId")],
    primaryKeys = ["bookId", "epochDay"]
)
data class ReadingTimeEntity(
    val bookId: Long,
    val epochDay: Long,
    val seconds: Long
)
