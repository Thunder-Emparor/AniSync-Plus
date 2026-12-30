package eu.kanade.tachiyomi.ui.webview

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * Compatibility entry point for Mihon extensions opening WebViewActivity for login/challenges.
 */
class WebViewActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent?.getStringExtra(URL_KEY)
        if (!url.isNullOrBlank()) {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        }
        finish()
    }

    private companion object {
        const val URL_KEY = "url_key"
    }
}
