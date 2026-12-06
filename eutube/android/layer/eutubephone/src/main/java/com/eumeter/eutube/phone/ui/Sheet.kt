package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import com.eumeter.eutube.phone.R

/**
 * A sheet from the bottom edge: a short title and rows a finger's height each. A row either leads
 * on (its present value at its end, muted) or is one of a set to choose from (the chosen one in
 * amber). Long lists scroll; the sheet never grows past the screen.
 */
internal object Sheet {
    class Row(val label: CharSequence, val value: CharSequence? = null, val chosen: Boolean = false, val onClick: () -> Unit)

    fun show(activity: Activity, title: CharSequence, rows: List<Row>): Dialog {
        val dialog = Dialog(activity, R.style.Eutube_Phone_Sheet)
        val radius = Look.dp(activity, 16).toFloat()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(Look.color(activity, R.color.eutubephone_surface)); cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f) }
            setPadding(0, Look.dp(activity, 8), 0, Look.dp(activity, 8))
        }
        box.addView(Look.text(activity, 14f, R.color.eutubephone_text_muted).apply {
            text = title
            setPadding(Look.dp(activity, 20), Look.dp(activity, 10), Look.dp(activity, 20), Look.dp(activity, 6))
        })
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for (row in rows) {
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Look.dp(activity, 48)
                setPadding(Look.dp(activity, 20), Look.dp(activity, 6), Look.dp(activity, 20), Look.dp(activity, 6))
                background = RippleDrawable(ColorStateList.valueOf(Look.color(activity, R.color.eutubephone_overlay)), null, GradientDrawable().apply { setColor(-1) })
                isClickable = true; isFocusable = true
                setOnClickListener { dialog.dismiss(); row.onClick() }
            }
            line.addView(Look.text(activity, 16f, if (row.chosen) R.color.eutubephone_amber else R.color.eutubephone_text).apply {
                text = row.label
                if (row.chosen) { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); isSelected = true }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (!row.value.isNullOrEmpty()) line.addView(Look.text(activity, 14f, R.color.eutubephone_text_muted, lines = 1).apply { text = row.value },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = Look.dp(activity, 16) })
            list.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        box.addView(ScrollView(activity).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        dialog.setContentView(box)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.let { window ->
            // The whole width on a phone held upright; a phone's width, centred, on anything wider.
            val screen = activity.resources.displayMetrics.widthPixels
            window.setLayout(minOf(screen, Look.dp(activity, 480)), WindowManager.LayoutParams.WRAP_CONTENT)
            window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        }
        dialog.show()
        return dialog
    }
}
