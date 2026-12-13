package com.eumeter.eutube.phone.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import com.eumeter.eutube.phone.R

/** The family look in plain Views: warm dark grounds, amber for what can be pressed, warm off-white text. */
internal object Look {
    fun color(context: Context, id: Int): Int = context.resources.getColor(id, context.theme)
    fun dp(context: Context, value: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).toInt()
    fun dp(context: Context, value: Int): Int = dp(context, value.toFloat())

    fun rounded(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius; if (stroke > 0) setStroke(stroke, strokeColor) }

    fun text(context: Context, sp: Float, colorId: Int = R.color.eutubephone_text, lines: Int = 0): TextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color(context, colorId))
        if (lines > 0) { maxLines = lines; ellipsize = android.text.TextUtils.TruncateAt.END }
    }

    /** A 48dp icon button: the finger's size, the family's ripple. */
    fun icon(context: Context, drawable: Int, description: Int, tint: Int = R.color.eutubephone_text, onClick: () -> Unit): ImageButton = ImageButton(context).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList.valueOf(color(context, tint))
        scaleType = ImageView.ScaleType.CENTER
        background = RippleDrawable(ColorStateList.valueOf(color(context, R.color.eutubephone_overlay)), null, rounded(-1, dp(context, 24).toFloat()))
        contentDescription = context.getString(description)
        layoutParams = ViewGroup.LayoutParams(dp(context, 48), dp(context, 48))
        setOnClickListener { onClick() }
    }

    /** A tonal button (the family's default weight). */
    fun button(context: Context, label: CharSequence, onClick: () -> Unit): TextView = text(context, 15f).apply {
        text = label
        gravity = Gravity.CENTER
        minHeight = dp(context, 48)
        setPadding(dp(context, 20), 0, dp(context, 20), 0)
        background = RippleDrawable(ColorStateList.valueOf(color(context, R.color.eutubephone_amber_dim)), rounded(color(context, R.color.eutubephone_overlay), dp(context, 24).toFloat()), null)
        setOnClickListener { onClick() }
    }

    /** A chip: amber when it is the one chosen, an outlined pill otherwise. */
    fun chip(context: Context, label: CharSequence, on: Boolean, onClick: () -> Unit): TextView = text(context, 14f, if (on) R.color.eutubephone_ground else R.color.eutubephone_text).apply {
        text = label
        gravity = Gravity.CENTER
        maxLines = 1
        minHeight = dp(context, 36)
        setPadding(dp(context, 14), 0, dp(context, 14), 0)
        background = if (on) rounded(color(context, R.color.eutubephone_amber), dp(context, 18).toFloat())
        else rounded(color(context, R.color.eutubephone_raised), dp(context, 18).toFloat(), dp(context, 1), color(context, R.color.eutubephone_outline))
        isSelected = on
        setOnClickListener { onClick() }
    }

    /** A one-line field in the family's tones. */
    fun field(context: Context, hint: CharSequence, inputType: Int): android.widget.EditText = android.widget.EditText(context).apply {
        this.hint = hint
        setSingleLine()
        this.inputType = inputType
        setTextColor(color(context, R.color.eutubephone_text))
        setHintTextColor(color(context, R.color.eutubephone_text_muted))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        minHeight = dp(context, 48)
    }

    /**
     * An address handed to whatever the person uses for addresses: their default, or the system's
     * chooser when they have none. No app is named, the family's included.
     */
    fun openOutside(context: Context, address: String) {
        try {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(address)).addCategory(android.content.Intent.CATEGORY_BROWSABLE))
        } catch (e: Exception) {
            android.widget.Toast.makeText(context, R.string.eutubephone_no_app_for_address, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** A link handed to whatever the person shares with: always the system's own chooser, no app named. */
    fun share(context: Context, link: String, title: String?) {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link)
        if (!title.isNullOrBlank()) send.putExtra(android.content.Intent.EXTRA_SUBJECT, title)
        try {
            context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION))
        } catch (e: Exception) {
            android.widget.Toast.makeText(context, R.string.eutubephone_no_app_for_address, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun copy(context: Context, text: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)?.setPrimaryClip(android.content.ClipData.newPlainText("eutube", text))
        // Android 13 and later say "copied" themselves.
        if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, R.string.eutubephone_copied, android.widget.Toast.LENGTH_SHORT).show()
    }

    /** A screen of our own opened from another: not the person leaving, so a playing video does not shrink to a small window for it. */
    fun go(context: Context, intent: android.content.Intent) = context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION))

    fun View.show(visible: Boolean) { visibility = if (visible) View.VISIBLE else View.GONE }
}
