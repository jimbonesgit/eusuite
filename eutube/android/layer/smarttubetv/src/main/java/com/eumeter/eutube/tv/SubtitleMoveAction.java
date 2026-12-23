package com.eumeter.eutube.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.leanback.media.PlaybackGlueHost;
import androidx.leanback.widget.Action;

import com.eumeter.eutube.subtitles.SubtitleMove;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * eutube: MOVE SUBTITLE POSITION, the second of the two buttons, right after the round of three places
 * (SubtitlePlaceAction). Jim, 2026-12-23: "a button next to the top bottom custom rotation that is move subtitle
 * position and moves where the cusotm part of the rotation goes thru." A press puts the player's buttons away and
 * lets the subtitles be moved and seen moving (com.eumeter.eutube.subtitles.SubtitleMove): Up and Down, OK keeps,
 * Back leaves them as they were. Where they are kept is "Where you set them" from then on, and the round stands
 * on it. It moves SmartTube's own setting as it goes, so the player's own view draws every place tried.
 *
 * Laid by eutube/android/apply.py with SubtitlePlaceAction.
 */
public class SubtitleMoveAction extends Action {
    public SubtitleMoveAction(Context context) {
        super(R.id.action_eutube_subtitle_move);
        setIcon(new Icon(context.getResources().getDisplayMetrics().density));
        setLabel1(context.getString(R.string.eutube_subtitle_move));
    }

    /** The glue's click: true when it was this button. {@code host} is the player's row, put away so the subtitles are seen. */
    public static boolean clicked(Context context, Action action, PlaybackGlueHost host) {
        if (!(action instanceof SubtitleMoveAction)) {
            return false;
        }
        if (SubtitleMove.onTv(context) && host != null) {
            host.hideControlsOverlay(true);
        }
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
