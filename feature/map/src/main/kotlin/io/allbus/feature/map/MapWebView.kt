package io.allbus.feature.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URI
import kotlinx.coroutines.delay

private const val MAP_PAGE_URL = "file:///android_asset/map/index.html"
private const val ASSET_MAP_PREFIX = "file:///android_asset/map/"
private const val JS_BRIDGE_NAME = "AllBusMap"
private const val MAP_READY_TIMEOUT_MS = 8_000L
private const val MAP_BACKGROUND_HEX = "#E8EEF7"
private val MapBackgroundColor = Color(0xFFE8EEF7)

/**
 * 地图底座（工单 18）：`AndroidView` 包装 `WebView`，加载本地 `assets/map/index.html`
 * （Leaflet 1.9.4 本地资产，不依赖运行时 CDN）。
 *
 * ## 玻璃取样契约（docs/liquid-glass-migration.md §3.3 / application-integration.md:21）
 * WebView 必须留在 `mochiBackdropSource` 之外：在 Vulkan 渲染的设备上，玻璃离屏录制包含 WebView 的
 * 来源会导致渲染线程崩溃。本组件**本身不创建 backdrop**，也**不得被放进任何
 * `Modifier.mochiBackdropSource(...)` 的来源**。页面接线（工单 19）负责
 * `AllBusGlassBackdrop` / `windowGlass` 决策：包含地图的页面应使用 `MochiNavHost(windowGlass = false)`
 * 或用页面快照/静态背景作为来源（而不是直接录制 WebView）；必要时用
 * `MochiMaterialsScope(MochiMaterials())` 关闭该页玻璃材质。
 *
 * ## 数据与桥接
 * - Compose → JS：页面 ready 且 `scene` 变化时调用 `window.renderScene(<sceneJson>)`；
 *   文本经 `window.setStrings(...)` 下发；相同 `scene` 不会重复下发（`remember(scene)` + `LaunchedEffect`）。
 * - JS → Compose：`AllBusMap.onMapReady()`、`AllBusMap.onMarkerClick(id)`（`@JavascriptInterface`），
 *   回调经主线程 Handler 切回主线程并读取 `rememberUpdatedState` 的最新 lambda。
 * - WebView 只允许加载 `file:///android_asset/map/` 及地图瓦片域名（OSM / 高德），其余导航一律拦截。
 * - 页面 8 秒内未 ready 或主文档加载失败时调用 [onRenderError]（可选）；WebView 实例不可用时也不崩溃，
 *   容器与 WebView 底色 `#E8EEF7`，离线/瓦片失败由页面内提示处理。
 *
 * @param scene 地图场景（坐标需已按 provider 转换：场景构建函数已统一处理）
 * @param onMarkerClick marker 点击回调，收到 marker id（如 `stop:<stopId>`、`vehicle:<vehicleId>`、`user`）
 * @param onRenderError 可选：页面初始化超时/主文档加载失败/WebView 不可用时回调
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapWebView(
    scene: MapScene,
    modifier: Modifier = Modifier,
    onMarkerClick: (String) -> Unit = {},
    onRenderError: (() -> Unit)? = null,
) {
    val sceneJson = remember(scene) { scene.toJson() }
    val currentOnMarkerClick = rememberUpdatedState(onMarkerClick)
    val currentOnRenderError = rememberUpdatedState(onRenderError)
    val readyState = remember { mutableStateOf(false) }
    val isReady = readyState.value
    val holder = remember { MapWebViewHolder() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val tileErrorText = stringResource(R.string.map_tile_error)
    val renderErrorText = stringResource(R.string.map_render_error)
    val stringsJson = remember(tileErrorText, renderErrorText) {
        "{\"tileError\":${jsStringLiteral(tileErrorText)},\"renderError\":${jsStringLiteral(renderErrorText)}}"
    }

    // 页面 ready 后下发本地化文案与最新 scene;ready 前 scene 变化只更新 sceneJson,ready 时一次性发送最新值。
    LaunchedEffect(isReady, stringsJson) {
        if (isReady) {
            holder.webView?.evaluateJavascript("window.setStrings && window.setStrings($stringsJson);", null)
        }
    }
    LaunchedEffect(sceneJson, isReady) {
        if (isReady) {
            holder.webView?.evaluateJavascript("window.renderScene($sceneJson)", null)
        }
    }
    LaunchedEffect(Unit) {
        delay(MAP_READY_TIMEOUT_MS)
        if (!readyState.value && !holder.released) currentOnRenderError.value?.invoke()
    }

    DisposableEffect(Unit) {
        onDispose {
            holder.release()
        }
    }

    Box(modifier = modifier.background(MapBackgroundColor)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                val created: View = runCatching<WebView> {
                    createMapWebView(
                        context = context,
                        onReady = {
                            mainHandler.post {
                                if (!holder.released) readyState.value = true
                            }
                        },
                        onMarkerClick = { id ->
                            mainHandler.post {
                                if (!holder.released) currentOnMarkerClick.value(id)
                            }
                        },
                        onRenderError = {
                            mainHandler.post {
                                if (!holder.released) currentOnRenderError.value?.invoke()
                            }
                        },
                    )
                }.getOrElse {
                    // WebView 不可用(极少数设备缺少 WebView 实现):保留背景色占位,不崩溃
                    mainHandler.post {
                        if (!holder.released) currentOnRenderError.value?.invoke()
                    }
                    View(context)
                }
                if (created is WebView) holder.attach(created)
                created
            },
        )
    }
}

private class MapWebViewHolder {
    var webView: WebView? = null
    var released: Boolean = false

    fun attach(view: View) {
        webView = view as? WebView
    }

    /** 幂等释放:移除 JS 接口、销毁 WebView,避免回调在销毁后继续写 Compose 状态。 */
    fun release() {
        if (released) return
        released = true
        webView?.let { view ->
            view.removeJavascriptInterface(JS_BRIDGE_NAME)
            view.destroy()
        }
        webView = null
    }
}

