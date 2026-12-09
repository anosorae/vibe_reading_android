package com.vibereading.app.data.remote

import com.vibereading.app.log.AppLog
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * 网络导入的链接解析：本 App 只下载 HTTP(S) 上的 JSON。
 *
 * 除了直接粘贴链接，也兼容 Legado 的分享链接（`legado://import/replaceRule?src=...`），
 * 从 `src` 查询参数里取出真正的下载地址。
 */
object RuleImportUrl {
    private const val REQUEST_WITHOUT_UA = "#requestWithoutUA"
    private val SRC_PARAM = Regex("(?:[?&])src=([^&#]+)")

    /** 返回可下载的 http(s) 地址；不是可识别链接时返回 null。 */
    fun resolve(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        // 直接粘贴的链接：去掉 Legado 的「不要 UA」标记后交给 OkHttp 规范化。
        text.removeSuffix(REQUEST_WITHOUT_UA).toHttpUrlOrNull()?.let { return it.toString() }

        val src = SRC_PARAM.find(text)?.groupValues?.get(1) ?: return null
        val decoded = runCatching { URLDecoder.decode(src, Charsets.UTF_8.name()) }.getOrNull()
            ?: return null
        return decoded.removeSuffix(REQUEST_WITHOUT_UA).toHttpUrlOrNull()?.toString()
    }
}

/**
 * 下载规则 JSON 的接缝；ViewModel 只依赖这个接口，便于单测替换成假实现。
 *
 * 实现负责把失败原因写进 `Result.failure`（用户可读中文）并落 [AppLog]，
 * 调用方只负责展示错误与退出加载态。
 */
fun interface RuleTextSource {
    suspend fun fetch(url: String): Result<String>
}

/**
 * [RuleTextSource] 的 HTTP 实现。
 *
 * 网络规则包通常只有几十 KB，但第三方链接不可控：限制 4 MB、优先按响应 charset 解码
 * （缺省 UTF-8，失败回退 GB18030），并支持随弹窗关闭取消请求。
 */
class HttpRuleTextSource(
    private val client: OkHttpClient = LlmApiService.defaultClient,
    private val maxBytes: Int = MAX_BYTES
) : RuleTextSource {

    override suspend fun fetch(url: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            Result.success(download(url))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.put("下载替换净化规则失败：$url", e)
            Result.failure(IOException(friendlyMessage(e), e))
        }
    }

    private suspend fun download(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", USER_AGENT)
            .build()
        val call = client.newCall(request)

        return call.awaitResponse().use { response ->
            if (!response.isSuccessful) {
                throw IOException("下载失败：HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("链接返回了空内容")
            if (body.contentLength() > maxBytes) {
                throw IOException("规则文件超过 4 MB 上限")
            }

            val buffer = ByteArray(DOWNLOAD_BUFFER)
            val output = ByteArrayOutputStream()
            var total = 0
            body.byteStream().use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) throw IOException("规则文件超过 4 MB 上限")
                    output.write(buffer, 0, read)
                }
            }
            val bytes = output.toByteArray()
            if (bytes.isEmpty()) throw IOException("链接返回了空内容")

            decode(bytes, body.contentType()?.charset(Charsets.UTF_8))
        }
    }

    /** 下载失败统一成用户可读的中文错误；原始异常由 [fetch] 落日志。 */
    private fun friendlyMessage(e: Exception): String = when (e) {
        is SocketTimeoutException -> "下载超时，请检查网络或链接"
        is UnknownHostException -> "无法连接服务器，请检查网络或链接"
        else -> e.message
            ?.takeIf { it.startsWith("下载失败") || it.startsWith("链接") || it.startsWith("规则") }
            ?: "下载失败：${e.message ?: "未知错误"}"
    }

    private fun decode(bytes: ByteArray, declared: Charset?): String {
        // 先按服务端声明解码；声明缺失或与内容不符时依次尝试 UTF-8、GB18030。
        declared?.let { charset ->
            runCatching { strictDecode(bytes, charset) }.getOrNull()?.let { return it }
        }
        runCatching { strictDecode(bytes, Charsets.UTF_8) }.getOrNull()?.let { return it }
        runCatching { strictDecode(bytes, Charset.forName("GB18030")) }.getOrNull()?.let { return it }
        // 兜底用宽松 UTF-8：个别坏字节交给 JSON 解析器报出具体错误，而不是在这里误判网络失败。
        return String(bytes, Charsets.UTF_8)
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String =
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()

    /** 可取消的 OkHttp 调用：关闭导入弹窗时真正中止下载，而不是等超时。 */
    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
        private const val DOWNLOAD_BUFFER = 16 * 1024

        /** 部分规则站会拦 okhttp 默认 UA，这里用常见浏览器 UA。 */
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
