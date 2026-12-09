/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.openlist

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.databinding.OpenListGuideActivityBinding
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs

/**
 * Shows the official OpenList "add storage" guide for one driver, loaded from
 * https://doc.oplist.org.cn/ so the content stays up to date.
 */
class OpenListGuideActivity : AppActivity() {
    private val args by args<Args>()

    private lateinit var binding: OpenListGuideActivityBinding

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = OpenListGuideActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.open_list_guide_title, args.title)

        binding.webView.contentDescription = getString(R.string.open_list_guide_title, args.title)
        binding.webView.settings.javaScriptEnabled = true
        binding.webView.settings.domStorageEnabled = true
        binding.webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            override fun onPageFinished(view: WebView?, url: String?) {
                binding.progress.visibility = View.GONE
            }
        }
        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.progress.visibility =
                    if (newProgress < 100) View.VISIBLE else View.GONE
            }
        }
        if (savedInstanceState == null) {
            binding.webView.loadUrl(args.url)
        } else {
            binding.webView.restoreState(savedInstanceState)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        binding.webView.saveState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (binding.webView.canGoBack()) {
            binding.webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    @Parcelize
    class Args(
        val url: String,
        val title: String
    ) : ParcelableArgs
}

/** Opens the official guide for the given driver. */
fun openDriverGuide(activity: android.app.Activity, driver: String, title: String) {
    val url = OpenListDocs.guideUrl(driver)
    activity.startActivity(
        OpenListGuideActivity::class.createIntent()
            .putArgs(OpenListGuideActivity.Args(url, title))
    )
}
