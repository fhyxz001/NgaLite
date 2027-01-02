package com.ngalite.app.ui

import android.annotation.SuppressLint
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import com.ngalite.app.data.BaseConfig
import com.ngalite.app.data.CookieStore
import com.ngalite.app.data.NgaApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.nio.charset.Charset

private val LOGIN_URL: String
    get() = "${BaseConfig.baseUrl}/nuke.php?__lib=login&__act=account&login"
private val BASE_URL: String
    get() = "${BaseConfig.baseUrl}/"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginWebScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var loginCompleted by remember { mutableStateOf(false) }

    fun readCurrentCookies(): String {
        val cm = CookieManager.getInstance()
        return cm.getCookie(LOGIN_URL).orEmpty().ifBlank { cm.getCookie(BASE_URL).orEmpty() }
    }

    fun captureCookies(strict: Boolean): Boolean {
        val cookies = readCurrentCookies()
        val valid = if (strict) {
            CookieStore.hasCompleteLoginCookie(cookies)
        } else {
            CookieStore.isValidCookieString(cookies)
        }
        if (!valid) return false
        CookieStore.save(cookies)
        val decodedName = CookieStore.extractUsername(cookies)
            ?: CookieStore.uid(cookies)?.let { "UID:$it" }
            ?: ""
        if (decodedName.isNotBlank()) {
            CookieStore.saveAccountName(decodedName)
        }
        return true
    }

    fun loadPage(wv: WebView) {
        isLoading = true
        loadError = null
        scope.launch {
            try {
                val html = withContext(Dispatchers.IO) { fetchLoginPageHtml() }
                wv.loadDataWithBaseURL(BASE_URL, html, "text/html", "GBK", null)
            } catch (e: Exception) {
                loadError = "页面加载失败：${e.message}"
                isLoading = false
            }
        }
    }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.apply {
                    stopLoading()
                    removeAllViews()
                    (parent as? android.view.ViewGroup)?.removeView(this)
                    destroy()
                }
            }
            webViewRef = null
        }
    }

    Scaffold(
        containerColor = ForumColors.Page,
        topBar = {
            Column {
                TopAppBar(
                    title = { NgaMasthead("网页登录") },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (webViewRef?.canGoBack() == true) {
                                webViewRef?.goBack()
                            } else {
                                onBack()
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        TextButton(onClick = {
                            if (loginCompleted) return@TextButton
                            if (captureCookies(strict = false)) {
                                loginCompleted = true
                                Toast.makeText(context, "登录成功，Cookie 已保存", Toast.LENGTH_SHORT).show()
                                onBack()
                            } else {
                                Toast.makeText(context, "尚未检测到有效登录状态，请先完成登录", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Text("完成登录", color = ForumColors.Accent, fontWeight = FontWeight.Bold)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = ForumColors.Surface,
                        titleContentColor = ForumColors.TextPrimary,
                        navigationIconContentColor = ForumColors.TextPrimary,
                        actionIconContentColor = ForumColors.Accent
                    )
                )
                HorizontalDivider(color = ForumColors.Divider)
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx ->
                    createWebView(
                        context = ctx,
                        onLoadingChanged = { loading, wv ->
                            isLoading = loading
                            canGoBack = wv?.canGoBack() == true
                            // 页面加载完成后自动检测有效登录 Cookie，免去手动点击"完成登录"
                            if (!loading && !loginCompleted && captureCookies(strict = true)) {
                                loginCompleted = true
                                Toast.makeText(context, "登录成功", Toast.LENGTH_SHORT).show()
                                onBack()
                            }
                        }
                    ).also { wv ->
                        webViewRef = wv
                        loadPage(wv)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (isLoading && loadError == null) {
                CircularProgressIndicator(color = ForumColors.Accent)
            }
            loadError?.let { msg ->
                ErrorStateView(
                    title = "登录页加载失败",
                    message = msg,
                    onRetry = { webViewRef?.let { loadPage(it) } }
                )
            }
        }
    }
}

private val pageClient by lazy { NgaApi.sharedClientBuilder().build() }

private fun fetchLoginPageHtml(): String {
    val req = Request.Builder()
        .url(LOGIN_URL)
        .header("User-Agent", NgaApi.UA)
        .build()
    pageClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
        val bytes = resp.body?.bytes() ?: throw RuntimeException("响应为空")
        return String(bytes, Charset.forName("GBK"))
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createWebView(
    context: android.content.Context,
    onLoadingChanged: (Boolean, WebView?) -> Unit
): WebView {
    return WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = NgaApi.UA
            useWideViewPort = true
            loadWithOverviewMode = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            allowContentAccess = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                onLoadingChanged(true, view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                onLoadingChanged(false, view)
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(msg: android.webkit.ConsoleMessage?): Boolean {
                msg?.let {
                    Log.d("LoginWebView", "[${it.messageLevel()}] ${it.message()} — ${it.sourceId()}:${it.lineNumber()}")
                }
                return super.onConsoleMessage(msg)
            }
        }
    }
}
