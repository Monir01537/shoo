package app.shoo;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/** A heap of little "Ad" tags. They are swept away when the shield goes on, and fall back when it goes off. */
final class TagsView extends View {
    // Place from the right edge and from the bottom (in dp), and tilt.
    private static final float[][] TAGS = {{34, 24, -14}, {84, 20, 9}, {58, 46, 21}, {122, 22, -6}, {106, 46, -19}, {28, 58, 12}, {78, 72, -8}, {158, 21, 15}};
    private final Paint tag = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float gone; // 0 = heap, 1 = swept away.
    private ValueAnimator moving;

    TagsView(Context c) {
        super(c);
        tag.setColor(c.getColor(R.color.tag));
        edge.setColor(c.getColor(R.color.tag_edge));
        ink.setColor(c.getColor(R.color.tag_ink));
        ink.setTypeface(Ui.HEAVY);
        ink.setTextAlign(Paint.Align.CENTER);
        ink.setTextSize(Ui.dp(c, 15));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void set(boolean swept, boolean animate) {
        float to = swept ? 1 : 0;
        if (moving != null) moving.cancel();
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) { gone = to; invalidate(); return; }
        moving = ValueAnimator.ofFloat(gone, to).setDuration(swept ? 520 : 420);
        moving.setInterpolator(swept ? new AccelerateInterpolator(1.4f) : new OvershootInterpolator(0.8f));
        moving.addUpdateListener(a -> { gone = (float) a.getAnimatedValue(); invalidate(); });
        moving.start();
    }

    @Override protected void onDraw(Canvas c) {
        if (gone >= 1) return;
        float d = getResources().getDisplayMetrics().density, w = getWidth(), h = getHeight();
        for (int i = 0; i < TAGS.length; i++) {
            float late = Math.max(0, Math.min(1.2f, gone * 1.35f - i * 0.05f));
            float x = w - TAGS[i][0] * d + late * (TAGS[i][0] + 60) * d, y = h - TAGS[i][1] * d - late * (18 + 7 * i) * d;
            c.save();
            c.translate(x, y);
            c.rotate(TAGS[i][2] + late * 70);
            c.drawRoundRect(-18 * d, -11 * d, 18 * d, 14 * d, 5 * d, 5 * d, edge);
            c.drawRoundRect(-18 * d, -13 * d, 18 * d, 11 * d, 5 * d, 5 * d, tag);
            c.drawText("Ad", 0, 4.5f * d, ink);
            c.restore();
        }
    }
}
