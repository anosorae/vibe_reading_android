package com.vibereading.app

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/**
 * 外部应用「打开方式 / 分享」送进来的文件 URI 提取与去重指纹。
 *
 * 只认 [Intent.ACTION_VIEW] 的 data 与 [Intent.ACTION_SEND] 的文件流；
 * 纯文本分享（没有文件）返回 null，不导入任何东西。
 * 指纹用于区分「同一次外部打开」与新的打开请求：Activity 重建 / 进程从最近任务
 * 恢复时 `getIntent()` 可能仍是同一条 VIEW intent，靠它避免重复导入同一本书。
 */
internal object ExternalOpenIntent {

    /** 从外部 intent 中取出待导入的文件 URI；不是文件打开/分享时返回 null。 */
    fun uriOf(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                // 分享方通常把文件放在 EXTRA_STREAM；少数实现只塞 ClipData
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                    ?: intent.data
            }
            else -> null
        }
    }

    /** 同一次外部打开请求的稳定标识；无文件时返回 null。 */
    fun fingerprint(intent: Intent?): String? {
        val uri = uriOf(intent) ?: return null
        return "${intent?.action.orEmpty()}|${intent?.type.orEmpty()}|$uri"
    }
}
