package com.muify.app.cloud

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Opens account verification URLs in the system browser (device-link sign-in). */
fun interface BrowserLauncher {
    fun open(url: String): Boolean

    companion object {
        val NoOp = BrowserLauncher { false }
    }
}

class AndroidBrowserLauncher(
    context: Context,
) : BrowserLauncher {
    private val appContext = context.applicationContext

    override fun open(url: String): Boolean {
        val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") return false
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
