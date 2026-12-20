package com.eumeter.look

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.eumeter.common.EuApps

/** [EuOthers] on a phone: the family apps Android has here (each is named in eu-seam's queries, so no permission is needed). */
internal object EuOthersPhone {
    private const val LAST = "last"

    fun bind(context: Context) {
        val app = context.applicationContext
        val others = { EuApps.ALL.filter { a -> a.androidPackage != null && a.androidPackage != app.packageName && launch(app, a.androidPackage!!) != null } }
        EuOthers.any = { others().isNotEmpty() }
        EuOthers.list = {
            val prefs = app.getSharedPreferences("eu-others", Context.MODE_PRIVATE)
            val last = prefs.getString(LAST, "").orEmpty().split(',').filter { it.isNotBlank() }
            val here = others()
            (last.mapNotNull { n -> here.firstOrNull { it.name == n } } + here).distinct().map { a ->
                EuOther(a.name, icon(app, a.androidPackage!!)) {
                    prefs.edit().putString(LAST, (listOf(a.name) + last.filter { it != a.name }).joinToString(",")).apply()
                    launch(app, a.androidPackage!!)?.let { runCatching { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                }
            }
        }
    }

    private fun launch(context: Context, pkg: String): Intent? = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()

    private fun icon(context: Context, pkg: String): ImageBitmap? = runCatching {
        val px = (24 * context.resources.displayMetrics.density).toInt().coerceAtLeast(24)
        val d = context.packageManager.getApplicationIcon(pkg)
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, px, px); d.draw(Canvas(b))
        b.asImageBitmap()
    }.getOrNull()
}
