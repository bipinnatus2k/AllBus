package io.allbus.feature.notices

import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/** 语音播报按钮状态（初始化中禁用；不可用禁用并提示；就绪可播；播放中可再次点击停止）。 */
internal enum class NoticeTtsStatus {
    Initializing,
    Ready,
    Speaking,
    Unavailable,
}

internal data class NoticeTtsState(
    val status: NoticeTtsStatus,
    val toggle: () -> Unit,
)

/**
 * 系统 TTS 控制器（工单 10 / 方案 §3.4 N2）：
 * - 进入时创建 Android [TextToSpeech]，中文（`Locale.CHINA`）优先，不支持则退回系统默认语言；
 * - 初始化失败或语言不可用 → [NoticeTtsStatus.Unavailable]（界面禁用按钮并提示）；
 * - 点击播报 `title + body`（[NoticeSpeech] 已经做 `ttsTitle ?: title` / `ttsBody ?: body` 回退）；
 * - 播报中再次点击 → `stop()` 停止；
 * - `DisposableEffect.onDispose` 中 `stop()` + `shutdown()` 释放引擎。
 */
@Composable
internal fun rememberNoticeTts(speech: NoticeSpeech?): NoticeTtsState {
    val context = LocalContext.current
    val status = remember { mutableStateOf(NoticeTtsStatus.Initializing) }
    val engineHolder = remember { TtsEngineHolder() }
    val currentSpeech = rememberUpdatedState(speech)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    DisposableEffect(context) {
        val listener = object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) = finishSpeaking()

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(utteranceId: String?) = finishSpeaking()

            override fun onStop(utteranceId: String?, interrupted: Boolean) = finishSpeaking()

            private fun finishSpeaking() {
                mainHandler.post {
                    if (status.value == NoticeTtsStatus.Speaking) {
                        status.value = NoticeTtsStatus.Ready
                    }
                }
            }
        }
        val engine = TextToSpeech(context.applicationContext) { result ->
            mainHandler.post {
                val currentEngine = engineHolder.engine
                if (result != TextToSpeech.SUCCESS || currentEngine == null) {
                    status.value = NoticeTtsStatus.Unavailable
                    return@post
                }
                if (!applyNoticeLanguage(currentEngine)) {
                    status.value = NoticeTtsStatus.Unavailable
                    return@post
                }
                currentEngine.setOnUtteranceProgressListener(listener)
                status.value = NoticeTtsStatus.Ready
            }
        }
        engineHolder.engine = engine
        onDispose {
            engineHolder.engine = null
            engine.stop()
            engine.shutdown()
        }
    }

    val toggle: () -> Unit = {
        val engine = engineHolder.engine
        when (status.value) {
            NoticeTtsStatus.Speaking -> {
                engine?.stop()
                status.value = NoticeTtsStatus.Ready
            }

            NoticeTtsStatus.Ready -> {
                val current = currentSpeech.value
                if (engine != null && current != null && current.text.isNotBlank()) {
                    val result = engine.speak(current.text, TextToSpeech.QUEUE_FLUSH, null, current.utteranceId)
                    if (result == TextToSpeech.SUCCESS) {
                        status.value = NoticeTtsStatus.Speaking
                    }
                }
            }

            NoticeTtsStatus.Initializing, NoticeTtsStatus.Unavailable -> Unit
        }
    }
    return NoticeTtsState(status = status.value, toggle = toggle)
}

/** 中文优先，缺数据/不支持时退回系统默认语言；两者都不可用返回 false。 */
private fun applyNoticeLanguage(engine: TextToSpeech): Boolean {
    val chinese = engine.setLanguage(Locale.CHINA)
    if (chinese != TextToSpeech.LANG_MISSING_DATA && chinese != TextToSpeech.LANG_NOT_SUPPORTED) {
        return true
    }
    val fallback = engine.setLanguage(Locale.getDefault())
    return fallback != TextToSpeech.LANG_MISSING_DATA && fallback != TextToSpeech.LANG_NOT_SUPPORTED
}

private class TtsEngineHolder {
    var engine: TextToSpeech? = null
}
