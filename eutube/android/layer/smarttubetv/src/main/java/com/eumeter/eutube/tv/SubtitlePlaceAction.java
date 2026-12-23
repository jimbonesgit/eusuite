package com.eumeter.eutube.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.leanback.widget.Action;

import com.eumeter.eutube.subtitles.SubtitleMove;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * eutube: WHERE THE SUBTITLES STAND, the first of two buttons beside the player's subtitles on/off button (Jim,
 * 2026-12-14: subtitles standing over a video's own captions; 2026-12-23: "it is 3 options, top bottom and where
 * you set them"). Each press goes to the next of the three, always the three and in that order, and a short
 * message says which it is now (com.eumeter.eutube.subtitles.SubtitlePlace has the rules). The press sets
 * SmartTube's OWN setting ("Subtitle bottom shift", the list under a long press on the subtitles button and in
 * Settings), exactly as picking it in that list does: SmartTube saves it, draws the subtitles there at once and
 * shows it chosen in its list. The third place is set with the button after this one (SubtitleMoveAction).
 *
 * Laid by eutube/android/apply.py, which adds the two buttons to VideoPlayerGlue's secondary row and one line to its click.
 */
public class SubtitlePlaceAction extends Action {
    public SubtitlePlaceAction(Context context) {
        super(R.id.action_eutube_subtitle_place);
        setIcon(new Icon(context.getResources().getDisplayMetrics().density));
        setLabel1(context.getString(R.string.eutube_subtitle_place));
    }

    /** The glue's click: true when it was this button, and the subtitles stand at the next place. */
    public static boolean clicked(Context context, Action action) {
        if (!(action instanceof SubtitlePlaceAction)) {
            return false;
        }
        SubtitleMove.turnOnTv(context);
        return true;
    }

    /**
     * The button's picture, drawn here in the weight and tone of the row's other icons (leanback's are 32dp, #EEEEEE):
     * a screen in outline and the three places in it: a line of subtitles at the top, one at the bottom, and
     * between them a shorter one, the person's own.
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
            // the three places
            mLine.setStrokeWidth(2.2f * u);
            canvas.drawLine(9 * u, 11.5f * u, 23 * u, 11.5f * u, mLine);
            canvas.drawLine(9 * u, 20.5f * u, 23 * u, 20.5f * u, mLine);
            canvas.drawLine(13 * u, 16 * u, 19 * u, 16 * u, mLine);
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return mSize; }
        @Override public int getIntrinsicHeight() { return mSize; }
        @Override public void setAlpha(int alpha) { mLine.setAlpha(alpha); mFill.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { mLine.setColorFilter(filter); mFill.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
