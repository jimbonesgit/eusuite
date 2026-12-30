package com.eumeter.eutube.errors;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;

import java.util.ArrayList;
import java.util.List;

/** eutube: "Playback errors" in the TV's Settings, About: the kept list as one long text that scrolls, and what to do with it. */
public final class ErrorsPage {
    private ErrorsPage() {}

    public static void append(final Context context, AppDialogPresenter settings) {
        final String page = ErrorStore.page(context);
        boolean none = page.isEmpty();
        settings.appendLongTextCategory(context.getString(R.string.eutube_errors_title),
                UiOptionItem.from(none ? context.getString(R.string.eutube_errors_none) : context.getString(R.string.eutube_errors_note) + "\n\n" + noLinks(page)));
        if (none) return;
        List<OptionItem> with = new ArrayList<>();
        with.add(UiOptionItem.from(context.getString(R.string.eutube_errors_copy), option -> {
            copy(context, page);
            MessageHelpers.showMessage(context, context.getString(R.string.eutube_errors_copied));
        }));
        with.add(UiOptionItem.from(context.getString(R.string.eutube_errors_clear), option -> {
            ErrorStore.forget(context);
            MessageHelpers.showMessage(context, context.getString(R.string.eutube_errors_cleared));
        }));
        settings.appendStringsCategory(context.getString(R.string.eutube_errors_with), with);
    }

    /** SmartTube's long text makes a link of every "java.net" and 18:51 in it; a space of no width after each stops that. Only what is shown: what is copied is plain. */
    private static String noLinks(String text) { return text.replaceAll("([.:])(?=\\S)", "$1\u200B"); }

    public static void copy(Context context, String text) {
        try {
            ClipboardManager board = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (board != null) board.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.eutube_errors_title), text));
        } catch (RuntimeException e) { /* a TV without a clipboard */ }
    }
}