/**
 * WebView JS 桥：仅暴露 `onMapReady()` / `onMarkerClick(id)`。
 * 均可能在 WebView 的 JavaBridge 后台线程被调用，由调用方切回主线程。
 */
internal class MapJsBridge(
    private val onReady: () -> Unit,
    private val onMarkerClickCallback: (String) -> Unit,
) {
    @JavascriptInterface
    fun onMapReady() = onReady()

    @JavascriptInterface
    fun onMarkerClick(id: String) = onMarkerClickCallback(id)
}

private class MapWebViewClient(
    private val onLoadError: () -> Unit,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return true
        return !isAllowedMapNavigation(url)
    }

    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
        if (request?.isForMainFrame == true) onLoadError()
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createMapWebView(
    context: Context,
    onReady: () -> Unit,
    onMarkerClick: (String) -> Unit,
    onRenderError: () -> Unit,
): WebView = WebView(context).apply {
    setBackgroundColor(AndroidColor.parseColor(MAP_BACKGROUND_HEX))
    settings.apply {
        javaScriptEnabled = true
        allowFileAccess = true
        allowContentAccess = false
        domStorageEnabled = true
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        setSupportZoom(false)
        builtInZoomControls = false
        displayZoomControls = false
    }
    webViewClient = MapWebViewClient(onLoadError = onRenderError)
    addJavascriptInterface(
        MapJsBridge(onReady = onReady, onMarkerClickCallback = onMarkerClick),
        JS_BRIDGE_NAME,
    )
    loadUrl(MAP_PAGE_URL)
}

/** 导航白名单：本地地图资源与地图瓦片域名（https），其余一律拦截。 */
internal fun isAllowedMapNavigation(url: String): Boolean {
    if (url.startsWith(ASSET_MAP_PREFIX)) return true
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase() ?: return false
    return host == "tile.openstreetmap.org" ||
        host.endsWith(".tile.openstreetmap.org") ||
        host == "is.autonavi.com" ||
        host.endsWith(".is.autonavi.com")
}
