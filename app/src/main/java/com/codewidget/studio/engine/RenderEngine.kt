package com.codewidget.studio.engine

import android.app.Presentation
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.net.Uri
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume
import kotlin.math.roundToInt

sealed class RenderResult {
    data class Success(
        val bitmap: Bitmap,
        val renderId: Int,
        val elapsedMs: Long,
    ) : RenderResult()

    data class Failure(
        val reason: String,
        val renderId: Int,
        val elapsedMs: Long,
    ) : RenderResult()
}

/**
 * Phase 0 renderer. One render at a time. WebView is attached to a Presentation
 * on a private VirtualDisplay, loaded from the app asset origin, captured after
 * WidgetAPI.ready() + postVisualStateCallback, then drawn to a bitmap.
 */
object RenderEngine {

    const val DEADLINE_MS = 5_000L
    const val ORIGIN = "https://appassets.androidplatform.net"
    const val WIDGET_URL = "$ORIGIN/assets/widget.html"
    const val BRIDGE_NAME = "CodeWidgetBridge"
    const val CSP = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; font-src data:"

    private const val READY_SETTLE_MS = 60L
    private const val PAGE_FINISHED_SETTLE_MS = 120L

    private val mutex = Mutex()

    suspend fun render(
        context: Context,
        renderId: Int,
        widthDp: Int,
        heightDp: Int,
    ): RenderResult = mutex.withLock {
        val appContext = context.applicationContext
        val density = appContext.resources.displayMetrics.density
        val size = BitmapSizing.compute(widthDp, heightDp, density)
        val start = SystemClock.elapsedRealtime()
        withContext(Dispatchers.Main) {
            runAttachedRender(appContext, renderId, size, density, start)
        }
    }

    private fun elapsedSince(start: Long): Long = SystemClock.elapsedRealtime() - start

    @Suppress("DEPRECATION")
    private suspend fun runAttachedRender(
        context: Context,
        renderId: Int,
        size: BitmapSizing.Size,
        density: Float,
        start: Long,
    ): RenderResult {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            return RenderResult.Failure(
                "WebView missing WEB_MESSAGE_LISTENER/DOCUMENT_START_SCRIPT",
                renderId,
                elapsedSince(start),
            )
        }

        val widthPx = size.widthPx
        val heightPx = size.heightPx
        val densityDpi = (density * 160f * size.scale).roundToInt().coerceAtLeast(1)

        var imageReader: ImageReader? = null
        var virtualDisplay: VirtualDisplay? = null
        var presentation: Presentation? = null
        var webView: WebView? = null
        var timedOut = false
        var outcome: RenderResult? = null

