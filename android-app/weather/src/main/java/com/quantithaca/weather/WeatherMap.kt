package com.quantithaca.weather

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.IOException
import org.json.JSONObject

// A host reserved by Google for serving app assets; requests to it never leave the phone.
private const val ASSET_HOST = "appassets.androidplatform.net"

/** Rain and temperature map: the web page in assets/map, shown in a WebView. */
@Composable
fun WeatherMap(city: City, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context -> createMapView(context, city) },
        modifier = modifier,
        update = { view ->
            if (view.tag != city) {
                view.tag = city
                // Keeps the chosen layer and time; reloads instead if the page isn't ready yet
                val call = "window.showCity ? (showCity(${city.latitude}, ${city.longitude}, ${JSONObject.quote(city.zone)}), true) : false"
                view.evaluateJavascript(call) { done -> if (done != "true") view.loadUrl(mapUrl(city)) }
            }
        },
        onRelease = WebView::destroy,
    )
}

private fun mapUrl(city: City) =
    "https://$ASSET_HOST/index.html?lat=${city.latitude}&lon=${city.longitude}&zone=${Uri.encode(city.zone)}"

@SuppressLint("SetJavaScriptEnabled") // only runs the page bundled with the app
private fun createMapView(context: Context, city: City) = WebView(context).apply {
    // The default, WRAP_CONTENT, gives the page a height of 0 to fill, which hides the map
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    setBackgroundColor(Color.BLACK)
    settings.javaScriptEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    webViewClient = MapClient(context.applicationContext)
    tag = city
    loadUrl(mapUrl(city))
}

private class MapClient(private val context: Context) : WebViewClient() {
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.url.host != ASSET_HOST) return null
        val path = request.url.path.orEmpty().removePrefix("/")
        // JavaScript modules and WebAssembly are refused unless served with the right type
        val type = when (path.substringAfterLast('.')) {
            "html" -> "text/html"
            "css" -> "text/css"
            "js", "mjs" -> "text/javascript"
            "wasm" -> "application/wasm"
            else -> "text/plain"
        }
        return try {
            WebResourceResponse(type, if (type.startsWith("text/")) "utf-8" else null, context.assets.open("map/$path"))
        } catch (_: IOException) {
            WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), null)
        }
    }

    /** Opens the map's attribution links in the browser instead of inside the app. */
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (request.url.host == ASSET_HOST) return false
        if (request.url.scheme == "https") openInBrowser(request.url)
        return true
    }

    private fun openInBrowser(url: Uri) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // no browser installed
        }
    }
}
