package org.dumbify.look;

import static org.dumbify.look.Parts.WHITE;
import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.List;

/**
 * Glass that opens over a page: a menu, a popover, a sheet, an alert. It bends and blurs the page itself, not only the wallpaper, and
 * grows out of what was touched. A tap beside it, or going back, closes it.
 */
public final class Over extends FrameLayout {
    /** One line of a menu. @param glyph 0 for none. @param ticked null when it isn't something to tick */
    public record Item(int glyph, String name, Boolean ticked, boolean bad, Runnable run) {
        public Item(int glyph, String name, Runnable run) { this(glyph, name, null, false, run); }
    }
    /** One button of an alert. */
    public record Answer(String name, boolean bad, Runnable run) {}

    private enum Kind { MENU, POPOVER, SHEET, ALERT }

    private static final int BAD = 0xFFFF9C8F;
    private final Activity activity;
    private final Kind kind;
    private final View page, from;
    private final boolean lifts;
    private final LinearLayout panel;
    private final Lens lens;
    private final Spring open = new Spring(0, .002f, v -> { invalidate(); if (this.closing && v <= .004f) post(this::gone); });
    private final Spring pull = new Spring(0, .3f, v -> invalidate());
    private final RectF start = new RectF(), end = new RectF(), box = new RectF();
    private final Path shape = new Path();
    private final int[] at = new int[2], me = new int[2];
    private final android.graphics.Rect bars = new android.graphics.Rect();
    private final OnBackInvokedCallback back = this::close;
    private Runnable after;
    private boolean closing, dragging;
    private float downY;

    private Over(Activity a, Kind kind, View from, boolean lifts) {
        super(a);
        activity = a;
        this.kind = kind;
        this.from = from;
        this.lifts = lifts;
        ViewGroup root = a.findViewById(android.R.id.content);
        page = root.getChildAt(0);
        lens = new Lens(getResources().getDisplayMetrics().density);
        lens.small = 0;
        lens.depth = 16;
        lens.blur = dp(a, kind == Kind.MENU && lifts ? 10 : 16);
        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        setWillNotDraw(false);
        setClipChildren(false);
        addView(panel, new LayoutParams(kind == Kind.SHEET ? -1 : dp(a, kind == Kind.MENU ? 252 : kind == Kind.ALERT ? 320 : 260), -2));
        setOnApplyWindowInsetsListener((v, i) -> {
            android.graphics.Insets s = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            bars.set(s.left, s.top, s.right, s.bottom);
            requestLayout();
            return i;
        });
        setAccessibilityPaneTitle(" ");
    }

    // ---- What opens

    /** A menu that grows out of a button. */
    public static Over menu(View from, List<Item> items) { return items(from, false, items); }

    /** What a long press on something offers. The thing itself lifts, and the rest steps back. */
    public static Over context(View target, List<Item> items) { return items(target, true, items); }

    private static Over items(View from, boolean lifts, List<Item> items) {
        Over o = new Over((Activity) from.getContext(), Kind.MENU, from, lifts);
        Rows rows = new Rows(o, items);
        o.panel.addView(rows);
        return o.show();
    }

    /** Anything, in glass with a drop that points to what it belongs to. */
    public static Over popover(View from, View what) {
        Over o = new Over((Activity) from.getContext(), Kind.POPOVER, from, false);
        o.panel.addView(what);
        return o.show();
    }

