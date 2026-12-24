package com.vibereading.app.domain.importer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.data.image.BookImageStore
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.teardownRoomAndMain
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 书籍导入唯一入口的流式解析与入库契约（手机与 Web 共用）。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BookImportUseCaseTest {

    private lateinit var db: com.vibereading.app.data.local.AppDatabase
    private lateinit var useCase: BookImportUseCase
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        BookImageStore.init(context)
        db = newInMemoryDb()
        useCase = BookImportUseCase(BookRepository(db.bookDao()), ChapterRepository(db.chapterDao()))
    }

    @After
    fun tearDown() {
        tempFiles.forEach { it.delete() }
        teardownRoomAndMain(db)
    }

    private fun tempFile(bytes: ByteArray): File =
        File.createTempFile("vr-import-test-", ".tmp").apply {
            tempFiles += this
            writeBytes(bytes)
        }

    @Test
    fun `importStream 按 UTF-8 与 GB18030 解码并判定原文语言`() = runBlocking {
        val utf8 = "第一章 起\n\n这是中文正文内容，足够长以通过语言判定阈值。\n\n第二章 承\n\n第二章的中文正文内容。".toByteArray(Charsets.UTF_8)
        // 混入中文字符以确保字节流不是合法 UTF-8，真正走到 GB18030 回退
        val gbk = ("Chapter 1\n\nThis is English prose long enough for language detection, 含少量中文。\n\n" +
            "Chapter 2\n\nMore English prose here.")
            .toByteArray(Charset.forName("GB18030"))
        val first = useCase.importStream(utf8.inputStream(), "中文书.txt")
        val second = useCase.importStream(gbk.inputStream(), "English book.txt")

        assertEquals("中文书", first.title)
        assertEquals("zh", first.sourceLanguage)
        assertEquals(2, first.chapterCount)
        assertEquals("txt", first.format)
        assertEquals("English book", second.title)
        assertEquals("en", second.sourceLanguage)
        assertEquals(2, second.chapterCount)
        val chapters = ChapterRepository(db.chapterDao()).getChaptersByBookList(second.bookId)
        assertTrue(chapters.first().content.contains("This is English prose"))
    }

    @Test
    fun `importFile 经 ZipFile 按需解析 EPUB`() = runBlocking {
        val file = tempFile(miniEpub())
        val result = useCase.importFile(file, "迷你.epub")

        assertEquals("迷你书", result.title)
        assertEquals("epub", result.format)
        assertEquals("zh", result.sourceLanguage)
        assertEquals(1, result.chapterCount)
        val chapters = ChapterRepository(db.chapterDao()).getChaptersByBookList(result.bookId)
        assertTrue(chapters.single().content.contains("这是 EPUB 正文。"))
    }

    @Test
    fun `importFile 遇到 DRM 时抛明确错误且不留空书`() = runBlocking {
        val drm = miniEpub(addEncryption = true)
        val file = tempFile(drm)
        val error = try {
            useCase.importFile(file, "加密.epub")
            null
        } catch (e: Exception) {
            e.message
        }
        assertTrue(error?.contains("加密") == true)
        assertTrue(BookRepository(db.bookDao()).getShelfItems().first().isEmpty())
    }

    private fun miniEpub(addEncryption: Boolean = false): ByteArray {
        val entries = linkedMapOf(
            "mimetype" to "application/epub+zip".toByteArray(),
            "META-INF/container.xml" to """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>""".toByteArray(),
            "OEBPS/content.opf" to """<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="BookId">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>迷你书</dc:title></metadata>
<manifest><item id="c1" href="chap1.xhtml" media-type="application/xhtml+xml"/></manifest>
<spine><itemref idref="c1"/></spine>
</package>""".toByteArray(),
            "OEBPS/chap1.xhtml" to """<?xml version="1.0"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>第一章</title></head>
<body><h3>第一章</h3><p>这是 EPUB 正文。</p></body></html>""".toByteArray()
        )
        if (addEncryption) entries["META-INF/encryption.xml"] = "<encryption/>".toByteArray()
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
