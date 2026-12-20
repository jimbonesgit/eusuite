package com.eumeter.eusync.desktop

import com.eumeter.eusync.core.DriveRest
import com.eumeter.eusync.core.Unretryable
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Drive on desktop, done "proper" (Jim): Google's standard LOOPBACK OAuth
 * for installed apps — the browser opens Google's consent page, Google
 * redirects to http://127.0.0.1:<port>, and we exchange the code for a
 * refresh token. Needs a DESKTOP-type OAuth client (id + secret) from the
 * same Cloud project as the Android one — see eusync/README.md.
 */
/**
 * The stored refresh token no longer works: Google revoked or expired it.
 * Real causes seen: access removed at myaccount.google.com/permissions, a
 * password change — and, until the OAuth consent screen is published to
 * Production, Google expiring every Testing-status refresh token after
 * 7 days. Retrying cannot fix any of these — [Unretryable] carries it past
 * DriveRest's backoff loop untouched; reconnecting fixes all of them, so
 * the message says exactly that instead of Google's raw JSON.
 */
class ReconnectNeeded(message: String) : Unretryable(message)

object DriveAuth {

    private val http = OkHttpClient()
    private const val TOKEN_URL = "https://oauth2.googleapis.com/token"

    /** Runs the browser consent flow; returns the refresh token. Blocks the
     *  calling (IO) thread until the redirect arrives or [timeoutMs] passes. */
    fun authorize(clientId: String, clientSecret: String, timeoutMs: Int = 180_000): String {
        ServerSocket(0).use { server ->
            server.soTimeout = timeoutMs
            val redirect = "http://127.0.0.1:${server.localPort}"
            val url = "https://accounts.google.com/o/oauth2/v2/auth" +
                "?client_id=" + URLEncoder.encode(clientId, "UTF-8") +
                "&redirect_uri=" + URLEncoder.encode(redirect, "UTF-8") +
                "&response_type=code" +
                "&scope=" + URLEncoder.encode(DriveRest.DRIVE_SCOPE, "UTF-8") +
                "&access_type=offline&prompt=consent"
            browse(url)

            val code = server.accept().use { sock ->
                val line = sock.getInputStream().bufferedReader().readLine() ?: ""
                val q = line.substringAfter("GET /", "").substringBefore(" ")
                val params = q.substringAfter("?", "").split("&").associate {
                    it.substringBefore("=") to URLDecoder.decode(it.substringAfter("=", ""), "UTF-8")
                }
                val body = "<html><body style=\"font-family:sans-serif;background:#0d0a08;" +
                    "color:#f2e8dc\"><h2>eusync is connected.</h2>You can close this tab.</body></html>"
                sock.getOutputStream().write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n$body").toByteArray(),
                )
                params["code"] ?: throw IOException(
                    "Google returned no code (${params["error"] ?: "cancelled"})",
                )
            }

            val resp = http.newCall(
                Request.Builder().url(TOKEN_URL).post(
                    FormBody.Builder()
                        .add("client_id", clientId)
                        .add("client_secret", clientSecret)
                        .add("code", code)
                        .add("grant_type", "authorization_code")
                        .add("redirect_uri", redirect)
                        .build(),
                ).build(),
            ).execute()
            resp.use {
                val json = JSONObject(it.body?.string() ?: "{}")
                if (!it.isSuccessful) throw IOException("token exchange failed: $json")
                return json.optString("refresh_token").takeIf { t -> t.isNotBlank() }
                    ?: throw IOException("Google sent no refresh token — remove the app at " +
                        "myaccount.google.com/permissions and connect again")
            }
        }
    }

    private var cachedToken: String? = null
    private var cachedUntil: Long = 0L

    /** Access token from the stored refresh token, cached until expiry. */
    @Synchronized
    fun accessToken(clientId: String, clientSecret: String, refreshToken: String): String {
        cachedToken?.takeIf { System.currentTimeMillis() < cachedUntil }?.let { return it }
        val resp = http.newCall(
            Request.Builder().url(TOKEN_URL).post(
                FormBody.Builder()
                    .add("client_id", clientId)
                    .add("client_secret", clientSecret)
                    .add("refresh_token", refreshToken)
                    .add("grant_type", "refresh_token")
                    .build(),
            ).build(),
        ).execute()
        resp.use {
            val json = JSONObject(it.body?.string() ?: "{}")
            if (!it.isSuccessful) {
                if (json.optString("error") == "invalid_grant") {
                    throw ReconnectNeeded(
                        "Google has signed this computer out of Drive " +
                            "(token expired or revoked). Open eusync's window: " +
                            "Settings → Names and places → Google Drive → Sign in again.",
                    )
                }
                throw IOException("token refresh failed: $json")
            }
            val token = json.getString("access_token")
            cachedToken = token
            cachedUntil = System.currentTimeMillis() +
                (json.optLong("expires_in", 3600) - 60) * 1000
            return token
        }
    }

    @Synchronized
    fun invalidate() {
        cachedToken = null
        cachedUntil = 0L
    }

    private fun browse(url: String) {
        // xdg-open first (works headless of AWT), Desktop.browse as fallback.
        runCatching { ProcessBuilder("xdg-open", url).start() }.onFailure {
            runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        }
    }
}
