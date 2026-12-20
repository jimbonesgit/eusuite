package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Accounts
import com.eumeter.eutube.phone.core.SignInModel
import com.eumeter.eutube.phone.core.SignInState
import com.eumeter.eutube.phone.data.SmartTubeAccounts
import com.eumeter.eutube.phone.ui.Look.show

/**
 * Signing in, on a phone. It is SmartTube's own sign-in (the account is theirs to keep and is the
 * TV face's too): YouTube gives a code, the person enters it on YouTube's page in their own
 * browser, and this screen waits. Every rule is core/SignInModel; this only draws its state.
 * Nothing is asked of the service until "Get a code" is pressed, and the wait ends with the screen.
 */
class PhoneSignInActivity : Activity() {
    private lateinit var model: SignInModel
    private lateinit var what: TextView
    private lateinit var spinner: ProgressBar
    private lateinit var code: TextView
    private lateinit var start: TextView
    private lateinit var copy: TextView
    private lateinit var page: TextView
    private lateinit var cancel: TextView
    private lateinit var out: TextView
    private lateinit var done: TextView

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(build())
        model = SignInModel(accountsOverride ?: SmartTubeAccounts(this), ::draw)
        draw(model.state)
    }

    private fun dp(value: Int) = Look.dp(this, value)

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, dp(16), 0) }
        top.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        top.addView(Look.text(this, 20f).apply { setText(R.string.eutubephone_account); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(32)) }
        fun below(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
        what = Look.text(this, 16f).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.2f) }
        body.addView(what, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        spinner = ProgressBar(this)
        body.addView(spinner, LinearLayout.LayoutParams(dp(32), dp(32)).apply { topMargin = dp(16) })
        code = Look.text(this, 34f).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); setTextIsSelectable(true) }
        body.addView(code, below(16))
        start = Look.button(this, getString(R.string.eutubephone_get_code)) { model.start() }
        body.addView(start, below(20))
        page = Look.button(this, getString(R.string.eutubephone_open_sign_in_page)) { Look.openOutside(this, SignInModel.ADDRESS) }
        body.addView(page, below(20))
        copy = Look.button(this, getString(R.string.eutubephone_copy_code)) { (model.state as? SignInState.Code)?.let { Look.copy(this, it.code) } }
        body.addView(copy, below(12))
        cancel = Look.button(this, getString(R.string.eutubephone_cancel)) { model.cancel() }
        body.addView(cancel, below(12))
        done = Look.button(this, getString(R.string.eutubephone_done)) { finish() }
        body.addView(done, below(20))
        out = Look.button(this, getString(R.string.eutubephone_sign_out)) {
            AlertDialog.Builder(this).setMessage(R.string.eutubephone_sign_out_ask)
                .setPositiveButton(R.string.eutubephone_sign_out) { _, _ -> model.signOut() }
                .setNegativeButton(R.string.eutubephone_cancel, null).show()
        }
        body.addView(out, below(12))
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun draw(state: SignInState) {
        val shown = SignInModel.ADDRESS.removePrefix("https://")
        spinner.show(state is SignInState.Asking)
        code.show(state is SignInState.Code)
        start.show(state is SignInState.SignedOut)
        page.show(state is SignInState.Code); copy.show(state is SignInState.Code)
        cancel.show(state is SignInState.Code || state is SignInState.Asking)
        out.show(state is SignInState.SignedIn); done.show(state is SignInState.SignedIn)
        when (state) {
            is SignInState.SignedOut -> {
                val how = getString(R.string.eutubephone_sign_in_how, shown)
                what.text = when {
                    state.failed == null -> how
                    state.failed.isBlank() -> getString(R.string.eutubephone_sign_in_not_done) + "\n\n" + how
                    else -> getString(R.string.eutubephone_sign_in_failed, state.failed) + "\n\n" + how
                }
                start.setText(if (state.failed == null) R.string.eutubephone_get_code else R.string.eutubephone_try_again)
            }
            SignInState.Asking -> what.setText(R.string.eutubephone_sign_in_asking)
            is SignInState.Code -> { what.text = getString(R.string.eutubephone_sign_in_enter, shown); code.text = state.code }
            is SignInState.SignedIn -> what.text = state.name?.let { getString(R.string.eutubephone_signed_in_as, it) } ?: getString(R.string.eutubephone_signed_in)
        }
    }

    override fun onDestroy() {
        if (::model.isInitialized) model.close()
        super.onDestroy()
    }

    companion object {
        /** A fake can be put here by a test or a preview; null = SmartTube's sign-in. */
        @JvmStatic var accountsOverride: Accounts? = null

        fun open(context: Context) = Look.go(context, Intent(context, PhoneSignInActivity::class.java))

        /** What an empty place says: why in plain words (core/Blank.kt), shared by home and a channel's page. */
        fun say(context: Context, blank: com.eumeter.eutube.phone.core.Blank, place: String): String = when (blank.why) {
            com.eumeter.eutube.phone.core.Why.OFFLINE -> context.getString(R.string.eutubephone_blank_offline)
            com.eumeter.eutube.phone.core.Why.HOME_SIGNED_OUT -> context.getString(R.string.eutubephone_blank_home_signed_out)
            com.eumeter.eutube.phone.core.Why.FOLLOWS_NOBODY -> context.getString(R.string.eutubephone_blank_follows_nobody)
            com.eumeter.eutube.phone.core.Why.HISTORY_SIGNED_OUT -> context.getString(R.string.eutubephone_blank_history_signed_out)
            com.eumeter.eutube.phone.core.Why.NOT_VIDEOS -> context.resources.getQuantityString(R.plurals.eutubephone_blank_not_videos, blank.leftOut, blank.leftOut)
            com.eumeter.eutube.phone.core.Why.NOTHING_CAME ->
                context.getString(if (com.eumeter.eutube.phone.core.Step.SIGN_IN in blank.steps) R.string.eutubephone_blank_nothing_signed_out else R.string.eutubephone_blank_nothing, place)
        }
    }
}
