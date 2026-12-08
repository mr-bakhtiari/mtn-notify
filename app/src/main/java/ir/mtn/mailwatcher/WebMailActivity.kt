package ir.mtn.mailwatcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import ir.mtn.mailwatcher.data.SecureSettings
import ir.mtn.mailwatcher.data.normalizeUsername
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class WebMailActivity : Activity() {
    private lateinit var webView: WebView
    private var fallbackUrl = MAIL_ROOT

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val accountSettings = SecureSettings(this).load()
        if (!accountSettings.isConfigured) {
            finish()
            return
        }
        fallbackUrl = intent.getStringExtra(EXTRA_FALLBACK) ?: MAIL_ROOT
        val destination = intent.getStringExtra(EXTRA_DESTINATION) ?: fallbackUrl

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
        }
        webView = WebView(this).apply {
            this.settings.javaScriptEnabled = true
            this.settings.domStorageEnabled = true
            this.settings.databaseEnabled = true
            this.settings.userAgentString = ANDROID_USER_AGENT
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame && request.url.toString() != fallbackUrl) view.loadUrl(fallbackUrl)
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (url.contains("/calendar/item", true)) {
                        view.evaluateJavascript("document.body && document.body.innerText ? document.body.innerText.trim().length : 0") { length ->
                            if (length.trim('"').toIntOrNull() == 0) view.loadUrl(fallbackUrl)
                        }
                    }
                }
            }
        }
        setContentView(webView)

        val form = formEncode(mapOf(
            "destination" to destination,
            "flags" to "4",
            "forcedownlevel" to "0",
            "username" to normalizeUsername(accountSettings.username),
            "password" to accountSettings.password,
            "passwordText" to "",
            "isUtf8" to "1"
        ))
        webView.postUrl(AUTH_URL, form.toByteArray(StandardCharsets.UTF_8))
    }

    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_DESTINATION = "destination"
        private const val EXTRA_FALLBACK = "fallback"
        private const val AUTH_URL = "https://mail.mtnirancell.ir/owa/auth.owa"
        private const val MAIL_ROOT = "https://mail.mtnirancell.ir/owa/#path=/mail"
        private const val CALENDAR_ROOT = "https://mail.mtnirancell.ir/owa/#path=/calendar"
        private const val ANDROID_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36"

        fun mailIntent(context: Context, itemId: String): Intent {
            val id = encode(itemId)
            val destination = "https://mail.mtnirancell.ir/owa/?ItemID=$id&exvsurl=1&viewmodel=ReadMessageItem"
            return Intent(context, WebMailActivity::class.java)
                .putExtra(EXTRA_DESTINATION, destination)
                .putExtra(EXTRA_FALLBACK, MAIL_ROOT)
        }

        fun meetingIntent(context: Context, itemId: String): Intent {
            val id = encode(itemId)
            val destination = "https://mail.mtnirancell.ir/owa/?itemid=$id&exvsurl=1&path=/calendar/item"
            return Intent(context, WebMailActivity::class.java)
                .putExtra(EXTRA_DESTINATION, destination)
                .putExtra(EXTRA_FALLBACK, CALENDAR_ROOT)
        }

        private fun formEncode(values: Map<String, String>) = values.entries.joinToString("&") {
            "${encode(it.key)}=${encode(it.value)}"
        }

        private fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.toString())
    }
}
