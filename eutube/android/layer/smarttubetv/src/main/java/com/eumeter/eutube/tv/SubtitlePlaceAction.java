package com.eumeter.eutube.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.leanback.widget.Action;

import com.eumeter.eutube.subtitles.SubtitlePlace;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * eutube: THE BUTTON THAT MOVES THE SUBTITLES, beside the player's subtitles on/off button (Jim, 2026-12-14:
 * subtitles standing over a video's own captions). One press takes them to the next place: where the person set
 * them, the top, the bottom (com.eumeter.eutube.subtitles.SubtitlePlace has the rules). The press sets SmartTube's
 * OWN setting ("Subtitle bottom shift", the list under a long press on the subtitles button and in Settings) to
 * the next of those, exactly as picking it in that list does: SmartTube saves it, draws the subtitles there at
 * once and shows it chosen in its list. A short message says which place it is. Ours is only the memory of where
 * the person had them before the first press (a small preference file of our own), so one more press goes back.
 *
 * Laid by eutube/android/apply.py, which adds one line to VideoPlayerGlue's secondary row and one to its click.
 */
public class SubtitlePlaceAction extends Action {
    public SubtitlePlaceAction(Context context) {
        super(R.id.action_eutube_subtitle_place);
        setIcon(new Icon(context.getResources().getDisplayMetrics().density));
        setLabel1(context.getString(R.string.eutube_subtitle_place));
    }

    /** The glue's click: true when it was this button, and the subtitles have moved. */
    public static boolean clicked(Context context, Action action) {
        if (!(action instanceof SubtitlePlaceAction)) {
            return false;
        }
        PlayerData data = PlayerData.instance(context);
        android.content.SharedPreferences kept = context.getSharedPreferences("eutube_subtitle_place", Context.MODE_PRIVATE);
        SubtitlePlace.Turn turn = SubtitlePlace.INSTANCE.turn(data.getSubtitlePosition(), kept.getFloat("yours", Float.NaN));
        kept.edit().putFloat("yours", turn.getYours()).apply();
        // SmartTube's own setter, as its list calls it: saved, and its SubtitleManager lays the subtitles out again
        data.setSubtitlePosition(turn.getPlace());
        SubtitlePlace.Stop stop = turn.getStop();
        int words = stop == SubtitlePlace.Stop.TOP ? R.string.eutube_subtitle_place_top
                : stop == SubtitlePlace.Stop.BOTTOM ? R.string.eutube_subtitle_place_bottom
                : R.string.eutube_subtitle_place_yours;
        MessageHelpers.showMessage(context, context.getString(words));
        return true;
    }

    /**
     * The button's picture, drawn here in the weight and tone of the row's other icons (leanback's are 32dp, #EEEEEE):
     * a screen in outline, a line of subtitles in it, and an arrow up and down beside the line.
     */
    private static final class Icon extends Drawable {
        private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int mSize;

        Icon(float density) {
            mSize = Math.round(32 * density);
            mLine.setColor(0xFFEEEEEE);
            mLine.setStyle(Paint.Style.STROKE);
            mLine.setStrokeCap(Paint.Cap.ROUND);
            mLine.setStrokeJoin(Paint.Join.ROUND);
            mFill.setColor(0xFFEEEEEE);
            mFill.setStyle(Paint.Style.FILL);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width(), h = getBounds().height();
            float u = Math.min(w, h) / 32f;
            canvas.save();
            canvas.translate(getBounds().left + (w - 32 * u) / 2f, getBounds().top + (h - 32 * u) / 2f);
            mLine.setStrokeWidth(2.4f * u);
            // the screen
            canvas.drawRoundRect(new RectF(4 * u, 7 * u, 28 * u, 25 * u), 2.5f * u, 2.5f * u, mLine);
            // a line of subtitles
            mLine.setStrokeWidth(2.6f * u);
            canvas.drawLine(8.5f * u, 16 * u, 17 * u, 16 * u, mLine);
            // up and down
            Path arrows = new Path();
            arrows.moveTo(22.5f * u, 10.5f * u); arrows.lineTo(25.5f * u, 14.2f * u); arrows.lineTo(19.5f * u, 14.2f * u); arrows.close();
            arrows.moveTo(22.5f * u, 21.5f * u); arrows.lineTo(25.5f * u, 17.8f * u); arrows.lineTo(19.5f * u, 17.8f * u); arrows.close();
            canvas.drawPath(arrows, mFill);
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return mSize; }
        @Override public int getIntrinsicHeight() { return mSize; }
        @Override public void setAlpha(int alpha) { mLine.setAlpha(alpha); mFill.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { mLine.setColorFilter(filter); mFill.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
