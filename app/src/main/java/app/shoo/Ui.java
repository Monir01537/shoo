package app.shoo;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers for building screens in code. */
final class Ui {
    private Ui() {}
    static final int FILL = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final Typeface HEAVY = Typeface.create("sans-serif-black", Typeface.NORMAL), MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    /** The colour is a resource, or white when negative. */
    static TextView text(Context c, CharSequence s, float sp, int color, Typeface face) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color < 0 ? color : c.getColor(color));
        if (face != null) t.setTypeface(face);
        return t;
    }

    static GradientDrawable shape(Context c, int colorRes, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c.getColor(colorRes));
        g.setCornerRadius(dp(c, radius));
        return g;
    }

    /** A background that answers a touch. */
    static Drawable touch(Context c, Drawable back, float radius) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xffffffff);
        mask.setCornerRadius(dp(c, radius));
        return new RippleDrawable(ColorStateList.valueOf(0x336b7ab8), back, mask);
    }

    static ImageView icon(Context c, int res, int colorRes, String label) {
        ImageView i = new ImageView(c);
        i.setImageResource(res);
        i.setImageTintList(ColorStateList.valueOf(c.getColor(colorRes)));
        i.setScaleType(ImageView.ScaleType.CENTER);
        i.setContentDescription(label);
        return i;
    }

    static ImageView button(Context c, int res, String label, View.OnClickListener click) {
        ImageView i = icon(c, res, R.color.ink, label);
        i.setBackground(touch(c, null, 24));
        i.setOnClickListener(click);
        i.setMinimumWidth(dp(c, 48));
        i.setMinimumHeight(dp(c, 48));
        return i;
    }

    static LinearLayout.LayoutParams at(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    static LinearLayout.LayoutParams at(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }

    static LinearLayout.LayoutParams at(Context c, int w, int h, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom));
        return p;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(android.view.Gravity.CENTER_VERTICAL);
        return l;
    }
}
