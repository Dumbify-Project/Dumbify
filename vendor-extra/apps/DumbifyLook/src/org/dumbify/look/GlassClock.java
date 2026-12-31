package org.dumbify.look;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.view.View;

/**
 * The time in glass. Each digit is a lens: its edge bends the wallpaper behind it and catches light from above, and its body is
 * pale enough to read at a glance. The shape is prepared once a minute, and drawing it is one shader.
 */
public final class GlassClock extends View {
    private static final String LENS = """
            uniform shader clear; uniform shader soft; uniform shader ink; uniform shader depth;
            uniform float2 origin; uniform float dp; uniform float walled;
            half4 main(float2 p) {
                float a = ink.eval(p).a;
                if (a < 0.004) return half4(0);
                float e = 1.5 * dp;
                float2 g = float2(depth.eval(p + float2(e, 0)).a - depth.eval(p - float2(e, 0)).a,
                                  depth.eval(p + float2(0, e)).a - depth.eval(p - float2(0, e)).a);
                float slope = length(g);
                float2 inward = g / max(slope, 0.0001);
                float edge = smoothstep(0.02, 0.36, slope);
                float2 q = p + origin + inward * edge * 20.0 * dp;             // the rim opens what is behind out toward the sides
                half3 seen = mix(soft.eval(q).rgb, clear.eval(q).rgb, half(0.35 + 0.5 * edge));
                seen = mix(half3(0.45, 0.62, 0.68), seen, half(walled));
                half3 body = seen * 1.02 + half3(0.27, 0.31, 0.33) * half(1.0 - 0.45 * edge);
                // A hairline right at the edge, brightest where it faces up.
                float up = dot(-inward, normalize(float2(-0.35, -0.94)));
                float line = 1.0 - smoothstep(0.50, 0.74, depth.eval(p).a);
                body += half3(1.0, 1.0, 0.98) * half(line * (0.16 + 0.44 * max(up, 0.0) + 0.14 * max(-up, 0.0)));
                return half4(clamp(body, 0.0, 1.0), 1.0) * half(a);
            }""";

    private final Paint letters = new Paint(Paint.ANTI_ALIAS_FLAG), glass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RuntimeShader lens = new RuntimeShader(LENS);
    private String time = "";
    private Shader clear, soft;
    private final int[] at = new int[2];

    public GlassClock(Context c) {
        super(c);
        letters.setTypeface(c.getResources().getFont(R.font.figtree));
        letters.setFontVariationSettings("'wght' 700");         // glass needs some body to bend light with
        letters.setLetterSpacing(-.03f);
        letters.setTextAlign(Paint.Align.CENTER);
    }

    /** Another picture behind it from now on, as with a wallpaper that moves. Null: the wallpaper as it is. */
    public void behind(Shader clear, Shader soft) {
        boolean back = clear == null && this.clear != null;
        this.clear = clear;
        this.soft = soft;
        if (back) shape();
        if (clear == null || glass.getShader() == null) return;
        lens.setInputShader("clear", clear);
        lens.setInputShader("soft", soft);
        lens.setFloatUniform("walled", 1);
        invalidate();
    }

    /** Changes the time with a short cross-fade. */
    public void show(String now) {
        if (now.equals(time)) return;
        setContentDescription(now);
        if (time.isEmpty()) { set(now); return; }
        animate().alpha(0).setDuration(160).withEndAction(() -> { set(now); animate().alpha(1).setDuration(320); });
    }

    private void set(String now) {
        time = now;
        requestLayout();
        shape();
        invalidate();
    }

    /** As wide as the screen allows, whatever the hour. */
    private float size(int width, int tallest) {
        letters.setTextSize(1000);
        return Math.min(width * .9f / Math.max(letters.measureText(time), 1) * 1000, tallest);
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        float size = size(width, getResources().getDisplayMetrics().heightPixels / 2);
        setMeasuredDimension(width, Math.round(size * .98f));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { shape(); }

    private void shape() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || time.isEmpty()) return;
        float dp = getResources().getDisplayMetrics().density;
        letters.setTextSize(size(w, getResources().getDisplayMetrics().heightPixels / 2));
        float x = w / 2f, y = h / 2f - (letters.ascent() + letters.descent()) / 2 - letters.getTextSize() * .012f;
        Bitmap ink = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        new Canvas(ink).drawText(time, x, y, letters);
        // How deep inside the digit a point is. Its slope is the curve of the glass.
        Bitmap depth = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        letters.setMaskFilter(new BlurMaskFilter(4f * dp, BlurMaskFilter.Blur.NORMAL));
        new Canvas(depth).drawText(time, x, y, letters);
        letters.setMaskFilter(null);
        lens.setInputShader("ink", new BitmapShader(ink, Shader.TileMode.DECAL, Shader.TileMode.DECAL));
        lens.setInputShader("depth", new BitmapShader(depth, Shader.TileMode.DECAL, Shader.TileMode.DECAL));
        lens.setFloatUniform("dp", dp);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        android.graphics.Rect all = getContext().getSystemService(android.view.WindowManager.class).getMaximumWindowMetrics().getBounds();
        Wall wall = Wall.of(getContext(), Math.max(all.width(), m.widthPixels), Math.max(all.height(), m.heightPixels));
        BitmapShader plain = new BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        lens.setInputShader("clear", clear != null ? clear : wall == null ? plain : wall.clear);
        lens.setInputShader("soft", soft != null ? soft : wall == null ? plain : wall.soft);
        lens.setFloatUniform("walled", wall == null && clear == null ? 0 : 1);
        glass.setShader(lens);
    }

    @Override protected void onDraw(Canvas c) {
        if (glass.getShader() == null) return;
        getLocationOnScreen(at);
        lens.setFloatUniform("origin", at[0], at[1]);
        c.drawRect(0, 0, getWidth(), getHeight(), glass);
    }
}
