package org.dumbify.system;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.InputMethodManager;
import android.widget.Chronometer;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.Parts;

/** One notification: who, one line of what, and its buttons if it has any. Slides away sideways. */
final class NoticeRow extends LinearLayout {
    private final StatusBarNotification note;
    private final Runnable opened, gone;
    private LinearLayout typing;
    private float fromX, fromY;
    private boolean sliding;

    /** Where replies are typed. The panel does it in place. A banner is too small, so it opens the panel. */
    interface Answer { void to(NoticeRow row, Notification.Action a); }

    NoticeRow(Context c, StatusBarNotification n, Runnable opened, Runnable gone, Answer answering) {
        super(c);
        note = n;
        this.opened = opened;
        this.gone = gone;
        Notification it = n.getNotification();
        setOrientation(VERTICAL);
        setPadding(dp(c, 18), dp(c, 13), dp(c, 18), dp(c, 13));
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView face = new ImageView(c);
        Icon large = missed(it) ? null : it.getLargeIcon();              // the phone app draws a face of its own there
        int ours = sign(it);
        Drawable d = large != null ? large.loadDrawable(c) : ours != 0 ? c.getDrawable(ours).mutate() : it.getSmallIcon().loadDrawable(c);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(0x2EFFFFFF);
        face.setBackground(round);
        face.setClipToOutline(true);
        if (large == null) {
            if (d != null) d.setTint(Parts.WHITE);
            face.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        }
        face.setImageDrawable(d);
        top.addView(face, new LayoutParams(dp(c, 40), dp(c, 40)));
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(VERTICAL);
        Words says = new Words(c, n);
        words.addView(one(c, says.title, 16, Parts.WHITE, 600));
        if (!TextUtils.isEmpty(says.body)) words.addView(one(c, says.body, 14.5f, 0xD9FFFFFF, 450));
        LayoutParams p = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(c, 13);
        top.addView(words, p);
        if (says.ticking) {
            Chronometer clock = new Chronometer(c);
            clock.setTextSize(26);
            clock.setTextColor(Parts.WHITE);
            clock.setTypeface(c.getResources().getFont(org.dumbify.look.R.font.figtree));
            clock.setFontVariationSettings("'wght' 600");
            clock.setFontFeatureSettings("tnum");
            clock.setCountDown(says.down);
            clock.setBase(says.base);
            clock.start();                              // it stops by itself when the panel goes
            top.addView(clock);
        }
        addView(top);

        if (it.actions != null) {
            LinearLayout buttons = new LinearLayout(c);
            for (int i = 0; i < Math.min(3, it.actions.length); i++) {
                Notification.Action a = it.actions[i];
                if (TextUtils.isEmpty(a.title) || a.actionIntent == null) continue;
                boolean answer = words(a) != null;
                TextView b = text(c, answer ? c.getString(R.string.reply) : a.title.toString(), 14, Parts.WHITE, 600);
                b.setSingleLine();
                b.setEllipsize(TextUtils.TruncateAt.END);
                b.setGravity(Gravity.CENTER);
                b.setMinHeight(dp(c, 48));
                GradientDrawable g = new GradientDrawable();
                boolean call = WaitingService.ringing(n) && Notification.CATEGORY_CALL.equals(it.category) && it.actions.length > 1;
                g.setColor(!call ? 0x24FFFFFF : i == 0 ? 0xDBB03028 : 0xDB37775A);       // decline, answer: the launcher's colours
                g.setCornerRadius(dp(c, 24));
                b.setBackground(g);
                b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
                Parts.press(b);
                b.setOnClickListener(v -> { if (answer) answering.to(this, a); else send(a.actionIntent); });
                LayoutParams bp = new LayoutParams(0, dp(c, 48), 1);
                if (buttons.getChildCount() > 0) bp.leftMargin = dp(c, 8);
                buttons.addView(b, bp);
            }
            LayoutParams q = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            q.topMargin = dp(c, 11);
            if (buttons.getChildCount() > 0) addView(buttons, q);
        }
        setOnClickListener(v -> {
            PendingIntent open = it.contentIntent != null ? it.contentIntent : it.fullScreenIntent;
            if (open != null) send(open);
            if ((it.flags & Notification.FLAG_AUTO_CANCEL) != 0) WaitingService.dismiss(note);
            opened.run();
        });
    }

    String key() { return note.getKey(); }

    private static RemoteInput words(Notification.Action a) {
        if (a.getRemoteInputs() != null) for (RemoteInput r : a.getRemoteInputs()) if (r.getAllowFreeFormInput()) return r;
        return null;
    }

    /** Android's phone app doesn't say so itself, except in the name of its channel. */
    private static boolean missed(Notification it) { return Notification.CATEGORY_MISSED_CALL.equals(it.category) || String.valueOf(it.getChannelId()).endsWith("missed_call"); }

    /** What everyone has a sign for looks the same whichever app it comes from. 0: the app's own says it better. */
    private static int sign(Notification it) {
        if (missed(it)) return R.drawable.glyph_phone;
        if (it.category == null) return 0;
        return switch (it.category) {
            case Notification.CATEGORY_MESSAGE -> R.drawable.glyph_message;
            case Notification.CATEGORY_CALL -> R.drawable.glyph_phone;
            case Notification.CATEGORY_EMAIL -> R.drawable.glyph_mail;
            case Notification.CATEGORY_NAVIGATION -> R.drawable.glyph_location;
            case Notification.CATEGORY_VOICEMAIL -> R.drawable.glyph_voice;
            default -> 0;
        };
    }

    private static TextView one(Context c, CharSequence words, float size, int color, int weight) {
        TextView t = text(c, words, size, color, weight);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private void send(PendingIntent what) { send(what, null); }

    private void send(PendingIntent what, Intent fill) {
        try {
            what.send(getContext(), 0, fill, null, null, null, ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS).toBundle());
        } catch (PendingIntent.CanceledException e) {
            gone.run();                                 // the app took it back
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { fromX = e.getRawX(); fromY = e.getRawY(); sliding = false; }
        return begins(e);
    }

    private boolean begins(MotionEvent e) {
        float x = Math.abs(e.getRawX() - fromX), y = Math.abs(e.getRawY() - fromY);
        if (!sliding && e.getActionMasked() == MotionEvent.ACTION_MOVE && note.isClearable() && x > ViewConfiguration.get(getContext()).getScaledTouchSlop() && x > y * 1.4f) {
            sliding = true;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        return sliding;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!begins(e)) return super.onTouchEvent(e);
        setPressed(false);
        cancelLongPress();
        float x = e.getRawX() - fromX;
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            setTranslationX(x);
            setAlpha(1 - Math.min(Math.abs(x) / getWidth(), 1));
        } else if (Math.abs(x) > getWidth() * .3f && e.getActionMasked() == MotionEvent.ACTION_UP) {
            animate().translationX(Math.signum(x) * getWidth()).alpha(0).setDuration(170).withEndAction(() -> { WaitingService.dismiss(note); gone.run(); });
        } else {
            animate().translationX(0).alpha(1).setDuration(300).setInterpolator(Parts.EASE);
        }
        return true;
    }
}