    /** From the bottom, as tall as what is in it. Pull it down to close it. */
    public static Over sheet(Activity a, View what) {
        Over o = new Over(a, Kind.SHEET, null, false);
        View grip = new View(a);
        grip.setBackground(Parts.round(a, 0x80FFFFFF, 3));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(a, 56), dp(a, 5));
        p.gravity = Gravity.CENTER_HORIZONTAL;
        p.topMargin = dp(a, 9);
        p.bottomMargin = dp(a, 9);
        o.panel.addView(grip, p);
        android.widget.ScrollView s = new android.widget.ScrollView(a);
        s.setVerticalScrollBarEnabled(false);
        s.addView(what);
        o.panel.addView(s, new LinearLayout.LayoutParams(-1, -2));
        return o.show();
    }

    /** A question that has to be answered. @param from what asked, for one that points to it, or null for the middle of the screen */
    public static Over alert(Activity a, View from, String title, String words, List<Answer> answers) {
        Over o = new Over(a, from == null ? Kind.ALERT : Kind.POPOVER, from, false);
        LinearLayout in = new LinearLayout(a);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setPadding(dp(a, 16), dp(a, 22), dp(a, 16), dp(a, 16));
        TextView t = text(a, title, 19, WHITE, 650);
        t.setPadding(dp(a, 8), 0, dp(a, 8), 0);
        t.setAccessibilityHeading(true);
        in.addView(t);
        if (words != null) {
            TextView w = text(a, words, 15.5f, 0xD9FFFFFF, 480);
            w.setPadding(dp(a, 8), dp(a, 6), dp(a, 8), 0);
            in.addView(w);
        }
        // Two lie beside each other where they fit. More, or a small one, stand.
        boolean beside = answers.size() == 2 && from == null;
        LinearLayout all = new LinearLayout(a);
        all.setOrientation(beside ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        for (int i = 0; i < answers.size(); i++) {
            Answer n = answers.get(i);
            TextView b = text(a, n.name(), 16.5f, n.bad() ? BAD : WHITE, 600);
            b.setGravity(Gravity.CENTER);
            b.setMinHeight(dp(a, 50));
            b.setBackground(Parts.round(a, 0x2EFFFFFF, 25));
            b.setOnClickListener(v -> o.close(n.run()));
            b.setAccessibilityDelegate(button());
            Parts.press(b);
            LinearLayout.LayoutParams p = beside ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) { if (beside) p.leftMargin = dp(a, 10); else p.topMargin = dp(a, 8); }
            all.addView(b, p);
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(a, 20);
        in.addView(all, p);
        o.panel.addView(in);
        return o.show();
    }

    private static AccessibilityDelegate button() {
        return new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo i) { super.onInitializeAccessibilityNodeInfo(v, i); i.setClassName(android.widget.Button.class.getName()); }
        };
    }

    // ---- Opening and closing

    private Over show() {
        ((ViewGroup) activity.findViewById(android.R.id.content)).addView(this, new ViewGroup.LayoutParams(-1, -1));
        if (lifts) from.setTransitionAlpha(0);                         // it is drawn here now, and through glass it would be seen twice
        requestApplyInsets();
        activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back);
        page.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (from != null) from.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
        open.go(1, kind == Kind.SHEET ? .84f : .72f, kind == Kind.SHEET ? 260 : 320);
        return this;
    }

    public void close() { close(null); }

    /** @param then runs once it is on its way out */
    private void close(Runnable then) {
        if (closing) return;
        closing = true;
        after = then;
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
        page.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        open.go(0, 1, 420);
        if (after != null) post(after);
    }

    private void gone() { if (getParent() instanceof ViewGroup g) g.removeView(this); }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (lifts) from.setTransitionAlpha(1);
        if (!closing) activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
    }

    // ---- Where it is

    @Override protected void onMeasure(int w, int h) {
        super.onMeasure(w, h);
        int room = MeasureSpec.getSize(h) - bars.top - bars.bottom - dp(getContext(), kind == Kind.SHEET ? 40 : 16), wide = MeasureSpec.getSize(w);
        int side = kind == Kind.SHEET ? Math.min(wide - dp(getContext(), 16), dp(getContext(), 480)) : Math.min(wide - dp(getContext(), 16), panel.getMeasuredWidth());
        if (panel.getMeasuredHeight() > room || panel.getMeasuredWidth() != side) panel.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = panel.getMeasuredWidth(), h = panel.getMeasuredHeight(), edge = dp(getContext(), 8), wide = r - l, high = b - t;
        getLocationInWindow(me);
        if (from != null) {
            from.getLocationInWindow(at);
            if (lifts) {                                                // it still gives way under the finger: where it is at rest
                float[] moved = {0, 0};
                from.getMatrix().mapPoints(moved);
                at[0] -= Math.round(moved[0]);
                at[1] -= Math.round(moved[1]);
            }
            start.set(at[0] - me[0], at[1] - me[1], at[0] - me[0] + from.getWidth(), at[1] - me[1] + from.getHeight());
        }
        float x, y;
        switch (kind) {
            case SHEET -> { x = (wide - w) / 2f; y = high - Math.max(bars.bottom, edge) - h; start.set(x, high + edge, x + w, high + edge + h); }
            case ALERT -> { x = (wide - w) / 2f; y = (bars.top + high - bars.bottom - h) / 2f; start.set(x + w * .12f, y + h * .12f, x + w * .88f, y + h * .88f); }
            default -> {
                int gap = kind == Kind.POPOVER ? dp(getContext(), 16) : lifts ? dp(getContext(), 14) + Math.round(start.height() * .06f) : 0;
                x = Math.max(edge + bars.left, Math.min(wide - bars.right - edge - w, start.centerX() - w / 2f));
                boolean below = kind != Kind.POPOVER;
                float under = start.bottom + gap - (gap == 0 ? start.height() : 0), above = start.top - gap - h + (gap == 0 ? start.height() : 0);
                boolean fitsBelow = under + h <= high - bars.bottom - edge, fitsAbove = above >= bars.top + edge;
                y = (below ? fitsBelow || !fitsAbove : !fitsAbove) ? under : above;
                y = Math.max(bars.top + edge, Math.min(high - bars.bottom - edge - h, y));
            }
        }
        end.set(x, y, x + w, y + h);
        panel.layout(Math.round(x), Math.round(y), Math.round(x) + w, Math.round(y) + h);
    }

    // ---- How it looks

    private float dim() { return switch (kind) { case MENU -> lifts ? .42f : .10f; case POPOVER -> .16f; case SHEET -> .34f; case ALERT -> .42f; }; }

    private void behind(Canvas c) {
        // The page, and whatever opened over it before this did.
        ViewGroup root = (ViewGroup) getParent();
        for (int i = 0; root != null && i < root.indexOfChild(this); i++) {
            View v = root.getChildAt(i);
            c.save();
            c.translate(v.getLeft(), v.getTop());
            v.draw(c);
            c.restore();
        }
        shade(c);
    }

    private void shade(Canvas c) { c.drawColor(Math.round(255 * dim() * Math.max(0, Math.min(1, open.at()))) << 24 | Accent.deep(0) & 0xFFFFFF); }

    @Override protected void dispatchDraw(Canvas c) {
        float p = open.at(), sure = Math.max(0, Math.min(1, p));
        shade(c);
        if (lifts) {                                                    // the thing that was held stays bright and comes forward
            float s = 1 + Math.min(.06f, Math.max(0, (getWidth() - dp(getContext(), 14)) / Math.max(1, start.width()) - 1)) * p;       // but not over the edge
            c.save();
            c.translate(start.left, start.top);
            c.scale(s, s, start.width() / 2, start.height() / 2);
            from.draw(c);
            c.restore();
        }
        if (p <= .001f || !c.isHardwareAccelerated()) return;
        // Sideways it is a little ahead of itself, so that it opens like something soft.
        RectF s = start;
        if (lifts) { s = new RectF(end); s.inset(end.width() * .3f, end.height() * .3f); s.offset(0, (start.centerY() - end.centerY()) * .3f); }
        float fast = p + .12f * sure * (1 - sure) * 4 * (closing ? 0 : 1);
        box.set(s.left + (end.left - s.left) * fast, s.top + (end.top - s.top) * p, s.right + (end.right - s.right) * fast, s.bottom + (end.bottom - s.bottom) * p);
        box.offset(0, pull.at());
        if (box.width() < 2 || box.height() < 2) return;
        float full = dp(getContext(), kind == Kind.SHEET ? 38 : kind == Kind.MENU ? 28 : 34), small = Math.min(s.width(), s.height()) / 2, r = kind == Kind.SHEET ? full : Math.max(1, small + (full - small) * sure);
        if (kind == Kind.POPOVER) {                                     // a drop between it and what it belongs to
            boolean over = end.bottom <= start.top + 1;
            float tip = dp(getContext(), 9) * sure, x = Math.max(box.left + full, Math.min(box.right - full, start.centerX()));
            lens.drop(0, x, over ? box.bottom + tip * .35f : box.top - tip * .35f, tip);
        }
        lens.tint = Accent.glass() & 0xFFFFFF | Math.round(255 * (.42f + .22f * Accent.frost())) << 24;
        lens.draw(c, box, r, Math.min(1, sure * 2.5f), this::behind);
        shape.reset();
        float round = Math.min(r, Math.min(box.width(), box.height()) / 2);
        shape.addRoundRect(box, round, round, Path.Direction.CW);
        float seen = kind == Kind.SHEET ? 1 : Math.max(0, Math.min(1, sure * 1.6f - .6f));
        if (seen <= 0) return;
        c.save();
        c.clipPath(shape);
        c.saveLayerAlpha(box.left, box.top, box.right, box.bottom, Math.round(255 * seen));
        float zoom = kind == Kind.SHEET ? 1 : box.width() / end.width();
        c.translate(box.centerX() - end.centerX() * zoom, (kind == Kind.SHEET ? box.top - end.top : box.centerY() - end.centerY() * zoom));
        c.scale(zoom, zoom);
        super.dispatchDraw(c);
        c.restore();
        c.restore();
    }

    // ---- Touch

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (kind != Kind.SHEET) return false;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) downY = e.getY();
        // Down from the top of what is in it, the whole sheet comes along.
        return e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getY() - downY > dp(getContext(), 10) && end.contains(e.getX(), downY) && !panel.getChildAt(1).canScrollVertically(-1);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> { downY = e.getY(); dragging = kind == Kind.SHEET && end.contains(e.getX(), e.getY()); }
            case MotionEvent.ACTION_MOVE -> {
                if (kind == Kind.SHEET && end.contains(e.getX(), downY)) dragging = true;
                float d = e.getY() - downY;
                if (dragging) pull.set(d > 0 ? d : -dp(getContext(), 26) * (float) Math.tanh(-d / dp(getContext(), 90)));
            }
            case MotionEvent.ACTION_UP -> {
                if (dragging && pull.at() < Math.min(end.height() * .35f, dp(getContext(), 140))) pull.go(0, .7f, 300);
                else if (dragging || kind != Kind.ALERT && !end.contains(e.getX(), e.getY())) close();
                dragging = false;
            }
            case MotionEvent.ACTION_CANCEL -> { dragging = false; pull.go(0, .7f, 300); }
            default -> {}
        }
        return true;
    }

    /** The lines of a menu. A finger can slide over them, with a light that follows it, and picks where it lets go. */
    private static final class Rows extends LinearLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring y = new Spring(0, .3f, v -> invalidate()), glow = new Spring(0, .004f, v -> invalidate());
        private View over;

        Rows(Over o, List<Item> items) {
            super(o.activity);
            Context c = o.activity;
            setOrientation(VERTICAL);
            setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
            setWillNotDraw(false);
            boolean ticks = items.stream().anyMatch(i -> i != null && i.ticked() != null);
            for (Item i : items) {
                if (i == null) {                                        // a line between two groups
                    View v = new View(c);
                    v.setBackgroundColor(0x29FFFFFF);
                    LayoutParams p = new LayoutParams(-1, dp(c, 1));
                    p.setMargins(dp(c, 12), dp(c, 5), dp(c, 12), dp(c, 5));
                    addView(v, p);
                    continue;
                }
                LinearLayout row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(c, 48));
                row.setPadding(dp(c, 12), 0, dp(c, 12), 0);
                int ink = i.bad() ? BAD : WHITE;
                if (ticks) row.addView(sign(c, Boolean.TRUE.equals(i.ticked()) ? R.drawable.glyph_check : 0, Accent.light(), 18));
                if (i.glyph() != 0) row.addView(sign(c, i.glyph(), ink, 21));
                row.addView(text(c, i.name(), 16.5f, ink, 530));
                row.setContentDescription(i.name());
                row.setOnClickListener(v -> o.close(i.run()));
                row.setSelected(Boolean.TRUE.equals(i.ticked()));
                row.setAccessibilityDelegate(button());
                addView(row, new LayoutParams(-1, -2));
            }
        }

        private static View sign(Context c, int glyph, int ink, int size) {
            ImageView v = new ImageView(c);
            if (glyph != 0) { v.setImageResource(glyph); v.setColorFilter(ink); }
            LayoutParams p = new LayoutParams(dp(c, size), dp(c, size));
            p.rightMargin = dp(c, 13);
            v.setLayoutParams(p);
            return v;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

        @Override public boolean onTouchEvent(MotionEvent e) {
            View now = null;
            for (int i = 0; i < getChildCount(); i++) { View v = getChildAt(i); if (v.hasOnClickListeners() && e.getY() >= v.getTop() && e.getY() < v.getBottom() && e.getX() >= 0 && e.getX() < getWidth()) now = v; }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (now != null && now != over) {
                        if (over == null) y.set(now.getTop()); else { y.go(now.getTop(), .8f, 700); performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK); }
                    }
                    if (now != over) glow.go(now == null ? 0 : 1, 1, 900);
                    over = now;
                }
                case MotionEvent.ACTION_UP -> { if (now != null) now.performClick(); over = null; glow.go(0, 1, 300); }
                default -> { over = null; glow.go(0, 1, 300); }
            }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float g = Math.max(0, Math.min(1, glow.at())), in = dp(getContext(), 8);
            if (g < .01f) return;
            paint.setColor(Math.round(46 * g) << 24 | 0xFFFFFF);
            c.drawRoundRect(in, y.at(), getWidth() - in, y.at() + dp(getContext(), 48), dp(getContext(), 20), dp(getContext(), 20), paint);
        }
    }
}