        try {
            imageReader = ImageReader.newInstance(widthPx, heightPx, PixelFormat.RGBA_8888, 2)
            val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            virtualDisplay = displayManager.createVirtualDisplay(
                "cws-render-$renderId",
                widthPx,
                heightPx,
                densityDpi,
                imageReader.surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,
            )

            val themedContext = ContextWrapper(context)
            val presentationInstance = Presentation(themedContext, virtualDisplay.display)
            presentation = presentationInstance
            presentationInstance.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

            val wv = WebView(presentationInstance.context)
            webView = wv
            wv.setBackgroundColor(Color.TRANSPARENT)
            configureWebView(wv)

            val readySignal = CompletableDeferred<Unit>()
            val pageFinished = CompletableDeferred<Unit>()
            val goneSignal = CompletableDeferred<String>()

            val bridgeListener = object : WebViewCompat.WebMessageListener {
                override fun onPostMessage(
                    view: WebView,
                    message: WebMessageCompat,
                    sourceOrigin: Uri,
                    isMainFrame: Boolean,
                    replyProxy: JavaScriptReplyProxy,
                ) {
                    if (isMainFrame && message.data == "ready") {
                        readySignal.complete(Unit)
                    }
                }
            }
            WebViewCompat.addWebMessageListener(
                wv,
                BRIDGE_NAME,
                setOf(ORIGIN),
                bridgeListener,
            )

            val snapshot = RenderSnapshot(
                renderId = renderId,
                brand = "CodeWidget Studio",
                subtitle = "Phase 0 prototype",
                stamp = renderId.toString(),
            )
            WebViewCompat.addDocumentStartJavaScript(wv, InjectedScript.build(snapshot), setOf(ORIGIN))

            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                .build()

            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse {
                    val response = assetLoader.shouldInterceptRequest(request.url)
                        ?: return blockedResponse()
                    val headers = HashMap<String, String>(response.responseHeaders ?: emptyMap())
                    headers["Content-Security-Policy"] = CSP
                    return WebResourceResponse(
                        response.mimeType,
                        response.encoding,
                        response.statusCode,
                        response.reasonPhrase,
                        headers,
                        response.data,
                    )
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

                override fun onPageFinished(view: WebView, url: String) {
                    pageFinished.complete(Unit)
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    goneSignal.complete(
                        "renderer gone (crash=${detail.didCrash()})",
                    )
                    return true
                }
            }

            presentationInstance.setContentView(
                wv,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            presentationInstance.show()

            completeRender(wv, renderId, start, size, readySignal, pageFinished, goneSignal)?.let {
                outcome = it
            } ?: run {
                timedOut = true
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            outcome = RenderResult.Failure(
                "render error: ${t.javaClass.simpleName}: ${t.message ?: "no message"}",
                renderId,
                elapsedSince(start),
            )
        } finally {
            if (timedOut || outcome == null) {
                runCatching { webView?.webViewRenderProcess?.terminate() }
            }
            runCatching { (webView?.parent as? ViewGroup)?.removeView(webView) }
            runCatching { presentation?.dismiss() }
            runCatching { webView?.destroy() }
            runCatching { virtualDisplay?.release() }
            runCatching { imageReader?.close() }
        }

        return outcome ?: RenderResult.Failure("timeout (5 s deadline)", renderId, elapsedSince(start))
    }

    /**
     * Waits for the capture trigger and the visual state callback, then draws.
     * Returns null when the 5 s deadline expires.
     */
    private suspend fun completeRender(
        webView: WebView,
        renderId: Int,
        start: Long,
        size: BitmapSizing.Size,
        readySignal: CompletableDeferred<Unit>,
        pageFinished: CompletableDeferred<Unit>,
        goneSignal: CompletableDeferred<String>,
    ): RenderResult? {
        fun remaining(): Long = (DEADLINE_MS - elapsedSince(start)).coerceAtLeast(0L)

        webView.loadUrl(WIDGET_URL)

        val trigger = withTimeoutOrNull(remaining()) {
            select<String> {
                readySignal.onAwait { "ready" }
                pageFinished.onAwait { "pageFinished" }
                goneSignal.onAwait { "gone" }
            }
        } ?: return null

        if (trigger == "gone") {
            return RenderResult.Failure(goneSignal.getCompleted(), renderId, elapsedSince(start))
        }

        return withTimeoutOrNull(remaining()) {
            delay(if (trigger == "ready") READY_SETTLE_MS else PAGE_FINISHED_SETTLE_MS)
            if (goneSignal.isCompleted) {
                return@withTimeoutOrNull RenderResult.Failure(
                    goneSignal.getCompleted(),
                    renderId,
                    elapsedSince(start),
                )
            }

            val callbackFired = suspendCancellableCoroutine { continuation ->
                try {
                    webView.postVisualStateCallback(
                        renderId.toLong(),
                        object : WebView.VisualStateCallback() {
                            override fun onComplete(requestId: Long) {
                                if (continuation.isActive) continuation.resume(true)
                            }
                        },
                    )
                } catch (t: Throwable) {
                    if (continuation.isActive) continuation.resume(false)
                }
            }
            if (!callbackFired) {
                return@withTimeoutOrNull RenderResult.Failure(
                    "postVisualStateCallback rejected",
                    renderId,
                    elapsedSince(start),
                )
            }

            val bitmap = Bitmap.createBitmap(size.widthPx, size.heightPx, Bitmap.Config.ARGB_8888)
            webView.draw(Canvas(bitmap))

            if (BitmapChecks.isBlank(bitmap)) {
                bitmap.recycle()
                RenderResult.Failure("blank output", renderId, elapsedSince(start))
            } else {
                RenderResult.Success(bitmap, renderId, elapsedSince(start))
            }
        }
    }

    private fun configureWebView(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            blockNetworkLoads = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            databaseEnabled = false
            setGeolocationEnabled(false)
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
    }

    private fun blockedResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Blocked",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )
}
