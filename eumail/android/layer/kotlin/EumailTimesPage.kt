package com.fsck.k9.ui.messageview

import android.app.ActivityManager
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.util.TypedValue
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import com.fsck.k9.mail.EumailTimes
import com.fsck.k9.ui.R
import com.google.android.material.button.MaterialButton
import java.io.File

/**
 * eumail (layer file; docs/EUMAIL.md §29): the page that shows how long searching, opening a found mail and translating took
 * on this phone ([EumailTimes]), to be read and copied. Settings › Display › Message view › "How long searching and
 * translating took".
 */
internal object EumailTimesPage {
    /** Called as the mail screen opens and before a translation: where the times are kept, and what the phone is doing. */
    fun ready(context: Context) {
        val app = context.applicationContext
        EumailTimes.keepIn(File(app.filesDir, "eumail-times.txt"))
        EumailTimes.state = { runCatching { state(app) }.getOrDefault("") }
    }

    private fun state(app: Context): String {
        val net = app.getSystemService(ConnectivityManager::class.java)
        val can = net?.getNetworkCapabilities(net.activeNetwork)
        val kind = when {
            can == null -> "no network"
            can.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            can.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            can.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "a cable"
            else -> "another network"
        }
        val power = app.getSystemService(PowerManager::class.java)
        val me = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        return listOfNotNull(
            kind,
            "through a VPN".takeIf { can?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true },
            "the network answers nothing".takeIf { can != null && !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) },
            "battery saver".takeIf { power?.isPowerSaveMode == true },
            "the phone is idle".takeIf { power?.isDeviceIdleMode == true },
            if (me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) "eumail in front" else "eumail behind",
        ).joinToString(", ")
    }

    /** What kind of phone this is, for whoever reads the figures. */
    private fun phone(context: Context): String {
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val view = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull() else null
        val app = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        return "eumail ${app ?: "?"}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.firstOrNull()}, " +
            "${Runtime.getRuntime().availableProcessors()} cores, ${(memory.totalMem + 500_000_000) / 1_000_000_000} GB, web view ${view ?: "?"}"
    }

    fun settings(group: PreferenceCategory) {
        group.addPreference(
            Preference(group.context).apply {
                key = "eumail_times"
                isPersistent = false
                isIconSpaceReserved = false
                setTitle(R.string.eumail_times)
                setSummary(R.string.eumail_times_about)
                onPreferenceClickListener = Preference.OnPreferenceClickListener { show(group.context); true }
            },
        )
    }

    private fun show(context: Context) {
        ready(context)
        val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt() }
        val text = EumailTimes.text()
        val all = phone(context) + "\n\n" + text.ifEmpty { context.getString(R.string.eumail_times_none) }
        fun words(t: CharSequence, size: Float) = TextView(context).apply {
            this.text = t
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            TypedValue().let { if (context.theme.resolveAttribute(android.R.attr.textColorPrimary, it, true)) setTextColor(if (it.resourceId != 0) context.getColor(it.resourceId) else it.data) }
            setTextIsSelectable(true)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            fitsSystemWindows = true
        }
        val page = Dialog(context, com.google.android.material.R.style.ThemeOverlay_Material3_Dialog)
        box.addView(words(context.getString(R.string.eumail_times), 20f))
        box.addView(words(context.getString(R.string.eumail_times_page), 14f).apply { setPadding(0, dp(8), 0, dp(8)) })
        box.addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonTonalStyle).apply {
                setText(R.string.eumail_times_copy)
                isAllCaps = false
                setOnClickListener {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("eumail", all))
                    setText(R.string.eumail_times_copied)
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        box.addView(ScrollView(context).apply { addView(words(all, 12f)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        page.setContentView(box, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        page.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        page.show()
    }
}
