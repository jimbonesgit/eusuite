package com.eumeter.eutube.phone.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.ui.Look.show
import kotlin.math.abs

/**
 * The family's Undo after a change to home's arrangement (docs/FAMILY_UI.md §14): a pill at the
 * bottom of [activity] for about ten seconds, over the board and after Done alike. A tap takes the
 * last change back, and the one before it if tapped again; swiped sideways it goes. [back] is
 * given the arrangement as it was (core/Arrangement.now).
 */
@SuppressLint("ClickableViewAccessibility")
internal class UndoChip(private val activity: Activity, private val back: (String) -> Unit) {
    private val steps = ArrayList<String>()
    private val main = Handler(Looper.getMainLooper())
    private val gone = Runnable { forget() }
    private val view: TextView = Look.text(activity, 14f).apply {
        setText(R.string.eutubephone_undo)
        gravity = Gravity.CENTER
        minHeight = dp(48); minWidth = dp(88)
        setPadding(dp(20), 0, dp(20), 0)
        background = Look.rounded(Look.color(context, R.color.eutubephone_overlay), dp(24).toFloat(), dp(1), Look.color(context, R.color.eutubephone_outline))
        elevation = dp(6).toFloat()
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setOnClickListener { take() }
        show(false)
    }

    init {
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        var from = 0f
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> from = event.rawX
                MotionEvent.ACTION_MOVE -> (event.rawX - from).let { if (abs(it) > slop) v.translationX = it }
                MotionEvent.ACTION_UP -> when { v.translationX == 0f -> v.performClick(); abs(v.translationX) > dp(80) -> forget(); else -> v.translationX = 0f }
                MotionEvent.ACTION_CANCEL -> v.translationX = 0f
            }
            true
        }
        activity.addContentView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private fun dp(value: Int) = Look.dp(activity, value)

    /** A change was made; [was] is the arrangement before it. */
    fun offer(was: String) { steps += was; standOn() }

    /** Nothing to take back any more. */
    fun forget() { main.removeCallbacks(gone); steps.clear(); view.show(false) }

    private fun take() {
        val was = steps.removeLastOrNull() ?: return
        back(was)
        if (steps.isEmpty()) forget() else standOn()
    }

    private fun standOn() {
        main.removeCallbacks(gone); main.postDelayed(gone, LIFE_MS)
        // Clear of the system's bar, as the page it stands over is.
        @Suppress("DEPRECATION")
        val bar = if (Build.VERSION.SDK_INT >= 23) view.rootWindowInsets?.systemWindowInsetBottom ?: 0 else 0
        view.layoutParams = (view.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = dp(24) + bar }
        view.translationX = 0f
        view.show(true); view.bringToFront()
    }

    private companion object { const val LIFE_MS = 10_000L }
}
