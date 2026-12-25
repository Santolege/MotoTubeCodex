package com.mototube.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.mototube.app.data.LocalStore
import com.mototube.app.data.YouTubeApi

class MotoTubeApp : Application() {
    lateinit var api: YouTubeApi
        private set
    lateinit var store: LocalStore
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.mototube.app.stream.TlsWriteGuard.install()
        val savedLang = getSharedPreferences("MotoTube_prefs", MODE_PRIVATE).getString("app_lang", "") ?: ""
        if (savedLang.isNotBlank()) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(savedLang))
        }
        api = YouTubeApi(this, cacheDir)
        store = LocalStore(this)
        kotlin.concurrent.thread(name = "preferences-migration") {
            com.mototube.app.data.AuthManager.getCookie(this)
            store.getStreamProfile()
            // Prune stale temporary test stream recordings so Android Go storage stays clean
            runCatching {
                val clips = cacheDir.listFiles { f -> f.isFile && f.name.startsWith("test_stream_") && f.name.endsWith(".mp4") }
                if (clips != null && clips.size > 2) {
                    clips.sortedByDescending { it.lastModified() }.drop(2).forEach { it.delete() }
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { com.bumptech.glide.Glide.get(this).trimMemory(level) }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { com.bumptech.glide.Glide.get(this).clearMemory() }
    }

    companion object {
        lateinit var instance: MotoTubeApp
            private set
    }
}
