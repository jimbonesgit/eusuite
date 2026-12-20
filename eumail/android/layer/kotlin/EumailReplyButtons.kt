package com.fsck.k9.view

import android.view.View
import android.widget.ImageView
import androidx.appcompat.widget.TooltipCompat
import androidx.constraintlayout.widget.ConstraintLayout
import app.k9mail.core.ui.legacy.designsystem.atom.icon.Icons
import com.fsck.k9.ui.R

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy; docs/EUMAIL.md §17; Jim,
 * 2026-12-08: "the reply and reply all buttons should be visible side by side both are equally important
 * shouldnt prioritize one").
 *
 * Upstream's message header has ONE reply button; when a mail has several recipients a tap on it opens a sheet
 * asking "Reply or Reply all", and with one recipient Reply all is not offered anywhere. Here a second button of
 * exactly the first one's size, padding and touch feedback stands to its right: Reply · Reply all, on every mail
 * that can be answered, each doing its thing at once (no sheet between). Upstream's ⋮ menu stays as it is.
 */
internal object EumailReplyButtons {
    fun interface Click {
        fun onMenuItemClick(itemId: Int)
    }

    private val tag = R.id.eumail_reply_all

    /** Patch "Reply all beside Reply" (MessageHeader.onFinishInflate): adds the second button after [reply]. */
    @JvmStatic
    fun attach(reply: ImageView, click: Click) {
        val row = reply.parent as? ConstraintLayout ?: return
        val replyParams = reply.layoutParams as? ConstraintLayout.LayoutParams ?: return
        if (reply.getTag(tag) != null) return

        val all = ImageView(reply.context)
        all.id = View.generateViewId()
        all.setImageResource(Icons.Outlined.ReplyAll)
        all.setPadding(reply.paddingLeft, reply.paddingTop, reply.paddingRight, reply.paddingBottom)
        all.background = reply.background?.constantState?.newDrawable()?.mutate()
        val name = reply.context.getString(R.string.reply_all_action)
        all.contentDescription = name
        TooltipCompat.setTooltipText(all, name)
        all.setOnClickListener { click.onMenuItemClick(R.id.reply_all) }
        all.visibility = reply.visibility

        // The new button takes the first one's place (same box, same anchors); the first moves one place left.
        // Params of its own, never ConstraintLayout's copy of the first one's: that copy carries the first view's
        // own place in the layout (its ConstraintWidget) along, and the two buttons stood exactly on each other,
        // Reply hidden under Reply all (seen on an emulator, 2026-12-20).
        val place = ConstraintLayout.LayoutParams(replyParams.width, replyParams.height)
        place.endToStart = replyParams.endToStart
        place.endToEnd = replyParams.endToEnd
        place.topToTop = replyParams.topToTop
        place.bottomToBottom = replyParams.bottomToBottom
        place.setMargins(replyParams.leftMargin, replyParams.topMargin, replyParams.rightMargin, replyParams.bottomMargin)
        place.marginStart = replyParams.marginStart
        place.marginEnd = replyParams.marginEnd
        row.addView(all, place)
        replyParams.endToStart = all.id
        reply.layoutParams = replyParams
        reply.setTag(tag, all)
    }

    /** Patch "both or neither" (MessageHeader.setReplyActions): Reply all is there whenever Reply is. */
    @JvmStatic
    fun show(reply: ImageView) {
        (reply.getTag(tag) as? View)?.visibility = reply.visibility
    }
}
