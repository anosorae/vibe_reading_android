package com.vibereading.app.web

import android.content.res.AssetManager
import com.google.gson.Gson
import com.vibereading.app.data.image.BookImageStore
import com.vibereading.app.log.AppLog
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking

/**
 * Web 伴读服务的内嵌 HTTP 服务器（ADR-005）：NanoHTTPD 阻塞式线程模型，
 * 路由在 [serve] 分发。所有请求（含静态页）必须带 Token（query `?token=` 或
 * header `X-Companion-Token`），否则 401。
 *
 * 业务处理走 [CompanionApi] 的 suspend 函数，此处 runBlocking 桥接——
 * 单用户低并发场景，默认线程池足够。静态页与插图直接同步返回，不进入协程桥接。
 */
class CompanionServer(
    port: Int,
    initialToken: String,
    private val api: CompanionApi,
    private val assets: AssetManager
) : NanoHTTPD(port) {

    /** 每次已鉴权请求处理前回调（刷新电源锁空闲计时）。未鉴权请求不触发。 */
    @Volatile
    var onRequestActivity: (() -> Unit)? = null

    /** 书籍导入任务活跃状态回调：大文件解析期间保持 WakeLock/WifiLock，避免空闲释放。 */
    @Volatile
    var onImportActivity: ((Boolean) -> Unit)? = null

    /**
     * 运行期可热更新（设置页「重新生成 Token」）：新 Token 立即生效，
     * 旧地址与浏览器 Cookie 随即 401，不需要重启服务器。
     */
    @Volatile
    private var token: String = initialToken

    fun updateToken(newToken: String) {
        token = newToken
    }

    private val gson = Gson()
    private val assetLock = Any()

    /** index.html 资产字节只读一次并常驻内存；gzip 表示按需生成后一并缓存。 */
    @Volatile
    private var cachedIndexAsset: CachedAsset? = null

    private class CachedAsset(
        val bytes: ByteArray,
        val etagBase: String,
        val lastModifiedMs: Long
    ) {
        @Volatile
        var gzipBytes: ByteArray? = null
    }

    /**
     * 关闭 NanoHTTPD 自带的 gzip 自动压缩：它走 chunked 且不写 Content-Length。
     * 文本响应改在 [textResponse] 中显式压缩，保证 Content-Encoding / Vary /
     * Content-Length 可控，也避免与手工压缩叠成双重 gzip。
     */
    override fun useGzipWhenAccepted(response: Response): Boolean = false

    override fun serve(session: IHTTPSession): Response {
        if (!authorize(session)) {
            // 浏览器直接导航（地址栏、历史记录、旧书签）被拒时给可读说明页：
            // 裸 JSON 会让用户只看到一串 {} 而不知道要去手机重新复制地址。
            return if (prefersHtml(session)) unauthorizedHtml(session)
            else json(session, Response.Status.UNAUTHORIZED, CompanionResult.failure("缺少或错误的 Token"))
        }
        notifyRequestActivity()
        val uri = session.uri.trimEnd('/')
        return try {
            when (session.method) {
                Method.GET -> when {
                    uri.startsWith("/img/") ->
                        fileResponse(session, BookImageStore.imageFile(uri.removePrefix("/img/")), CACHE_CONTROL_IMAGE)
                    uri.isEmpty() -> indexResponse(session)
                    // 业务层是 suspend 函数，只有业务路由需要 runBlocking 桥接（单用户低并发）；
                    // 静态资源与插图直接同步返回，避免每次图片请求都创建协程事件循环。
                    else -> runBlocking { serveGet(session, uri) }
                }
                Method.POST -> runBlocking { servePost(session, uri) }
                else -> json(session, Response.Status.METHOD_NOT_ALLOWED, CompanionResult.failure("不支持的方法"))
            }
        } catch (e: Exception) {
            AppLog.put("伴读服务请求处理失败: ${session.method} $uri", e)
            json(session, Response.Status.INTERNAL_ERROR, CompanionResult.failure(e.message ?: "服务器内部错误"))
        }
    }

    private fun notifyRequestActivity() {
        val callback = onRequestActivity ?: return
        try {
            callback()
        } catch (e: Exception) {
            AppLog.put("伴读请求活动回调失败", e)
        }
    }

    // ── 路由（suspend：已在 runBlocking 内） ──

    private suspend fun serveGet(session: IHTTPSession, uri: String): Response {
        if (uri.startsWith("/cover/")) {
            val bookId = uri.removePrefix("/cover/").toLongOrNull()
                ?: return json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("非法书籍 ID"))
            return coverResponse(session, bookId)
        }
        if (uri == "/api/books") return jsonOk(session, api.books())

        URI_CHAPTERS.matchEntire(uri)?.let { m ->
            val bookId = m.groupValues[1].toLongOrNull()
                ?: return json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("非法书籍 ID"))
            val list = api.chapterList(bookId)
            return if (list == null) json(session, Response.Status.NOT_FOUND, CompanionResult.failure("书籍不存在"))
            else jsonOk(session, list)
        }
        URI_CHAPTER_CONTENT.matchEntire(uri)?.let { m ->
            val chapterId = m.groupValues[1].toLongOrNull()
            val bookId = session.parameters["bookId"]?.firstOrNull()?.toLongOrNull()
            if (chapterId == null || bookId == null) {
                return json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("缺少 bookId 参数"))
            }
            val content = api.chapterContent(bookId, chapterId)
            return if (content == null) json(session, Response.Status.NOT_FOUND, CompanionResult.failure("章节不存在"))
            else jsonOk(session, content)
        }
        URI_CHAPTER_STATUS.matchEntire(uri)?.let { m ->
            val chapterId = m.groupValues[1].toLongOrNull()
            val bookId = session.parameters["bookId"]?.firstOrNull()?.toLongOrNull()
            if (chapterId == null || bookId == null) {
                return json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("缺少 bookId 参数"))
            }
            val status = api.chapterStatus(bookId, chapterId)
            return if (status == null) json(session, Response.Status.NOT_FOUND, CompanionResult.failure("章节不存在"))
            else jsonOk(session, status)
        }
        return json(session, Response.Status.NOT_FOUND, CompanionResult.failure("未知路径"))
    }

    private suspend fun servePost(session: IHTTPSession, uri: String): Response {
        // multipart 上传必须由 NanoHTTPD 解析出临时文件，不能走 readBody 的 JSON 路径
        if (uri == URI_IMPORT) return importResponse(session)
        val body = readBody(session)
        val modeMatch = URI_MODE.matchEntire(uri)
        val translateMatch = URI_TRANSLATE.matchEntire(uri)
        return when {
            URI_PROGRESS.matchEntire(uri) != null -> {
                val req = parseBody(body, ProgressRequest()) ?: return badJson(session)
                if (req.bookId <= 0 || req.chapterId <= 0) {
                    return json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("缺少 bookId/chapterId"))
                }
                jsonOk(session, api.saveProgress(req.bookId, req.chapterId, req.offset))
            }
            modeMatch != null -> {
                val bookId = modeMatch.groupValues[1].toLongOrNull()
                    ?: return json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("非法书籍 ID"))
                val req = parseBody(body, ModeRequest()) ?: return badJson(session)
                jsonOk(session, api.setLanguageMode(bookId, req.mode))
            }
            translateMatch != null -> {
                val chapterId = translateMatch.groupValues[1].toLongOrNull()
                val bookId = session.parameters["bookId"]?.firstOrNull()?.toLongOrNull()
                if (chapterId == null || bookId == null) {
                    return json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("缺少 bookId 参数"))
                }
                jsonOk(session, api.startTranslation(bookId, chapterId))
            }
            else -> json(session, Response.Status.NOT_FOUND, CompanionResult.failure("未知路径"))
        }
    }

    /**
     * 网页导入：multipart 中所有文件都用字段名 `file`，原文件名经 encodeURIComponent 后按序放在 `name0..nameN`；
     * NanoHTTPD 2.3.1 会把多个文件字段改名为 `file` / `file1` / `file2`…，按序号归位即可。
     * 不设单本容量上限，仅限制单批文件个数以约束单次请求时长。
     * 临时文件由 NanoHTTPD 在请求结束时统一清理（execute 的 finally）。
     */
    private suspend fun importResponse(session: IHTTPSession): Response {
        val files = HashMap<String, String>()
        return try {
            session.parseBody(files)
            val paths = orderedUploads(files)
            if (paths.isEmpty()) {
                json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("没有收到文件"))
            } else {
                val items = paths.mapIndexed { i, path ->
                    val name = sanitizeImportName(session.parameters["name$i"]?.firstOrNull())
                    File(path) to name
                }
                notifyImportActivity(true)
                try {
                    jsonOk(session, api.importFiles(items))
                } finally {
                    notifyImportActivity(false)
                }
            }
        } catch (e: NanoHTTPD.ResponseException) {
            AppLog.put("伴读导入请求体解析失败", e)
            json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("上传请求格式错误"))
        }
    }

    /** 按 NanoHTTPD 的字段命名顺序还原上传文件列表。 */
    private fun orderedUploads(files: Map<String, String>): List<String> = files.entries
        .mapNotNull { (key, path) ->
            val index = when {
                key == "file" -> 0
                key.startsWith("file") -> key.removePrefix("file").toIntOrNull()
                else -> null
            }
            index?.let { it to path }
        }
        .sortedBy { it.first }
        .take(MAX_IMPORT_FILES)
        .map { it.second }

    private fun notifyImportActivity(active: Boolean) {
        val callback = onImportActivity ?: return
        try {
            callback(active)
        } catch (e: Exception) {
            AppLog.put("伴读导入活动回调失败", e)
        }
    }

    /**
     * NanoHTTPD 2.3.1 对 multipart 文本字段按 Content-Type 的 charset 解码，
     * 浏览器 FormData 不声明 charset 时会退化成 ISO-8859-1；因此前端对文件名做
     * encodeURIComponent，这里统一按 UTF-8 还原，避免中文书名乱码。
     */
    private fun sanitizeImportName(raw: String?): String {
        val decoded = if (raw?.contains('%') == true) {
            try {
                URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
            } catch (e: Exception) {
                AppLog.put("伴读导入文件名解码失败: $raw", e)
                raw
            }
        } else {
            raw.orEmpty()
        }
        return decoded.substringAfterLast('/').substringAfterLast('\\').trim()
            .ifEmpty { "未命名.txt" }
    }

    // ── 响应构造 ──

    private fun jsonOk(session: IHTTPSession, data: Any?): Response =
        json(session, Response.Status.OK, CompanionResult.success(data))

    private fun json(session: IHTTPSession, status: Response.Status, payload: CompanionResult): Response =
        textResponse(session, status, MIME_JSON, gson.toJson(payload))

    private fun badJson(session: IHTTPSession): Response =
        json(session, Response.Status.BAD_REQUEST, CompanionResult.failure("请求体不是合法 JSON"))

    /**
     * 文本响应统一入口：仅在请求 Accept-Encoding 含 gzip 时压缩，并始终声明 Vary；
     * 未带 gzip 时与旧行为一致（明文、固定长度）。
     */
    private fun textResponse(
        session: IHTTPSession,
        status: Response.Status,
        mime: String,
        text: String
    ): Response {
        val raw = text.toByteArray(Charsets.UTF_8)
        val gzip = acceptsGzip(session.headers["accept-encoding"])
        val bytes = if (gzip) gzipBytes(raw) else raw
        val response = newFixedLengthResponse(status, mime, bytes.inputStream(), bytes.size.toLong())
        response.addHeader("Vary", "Accept-Encoding")
        if (gzip) response.addHeader("Content-Encoding", "gzip")
        return response
    }

    /**
     * 静态首页：字节常驻内存（首次读取后不再走 AssetManager），支持 ETag / Last-Modified
     * 条件请求 304。Cache-Control 用 no-cache（可缓存但每次使用前必须重验证），
     * 这样更新 App 后浏览器能立刻拿到新页面，而日常只传输一个 304。
     */
    private fun indexResponse(session: IHTTPSession): Response {
        val asset = indexAsset()
            ?: return json(session, Response.Status.NOT_FOUND, CompanionResult.failure("静态资源缺失: $INDEX_ASSET_PATH"))
        val gzip = acceptsGzip(session.headers["accept-encoding"])
        // 同一份字节在 gzip 与明文下是不同表示，ETag 分开避免条件请求取错编码。
        val etag = if (gzip) "\"${asset.etagBase}-gz\"" else "\"${asset.etagBase}\""
        val cookie = "$COOKIE_NAME=$token; Path=/; SameSite=Lax; HttpOnly"
        if (isNotModified(session, etag, asset.lastModifiedMs)) {
            return notModifiedResponse(MIME_HTML, etag, asset.lastModifiedMs, CACHE_CONTROL_REVALIDATE, varyEncoding = true)
                .apply { addHeader("Set-Cookie", cookie) }
        }
        val bytes = if (gzip) gzipFor(asset) else asset.bytes
        val response = newFixedLengthResponse(Response.Status.OK, MIME_HTML, bytes.inputStream(), bytes.size.toLong())
        response.addHeader("ETag", etag)
        response.addHeader("Last-Modified", formatHttpDate(asset.lastModifiedMs))
        response.addHeader("Cache-Control", CACHE_CONTROL_REVALIDATE)
        response.addHeader("Vary", "Accept-Encoding")
        if (gzip) response.addHeader("Content-Encoding", "gzip")
        response.addHeader("Set-Cookie", cookie)
        return response
    }

    private fun indexAsset(): CachedAsset? {
        cachedIndexAsset?.let { return it }
        return synchronized(assetLock) {
            cachedIndexAsset?.let { return it }
            val loaded = try {
                assets.open(INDEX_ASSET_PATH).use { input ->
                    val bytes = input.readBytes()
                    CachedAsset(
                        bytes = bytes,
                        etagBase = "a-${bytes.size}-${crc32(bytes)}",
                        // AssetManager 不暴露资产 mtime：以本进程首次读取时间作为 Last-Modified；
                        // 内容变化由 ETag 兜底，重启后时间更新最多导致一次 200 重传。
                        lastModifiedMs = (System.currentTimeMillis() / 1000L) * 1000L
                    )
                }
            } catch (e: Exception) {
                AppLog.put("伴读静态资源缺失: $INDEX_ASSET_PATH", e)
                null
            }
            if (loaded != null) cachedIndexAsset = loaded
            loaded
        }
    }

    @Synchronized
    private fun gzipFor(asset: CachedAsset): ByteArray {
        asset.gzipBytes?.let { return it }
        return gzipBytes(asset.bytes).also { asset.gzipBytes = it }
    }

    private suspend fun coverResponse(session: IHTTPSession, bookId: Long): Response {
        val book = api.book(bookId)
        val path = book?.coverPath
        val file = path?.let {
            runCatching { BookImageStore.coverFile(it) }
                .onFailure { e -> AppLog.put("封面路径解析失败: $it", e) }
                .getOrNull()
        }
        if (file != null && file.exists()) {
            return fileResponse(session, file, CACHE_CONTROL_COVER)
        }
        return json(session, Response.Status.NOT_FOUND, CompanionResult.failure("无封面"))
    }

    /** 二进制文件（封面 / 插图）不压缩，固定长度发送，并带 ETag / Last-Modified / 304。 */
    private fun fileResponse(session: IHTTPSession, file: File, cacheControl: String): Response {
        if (!file.exists() || !file.isFile) {
            return json(session, Response.Status.NOT_FOUND, CompanionResult.failure("文件不存在"))
        }
        val length = file.length()
        val lastModifiedRaw = file.lastModified()
        val lastModifiedMs = (lastModifiedRaw / 1000L) * 1000L
        val etag = "\"f-$length-$lastModifiedRaw\""
        val mime = mimeOf(file.name)
        if (isNotModified(session, etag, lastModifiedMs)) {
            return notModifiedResponse(mime, etag, lastModifiedMs, cacheControl)
        }
        val stream = try {
            file.inputStream()
        } catch (e: Exception) {
            AppLog.put("伴读文件读取失败: ${file.name}", e)
            return json(session, Response.Status.NOT_FOUND, CompanionResult.failure("文件读取失败"))
        }
        val response = newFixedLengthResponse(Response.Status.OK, mime, stream, length)
        response.addHeader("ETag", etag)
        response.addHeader("Last-Modified", formatHttpDate(lastModifiedMs))
        response.addHeader("Cache-Control", cacheControl)
        return response
    }

    private fun notModifiedResponse(
        mime: String,
        etag: String,
        lastModifiedMs: Long,
        cacheControl: String,
        varyEncoding: Boolean = false
    ): Response {
        val response = newFixedLengthResponse(Response.Status.NOT_MODIFIED, mime, "")
        response.addHeader("ETag", etag)
        response.addHeader("Last-Modified", formatHttpDate(lastModifiedMs))
        response.addHeader("Cache-Control", cacheControl)
        if (varyEncoding) response.addHeader("Vary", "Accept-Encoding")
        return response
    }

    private fun isNotModified(session: IHTTPSession, etag: String, lastModifiedMs: Long): Boolean {
        val ifNoneMatch = session.headers["if-none-match"]
        if (!ifNoneMatch.isNullOrBlank()) return etagMatches(ifNoneMatch, etag)
        val ifModifiedSince = parseHttpDate(session.headers["if-modified-since"]) ?: return false
        return lastModifiedMs <= ifModifiedSince
    }

    // ── 工具 ──

    private fun gzipBytes(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size / 2 + 64)
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    /** Token 校验（ADR-005 三通道）：query 参数、`X-Companion-Token`、Cookie 任一命中即可。 */
    private fun authorize(session: IHTTPSession): Boolean = tokenAccepted(
        queryToken = session.parameters["token"]?.firstOrNull(),
        headerToken = session.headers["x-companion-token"],
        cookieHeader = session.headers["cookie"],
        expected = token
    )

    /** 浏览器导航（Accept 首选 text/html）被拒时改用说明页，接口调用仍返回 JSON。 */
    private fun prefersHtml(session: IHTTPSession): Boolean =
        session.headers["accept"]?.contains("text/html", ignoreCase = true) == true

    /**
     * Token 失效时的说明页。这段 HTML 必须自包含：静态页 index.html 同样在 Token
     * 校验之后，拿不到 assets，也不能依赖任何接口。
     */
    private fun unauthorizedHtml(session: IHTTPSession): Response {
        val html = """
            <!DOCTYPE html>
            <html lang="zh-CN">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>译读 · 请重新复制访问地址</title>
            </head>
            <body style="margin:0;padding:48px 20px;background:#faf7f2;color:#2c2825;line-height:1.8;
                         font-family:system-ui,-apple-system,'PingFang SC','Microsoft YaHei',sans-serif">
            <div style="max-width:34em;margin:0 auto">
            <h1 style="font-size:18px;margin:0 0 14px">这个地址的访问 Token 不对</h1>
            <p style="margin:0 0 12px">该地址携带的 Token 已失效（手机上更换过 Token，或复制时截断了地址），
            旧地址会立即打不开。</p>
            <p style="margin:0">请在手机 App「设置 → Web 伴读」里点一下那条地址复制，粘贴到地址栏打开；
            手机通知栏里的地址也可以。</p>
            </div>
            </body>
            </html>
        """.trimIndent()
        return textResponse(session, Response.Status.UNAUTHORIZED, MIME_HTML, html)
            .apply { addHeader("Cache-Control", "no-store") }
    }

    private fun readBody(session: IHTTPSession): String {
        val map = HashMap<String, String>()
        session.parseBody(map)
        return map["postData"] ?: ""
    }

    private inline fun <reified T : Any> parseBody(body: String, fallback: T): T? {
        if (body.isBlank()) return fallback
        return try {
            gson.fromJson(body, T::class.java)
        } catch (e: Exception) {
            AppLog.put("伴读请求体 JSON 解析失败", e)
            null
        }
    }

    private fun mimeOf(name: String): String = when {
        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".gif", true) -> "image/gif"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".svg", true) -> "image/svg+xml"
        else -> "application/octet-stream"
    }

    data class ProgressRequest(val bookId: Long = 0, val chapterId: Long = 0, val offset: Int = 0)
    data class ModeRequest(val mode: String = "")

    companion object {
        private val URI_CHAPTERS = Regex("^/api/books/(\\d+)/chapters$")
        private val URI_CHAPTER_CONTENT = Regex("^/api/chapters/(\\d+)$")
        private val URI_CHAPTER_STATUS = Regex("^/api/chapters/(\\d+)/status$")
        private val URI_PROGRESS = Regex("^/api/progress$")
        private val URI_MODE = Regex("^/api/books/(\\d+)/mode$")
        private val URI_TRANSLATE = Regex("^/api/chapters/(\\d+)/translate$")
        private const val URI_IMPORT = "/api/import"

        /** 单次上传请求最多处理的文件数（约束请求时长，非单本容量限制）。 */
        internal const val MAX_IMPORT_FILES = 20

        private const val MIME_HTML = "text/html; charset=utf-8"
        private const val MIME_JSON = "application/json"
        private const val INDEX_ASSET_PATH = "web/index.html"
        private const val CACHE_CONTROL_REVALIDATE = "no-cache"
        private const val CACHE_CONTROL_COVER = "private, no-cache"
        private const val CACHE_CONTROL_IMAGE = "private, max-age=86400"
        private val HTTP_DATE = DateTimeFormatter.RFC_1123_DATE_TIME

        internal const val COOKIE_NAME = "companion_token"

        /** 请求是否接受 gzip（识别 q=0 拒绝，避免把明确拒绝的客户端压坏）。 */
        internal fun acceptsGzip(acceptEncoding: String?): Boolean {
            if (acceptEncoding.isNullOrBlank()) return false
            return acceptEncoding.split(',').any { part ->
                val pieces = part.trim().split(';')
                if (!pieces[0].trim().equals("gzip", ignoreCase = true)) return@any false
                val q = pieces.drop(1).firstNotNullOfOrNull { piece ->
                    val kv = piece.trim()
                    if (kv.startsWith("q=", ignoreCase = true)) {
                        kv.substring(2).trim().toDoubleOrNull()
                    } else {
                        null
                    }
                }
                q == null || q > 0.0
            }
        }

        /** If-None-Match 匹配（支持多个 ETag 与 `*`，忽略弱校验前缀 W/）。 */
        internal fun etagMatches(ifNoneMatch: String?, etag: String): Boolean {
            if (ifNoneMatch.isNullOrBlank()) return false
            if (ifNoneMatch.trim() == "*") return true
            val target = normalizeEtag(etag)
            return ifNoneMatch.split(',').any { normalizeEtag(it) == target }
        }

        private fun normalizeEtag(value: String): String {
            val trimmed = value.trim()
            return if (trimmed.startsWith("W/", ignoreCase = true)) trimmed.substring(2).trim() else trimmed
        }

        /** 解析 HTTP 日期（RFC 1123）。格式非法属于客户端输入问题，按未携带处理。 */
        internal fun parseHttpDate(value: String?): Long? = value?.let { v ->
            runCatching {
                ZonedDateTime.parse(v.trim(), HTTP_DATE).toInstant().toEpochMilli()
            }.getOrNull()
        }

        internal fun formatHttpDate(epochMs: Long): String =
            HTTP_DATE.format(Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC))

        private fun crc32(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

        /**
         * Token 三通道判定（ADR-005）。抽成纯函数便于单测：鉴权是安全相关的，
         * 并且「旧地址打不开」的排查成本很高，不能让它的正确性只靠人工核对。
         */
        internal fun tokenAccepted(
            queryToken: String?,
            headerToken: String?,
            cookieHeader: String?,
            expected: String
        ): Boolean {
            if (expected.isEmpty()) return false
            if (queryToken == expected) return true
            if (headerToken == expected) return true
            return cookieToken(cookieHeader) == expected
        }

        /** 从 Cookie 请求头里取出伴读 Token；无该 Cookie 返回 null。 */
        internal fun cookieToken(cookieHeader: String?): String? =
            cookieHeader?.split(';')
                ?.asSequence()
                ?.map { it.trim() }
                ?.firstOrNull { it.startsWith("$COOKIE_NAME=") }
                ?.substringAfter('=')
    }
}
