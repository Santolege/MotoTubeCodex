package com.mototube.app.data

import android.content.Context
import android.webkit.CookieManager
import java.security.MessageDigest

object AuthManager {
    private const val PREFS = "MotoTube_auth"
    private const val KEY_COOKIE = "yt_cookie"
    private const val KEY_LOGGED_IN = "is_logged_in"

    fun isLoggedIn(context: Context): Boolean {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getBoolean(KEY_LOGGED_IN, false) && !getCookie(context).isNullOrBlank()
    }

    fun getCookie(context: Context): String? {
        return Vault.read(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), KEY_COOKIE)
    }

    fun saveCookie(context: Context, cookie: String) {
        val hasSession = cookie.contains("SAPISID=") || cookie.contains("__Secure-3PAPISID=")
        if (!Vault.write(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), KEY_COOKIE, cookie) {
            putBoolean(KEY_LOGGED_IN, hasSession)
        }) android.widget.Toast.makeText(context, "Не удалось сохранить данные входа", 1).show()
    }

    fun logout(context: Context) {
        Vault.clear(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies { cm.flush() }
        }
    }

    fun buildSapisidHash(cookie: String, origin: String = "https://www.youtube.com"): String? {
        val sapisid = extractCookieValue(cookie, "SAPISID")
            ?: extractCookieValue(cookie, "__Secure-3PAPISID")
            ?: return null
        val ts = System.currentTimeMillis() / 1000L
        val input = "$ts $sapisid $origin"
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${ts}_$hex"
    }

    private fun extractCookieValue(cookie: String, name: String): String? {
        return cookie.split(";")
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter("=")
            ?.takeIf { it.isNotBlank() }
    }
}
