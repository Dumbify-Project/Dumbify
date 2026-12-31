package org.dumbify.look;

import static org.dumbify.look.Parts.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewTreeObserver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.IntSupplier;

/**
 * Real glass, the same as the launcher's (Glass.kt): the edge is a lens that opens the wallpaper out toward the sides, the body is as
 * clear or as frosted as the owner likes it, and panes that are close catch each other's light.
 *
 * It isn't a blur of what is behind the window. It looks up the wallpaper, which is prepared once, so each pane is one cheap shader.
 * That works because a page draws that same wallpaper behind everything ({@link Backdrop}). Keep the shader here and the one in the
 * launcher the same.
 */
public final class Pane extends Drawable {
    private static final String GLASS = """
            uniform shader wall; uniform shader soft;
            uniform float2 origin; uniform float2 size; uniform float radius; uniform float dp; uniform float frost;
            layout(color) uniform half4 tint;
            uniform float4 nearBox[8]; uniform float4 nearColor[8]; uniform float nearRadius[8]; uniform float nearGain[8];
            float sd(float2 p) {
                float2 q = abs(p) - size * 0.5 + radius;
                return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius;
            }
            float2 normal(float2 p) {
                float2 e = float2(0.5, 0.0);
                float2 n = float2(sd(p + e.xy) - sd(p - e.xy), sd(p + e.yx) - sd(p - e.yx));
                return n / max(length(n), 0.001);
            }
            // Light through a rounded rim, by Snell's law: it reads nearer the middle, so what lies behind opens out toward the sides. Line for
            // line from Glassparency (snellPull in v2/engine). [t] is how far inside the edge, and rim is its width and height.
            float pull(float t, float2 rim) {
                if (t >= rim.x) return 0.0;
                float x = clamp(t / rim.x, 0.02, 1.0), a = 1.0 - x, q = max(1.0 - pow(a, 4.0), 1e-5);
                float height = rim.y * pow(q, 0.25), slope = rim.y * pow(q, -0.75) * a * a * a / rim.x, i = atan(slope);
                return height * tan(i - asin(sin(i) / 1.8));
            }
            half3 glow(half3 c, float2 at, float2 n, float t) {
                for (int i = 0; i < 8; i++) {
                    if (nearColor[i].a > 0.0) {
                        float2 h = nearBox[i].zw * 0.5;
                        float2 mid = nearBox[i].xy + h;
                        float2 q = at - mid;
                        float2 near = clamp(q, -h + nearRadius[i], h - nearRadius[i]);
                        float2 v = near - q;
                        float len = max(length(v), 0.001);
                        float w = t * t * abs(dot(n, v / len)) * exp(-max(len - nearRadius[i], 0.0) / (24.0 * dp));
                        half3 light = nearColor[i].a > 0.75 ? half3(nearColor[i].rgb) : soft.eval(mid + near).rgb * 1.35;
                        c = mix(c, light, half(min(w * 1.15, 0.8) * nearGain[i]));
                    }
                }
                return c;
            }
            half4 main(float2 xy) {
                float2 p = xy - size * 0.5;
                float d = sd(p);
                float band = min(13.0 * dp, min(size.x, size.y) * 0.2);
                float t = clamp(1.0 + d / band, 0.0, 1.0);
                float2 n = normal(p);
                // The edge is a lens.
                float milk = clamp(frost * 2.0 - 1.0, 0.0, 1.0);
                float2 q = xy + origin - n * pull(-d, float2(min(16.0 * dp, min(size.x, size.y) * 0.3), mix(24.0, 6.0, milk) * dp));
                float haze = clamp(frost * 2.0, 0.0, 1.0);
                // Large panels keep a clear rim to bend light with. Small pieces are even throughout, or the setting would hardly show.
                float rim = t * (1.0 - milk) * smoothstep(70.0 * dp, 150.0 * dp, max(size.x, size.y));
                half3 c = mix(wall.eval(q).rgb, soft.eval(q).rgb, half(haze * (1.0 - rim)));
                // Solid colors (the main button, say) keep their strength at every setting.
                float solid = step(0.8, float(tint.a));
                c = mix(c, tint.rgb, half(float(tint.a) * mix(mix(0.62, 1.0, haze), 1.0, solid) * (1.0 - 0.45 * t * (1.0 - solid) * (1.0 - milk))));
                // Frosted: a pale, even body that only hints at what is behind it.
                half3 body = mix(c, half3(dot(c, half3(0.3, 0.5, 0.2))), 0.25) * 0.55 + half3(0.17, 0.215, 0.235);
                c = mix(c, body, half(milk * 0.85 * (1.0 - solid)));
                c = glow(c, xy + origin, n, t);
                float line = 1.0 - smoothstep(0.0, 0.9 * dp, abs(d + 0.6 * dp));
                c = mix(c, half3(1.0), half(line * mix(0.24, 0.13, milk)));
                float a = 1.0 - smoothstep(-0.7, 0.7, d);
                return half4(c * half(a), half(a));
            }""";
    private static final int REACH = 48;

