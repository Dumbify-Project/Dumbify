package org.dumbify.music;

import static org.dumbify.look.Parts.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ListView;

import org.dumbify.look.Spring;

import java.util.WeakHashMap;
import java.util.function.IntBinaryOperator;

/**
 * Lies around a list and lets its rows be carried to another place by their grips. The others make room as it passes, and the list
 * scrolls along near its ends. Nothing is changed until the finger lets go.
 */
final class Sorter extends FrameLayout {
    private final ListView list;
    private final IntBinaryOperator moved;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final WeakHashMap<View, Integer> where = new WeakHashMap<>();
    private final Spring lift = new Spring(0, .004f, v -> invalidate()), home = new Spring(0, .5f, v -> { invalidate(); if (this.landing && Math.abs(v) < 1) post(this::land); });
    private Bitmap held;
    private int from = -1, to = -1, tall;
    private float finger, grab;
    private boolean landing;

    /** @param moved from and to, counted in the adapter's rows. Has to change the rows at once. What it returns doesn't matter */
    Sorter(Context c, ListView list, IntBinaryOperator moved) {
        super(c);
        this.list = list;
        this.moved = moved;
        addView(list, new LayoutParams(-1, -1));
    }

    private int first() { return list.getHeaderViewsCount(); }
    private int count() { return list.getCount() - list.getHeaderViewsCount() - list.getFooterViewsCount(); }

    @SuppressLint("ClickableViewAccessibility")
    void handle(View grip, View row) {
        grip.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { getParent().requestDisallowInterceptTouchEvent(true); start(row, e.getRawY()); }
            return true;
        });
    }

    /** The same without dragging. */
    void actions(View row, int i) {
        row.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo n) {
                super.onInitializeAccessibilityNodeInfo(v, n);
                if (i > 0) n.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.move_up, getContext().getString(R.string.move_up)));
                if (i < count() - 1) n.addAction(new AccessibilityNodeInfo.AccessibilityAction(R.id.move_down, getContext().getString(R.string.move_down)));
            }
            @Override public boolean performAccessibilityAction(View v, int a, Bundle b) {
                if (a == R.id.move_up) { moved.applyAsInt(i, i - 1); return true; }
                if (a == R.id.move_down) { moved.applyAsInt(i, i + 1); return true; }
                return super.performAccessibilityAction(v, a, b);
            }
        });
    }

    boolean busy() { return from >= 0; }

    private void start(View row, float rawY) {
        if (busy() || row.getWidth() == 0) return;
        int p = list.getPositionForView(row) - first();
        if (p < 0 || p >= count()) return;
        from = to = p;
        tall = row.getHeight();
        held = Bitmap.createBitmap(row.getWidth(), tall, Bitmap.Config.ARGB_8888);
        row.draw(new Canvas(held));
        int[] at = new int[2];
        getLocationOnScreen(at);
        finger = rawY - at[1];
        grab = finger - row.getTop() - list.getTop();
        row.performHapticFeedback(HapticFeedbackConstants.DRAG_START);
        lift.go(1, .6f, 420);
        postOnAnimation(step);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return busy(); }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!busy() || landing) return busy();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE -> { finger = e.getY(); invalidate(); }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> letGo(e.getActionMasked() == MotionEvent.ACTION_CANCEL);
            default -> {}
        }
        return true;
    }

    /** A finger that only touched the grip never gets as far as moving, and is let go of here. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        boolean r = super.dispatchTouchEvent(e);
        if (busy() && !landing && (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL)) letGo(true);
        return r;
    }

    private void letGo(boolean back) {
        if (back) to = from;
        landing = true;
        View v = list.getChildAt(from + first() - list.getFirstVisiblePosition());
        float slot = v == null ? finger - grab : v.getTop() + (to - from) * tall;
        home.set(finger - grab - slot);
        finger = slot + grab;
        lift.go(0, 1, 420);
        home.go(0, .9f, 420);
        if (Math.abs(home.at()) < 1) post(this::land);
    }

    private void land() {
        if (!landing) return;
        landing = false;
        int a = from, b = to;
        from = to = -1;
        for (int i = 0; i < list.getChildCount(); i++) { list.getChildAt(i).setTranslationY(0); list.getChildAt(i).setAlpha(1); }
        where.clear();
        held = null;
        if (a != b) { performHapticFeedback(HapticFeedbackConstants.GESTURE_END); moved.applyAsInt(a, b); }
        invalidate();
    }

    private final Runnable step = new Runnable() {
        @Override public void run() {
            if (!busy()) return;
            float top = finger - grab;
            if (!landing) {
                int edge = dp(getContext(), 76), by = finger < edge + list.getPaddingTop() ? Math.round((finger - edge - list.getPaddingTop()) / 7) : finger > getHeight() - edge ? Math.round((finger - getHeight() + edge) / 7) : 0;
                if (by != 0 && list.canScrollList(by)) list.scrollListBy(by);
                float mid = top + tall / 2f;
                int now = to;
                for (int i = 0; i < list.getChildCount(); i++) {
                    int p = list.getFirstVisiblePosition() + i - first();
                    View v = list.getChildAt(i);
                    if (p >= 0 && p < count() && mid >= v.getTop() && mid < v.getBottom()) now = p;
                }
                if (now != to) { to = now; performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK); }
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                int p = list.getFirstVisiblePosition() + i - first();
                View v = list.getChildAt(i);
                if (p < 0 || p >= count()) continue;
                float want = p == from ? 0 : from < p && p <= to ? -tall : to <= p && p < from ? tall : 0;
                boolean same = Integer.valueOf(p).equals(where.put(v, p));                // or the list has just made it into another row
                v.setTranslationY(same || p != from && where.size() < 2 ? v.getTranslationY() + (want - v.getTranslationY()) * .28f : want);
                v.setAlpha(p == from ? 0 : 1);
            }
            invalidate();
            postOnAnimation(this);
        }
    };

    @Override protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (held == null) return;
        float up = Math.max(0, lift.at()), y = finger - grab + (landing ? home.at() : 0), big = 1 + .025f * up;
        c.save();
        c.translate(0, y);
        c.scale(big, big, held.getWidth() / 2f, tall / 2f);
        float in = dp(getContext(), 12), r = dp(getContext(), 20);
        paint.setColor(Math.round(0xE6 * Math.min(1, up)) << 24 | org.dumbify.look.Accent.deep(0) & 0xFFFFFF);
        c.drawRoundRect(in, 0, held.getWidth() - in, tall, r, r, paint);
        paint.setColor(Math.round(0x2E * Math.min(1, up)) << 24 | 0xFFFFFF);
        c.drawRoundRect(in, 0, held.getWidth() - in, tall, r, r, paint);
        paint.setColor(0xFFFFFFFF);
        c.drawBitmap(held, 0, 0, paint);
        c.restore();
    }
}
