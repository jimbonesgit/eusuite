package com.eumeter.euweather

import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import com.eumeter.euweather.core.OpenMeteo
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * A DEBUG BUILD ONLY: every request euweather would make is answered by a stand-in on the test computer instead
 * (euweather/tests/standin.py, made-up weather and made-up towns), and back:
 *   adb shell am broadcast -n com.eumeter.euweather/.TestWeather --es url http://10.0.2.2:<port>
 *   adb shell am broadcast -n com.eumeter.euweather/.TestWeather            (back to the real services)
 * Only the emulator's name for its own computer is taken (10.0.2.2); anything else is refused and the real services
 * stay. The stand-in is handed the whole address that was about to be asked (?u=…), so what the phone asks can be
 * read there to the letter. With the stand-in stopped the phone has "no connection", as with none.
 */
class TestWeather : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val url = intent.getStringExtra("url")?.trimEnd('/')?.takeIf { it.startsWith(HOST) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply { if (url == null) remove(KEY) else putString(KEY, url) }.commit()
        use(url)
        resultData = url ?: "the real services"
    }

    companion object {
        const val HOST = "http://10.0.2.2:"
        const val PREFS = "test_weather"
        const val KEY = "url"

        fun use(base: String?) {
            OpenMeteo.standIn = if (base == null) null else { asked -> fetch(base + "/?u=" + URLEncoder.encode(asked, "UTF-8")) }
        }

        private fun fetch(url: String): ByteArray {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 4_000
                c.readTimeout = 30_000
                val code = c.responseCode
                val body = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
                if (code !in 200..299) throw IllegalStateException("The weather service answered $code")
                return body
            } finally {
                c.disconnect()
            }
        }
    }
}

/** Runs before anything of the app when its process starts: the stand-in chosen last time is in place again. */
class TestWeatherStart : ContentProvider() {
    override fun onCreate(): Boolean {
        val url = context?.getSharedPreferences(TestWeather.PREFS, Context.MODE_PRIVATE)?.getString(TestWeather.KEY, null)
        TestWeather.use(url?.takeIf { it.startsWith(TestWeather.HOST) })
        return true
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
