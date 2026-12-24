package com.vibereading.app.domain.parser

import com.vibereading.app.domain.model.Chapter
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.io.Reader
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * TXT 小说解析门面：解码 + 分章入口。
 *
 * - 解码：BOM（UTF-8 / UTF-16LE / UTF-16BE）→ UTF-8 严格 → GB18030，避免乱码；
 * - 分章：委托 [TxtChapterParser]（标题规则、卷归属、页间重复标题合并与段落装配）；
 * - 段落：复用 ReadingContentParser，按空行/段首缩进分段，统一保存为双换行分隔。
 */
object TxtParser {

    data class ChapterDict(
        val title: String,
        val section: String? = null,
        val content: String
    )

    /** 逐行解析：委托 [TxtChapterParser] 进行行分类、边界解决与段落装配。 */
    fun parseText(text: String): List<ChapterDict> = TxtChapterParser.parse(text)

    /**
     * 解码字节：BOM（UTF-8 / UTF-16LE / UTF-16BE）→ UTF-8 严格 → GB18030。
     * 注意：`String(bytes, UTF_8)` 对非法 UTF-8 不抛异常（替换为 U+FFFD），
     * 会导致 GBK 文件静默乱码；这里用严格解码器（REPORT）让非法序列抛异常，
     * 从而正确回退到 GB18030（兼容 GBK）。UTF-16 无 BOM 会被 UTF-8 严格解码拒掉
     * 后落入 GB18030，中文小说几乎不带无 BOM 的 UTF-16，可接受。
     */
    fun decodeBytes(bytes: ByteArray): String {
        // UTF-8 BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        // UTF-16 BOM
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            }
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            }
        }
        return try {
            readAll(InputStreamReader(ByteArrayInputStream(bytes), strictUtf8Decoder()))
        } catch (_: CharacterCodingException) {
            // log-check: ignore 严格 UTF-8 探测不匹配时尝试 GB18030，是正常编码回退
            String(bytes, Charset.forName("GB18030"))
        }
    }

    /**
     * 与 [decodeBytes] 同一编码策略，但从文件流读入：不额外占一份整本字节数组。
     * 严格 UTF-8 失败时重新从文件头按 GB18030 解码。
     */
    fun decodeFile(file: File): String {
        FileInputStream(file).use { input ->
            val pushback = PushbackInputStream(input, 3)
            val head = ByteArray(3)
            val read = pushback.read(head)
            val len = if (read < 0) 0 else read
            if (len >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) {
                return readAll(InputStreamReader(pushback, StandardCharsets.UTF_8))
            }
            if (len >= 2) {
                when {
                    head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() -> {
                        pushback.unread(head, 0, len)
                        readBom(pushback, 2) // 跳过 UTF-16LE BOM
                        return readAll(InputStreamReader(pushback, StandardCharsets.UTF_16LE))
                    }
                    head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte() -> {
                        pushback.unread(head, 0, len)
                        readBom(pushback, 2) // 跳过 UTF-16BE BOM
                        return readAll(InputStreamReader(pushback, StandardCharsets.UTF_16BE))
                    }
                }
            }
            pushback.unread(head, 0, len)
            return try {
                readAll(InputStreamReader(pushback, strictUtf8Decoder()))
            } catch (_: CharacterCodingException) {
                // log-check: ignore 严格 UTF-8 探测不匹配时尝试 GB18030，是正常编码回退
                FileInputStream(file).use { retry -> readAll(InputStreamReader(retry, Charset.forName("GB18030"))) }
            }
        }
    }

    private fun readBom(input: PushbackInputStream, count: Int) {
        repeat(count) { input.read() }
    }

    private fun strictUtf8Decoder() = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    private fun readAll(reader: Reader): String {
        val out = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val n = reader.read(buffer)
            if (n < 0) break
            out.append(buffer, 0, n)
        }
        return out.toString()
    }

    /** 解析结果转 Chapter 领域对象。 */
    fun toChapters(bookId: Long, chapterDicts: List<ChapterDict>): List<Chapter> {
        return chapterDicts.mapIndexed { index, dict ->
            Chapter(
                bookId = bookId,
                title = dict.title,
                section = dict.section,
                chapterIndex = index,
                content = dict.content,
                status = Chapter.STATUS_PENDING
            )
        }
    }
}