    private final View view;
    private final float corner;                                         // px
    private final Paint paint = new Paint();
    private final int[] at = new int[2];
    private final RectF box = new RectF();
    private IntSupplier tint;
    private RuntimeShader shader;
    private Wall wall;
    private GradientDrawable plain;
    private Mirror mirror;
    private boolean moved, picture;

    /** Makes a view a pane. @param tint its color: under 80% it is stained glass, over that a solid color with a glass edge. */
    public static Pane on(View v, float cornerDp, IntSupplier tint) {
        Pane p = new Pane(v, cornerDp, tint);
        v.setBackground(p);
        v.setClipToOutline(true);
        if (v.isAttachedToWindow()) p.come();
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) { if (x.getBackground() == p) p.come(); else x.removeOnAttachStateChangeListener(this); }
            @Override public void onViewDetachedFromWindow(View x) { p.go(); }
        });
        Accent.wear(v, p::invalidateSelf);
        return p;
    }

    /** Glass when it lies on the page itself. On another pane, a paler patch of that one: glass on glass would show the wallpaper through both. */
    static void onPage(View v, float cornerDp, int inside) {
        GradientDrawable patch = Parts.round(v.getContext(), inside, Math.round(cornerDp));
        v.setBackground(patch);
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) {
                x.removeOnAttachStateChangeListener(this);
                for (android.view.ViewParent p = x.getParent(); p instanceof View up; p = up.getParent()) if (up.getBackground() instanceof Pane) return;
                if (x.getBackground() == patch) on(x, cornerDp, Accent::glass);
            }
            @Override public void onViewDetachedFromWindow(View x) {}
        });
    }

    /** What lies on this has a photo or the camera behind it, not the wallpaper. Panes there are clear, without a lens: there is no wallpaper to bend. */
    public static void overPicture(View root) { root.setTag(R.id.look_picture, true); }

    private boolean overPicture() {
        for (View v = view; v != null; v = v.getParent() instanceof View up ? up : null) if (v.getTag(R.id.look_picture) != null) return true;
        return false;
    }

    private Pane(View v, float cornerDp, IntSupplier tint) {
        view = v;
        corner = cornerDp * v.getResources().getDisplayMetrics().density;
        this.tint = tint;
    }

    /** Another color from now on. */
    public void tint(IntSupplier to) { tint = to; invalidateSelf(); }

    private void come() {
        Context c = view.getContext();
        picture = overPicture();
        wall = picture ? null : Wall.of(c);
        if (wall != null) {
            shader = new RuntimeShader(GLASS);
            shader.setInputShader("wall", wall.clear);
            shader.setInputShader("soft", wall.soft);
            shader.setFloatUniform("dp", c.getResources().getDisplayMetrics().density);
            paint.setShader(shader);
        }
        mirror = Mirror.of(view.getRootView());
        mirror.add(this);
        invalidateSelf();
    }

    private void go() {
        if (mirror != null) mirror.remove(this);
        mirror = null;
    }

    private float radius() { return Math.min(corner, Math.min(getBounds().width(), getBounds().height()) / 2f); }

    @Override public void draw(Canvas c) {
        int color = tint.getAsInt(), w = getBounds().width(), h = getBounds().height();
        if (w == 0 || h == 0) return;
        if (shader == null) {                                           // the wallpaper can't be read, as with one that moves: plain glass over the blurred window
            if (plain == null) plain = Parts.round(view.getContext(), 0, 0);
            plain.setCornerRadius(radius());
            plain.setColor(picture && color >>> 24 < 204 && (color & 0xFFFFFF) == (Accent.glass() & 0xFFFFFF) ? 0x33FFFFFF : color);
            plain.setStroke(dp(view.getContext(), 1), 0x33FFFFFF);
            plain.setBounds(getBounds());
            plain.draw(c);
            return;
        }
        view.getLocationOnScreen(at);
        shader.setFloatUniform("origin", at[0], at[1]);
        shader.setFloatUniform("size", w, h);
        shader.setFloatUniform("radius", radius());
        shader.setFloatUniform("frost", Accent.frost());
        shader.setColorUniform("tint", color);
        float[] near = new float[32], colors = new float[32], round = new float[8], gain = new float[8];
        if (mirror != null) mirror.reflect(this, near, colors, round, gain);
        shader.setFloatUniform("nearBox", near);
        shader.setFloatUniform("nearColor", colors);
        shader.setFloatUniform("nearRadius", round);
        shader.setFloatUniform("nearGain", gain);
        c.drawRect(getBounds(), paint);
    }

    @Override public void getOutline(Outline o) { o.setRoundRect(getBounds(), radius()); }
    @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
    @SuppressWarnings("deprecation") @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** Where all panes of one window are. Before each frame it finds out which have moved, and has them and their neighbors drawn again. */
    private static final class Mirror implements ViewTreeObserver.OnPreDrawListener {
        private static final WeakHashMap<View, Mirror> ALL = new WeakHashMap<>();
        private final List<Pane> panes = new ArrayList<>();
        private final java.lang.ref.WeakReference<View> root;
        private final int[] at = new int[2];

        static Mirror of(View root) { return ALL.computeIfAbsent(root, Mirror::new); }
        private Mirror(View root) { this.root = new java.lang.ref.WeakReference<>(root); }

        void add(Pane p) {
            if (panes.isEmpty() && root.get() != null) root.get().getViewTreeObserver().addOnPreDrawListener(this);
            if (!panes.contains(p)) panes.add(p);
        }

        void remove(Pane p) {
            panes.remove(p);
            if (panes.isEmpty() && root.get() != null) root.get().getViewTreeObserver().removeOnPreDrawListener(this);
        }

        @Override public boolean onPreDraw() {
            boolean any = false;
            for (Pane p : panes) {
                p.view.getLocationOnScreen(at);
                boolean there = p.view.isShown();
                float w = there ? p.view.getWidth() : 0, h = there ? p.view.getHeight() : 0;
                p.moved = p.box.left != at[0] || p.box.top != at[1] || p.box.width() != w || p.box.height() != h;
                if (p.moved) { p.box.set(at[0], at[1], at[0] + w, at[1] + h); any = true; }
            }
            if (any) for (Pane p : panes) {
                boolean again = p.moved;
                for (int i = 0; !again && i < panes.size(); i++) again = panes.get(i).moved && gap(p.box, panes.get(i).box) < dp(p.view.getContext(), REACH);
                if (again) p.view.invalidate();
            }
            return true;
        }

        private static float gap(RectF a, RectF b) { return Math.max(Math.max(b.left - a.right, a.left - b.right), Math.max(b.top - a.bottom, a.top - b.bottom)); }

        private static boolean holds(RectF a, RectF b) { return a.left <= b.left + 1 && a.top <= b.top + 1 && a.right >= b.right - 1 && a.bottom >= b.bottom - 1; }

        /** The eight nearest. Two that overlap fade, since one is then behind the other. */
        void reflect(Pane me, float[] near, float[] colors, float[] round, float[] gain) {
            List<Pane> some = new ArrayList<>();
            for (Pane p : panes) if (p != me && !p.box.isEmpty() && gap(me.box, p.box) < dp(me.view.getContext(), REACH) && !holds(me.box, p.box) && !holds(p.box, me.box)) some.add(p);
            some.sort(Comparator.comparingDouble(p -> gap(me.box, p.box)));
            RectF both = new RectF();
            for (int i = 0; i < Math.min(8, some.size()); i++) {
                Pane p = some.get(i);
                near[i * 4] = p.box.left; near[i * 4 + 1] = p.box.top; near[i * 4 + 2] = p.box.width(); near[i * 4 + 3] = p.box.height();
                int c = p.tint.getAsInt();
                boolean solid = c >>> 24 > 204;
                if (solid) { colors[i * 4] = (c >> 16 & 255) / 255f; colors[i * 4 + 1] = (c >> 8 & 255) / 255f; colors[i * 4 + 2] = (c & 255) / 255f; }
                colors[i * 4 + 3] = solid ? 1 : .5f;
                round[i] = p.radius();
                float over = both.setIntersect(me.box, p.box) ? both.width() * both.height() : 0;
                gain[i] = Math.max(0, 1 - over / Math.max(1, Math.min(me.box.width() * me.box.height(), p.box.width() * p.box.height())));
            }
        }
    }
}
