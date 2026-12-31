package org.dumbify.notes;

import static org.dumbify.look.Parts.dp;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** One note. It saves itself. Left empty, it was never there. */
public final class EditActivity extends GlassActivity {
    static final String ID = "note";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable save = this::save, loaded = this::loaded;
    private String id, given;
    private boolean filled, gone;
    private Paper paper;
    private ImageView pin, undo, redo;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        setTitle(R.string.note);
        id = state != null ? state.getString(ID) : getIntent().getStringExtra(ID);
        if (id == null) { id = Shelf.fresh(); given = given(getIntent()); }

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(Parts.button(this, R.drawable.glyph_chevron_left, getString(R.string.back), this::finish));
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        pin = Parts.button(this, R.drawable.glyph_pin, getString(R.string.pin), () -> { save(); Shelf.Note n = Shelf.find(id); if (n != null) { Shelf.pin(this, n, !n.pinned()); pinned(true); } });
        bar.addView(pin);
        ImageView[] more = {null};
        more[0] = Parts.button(this, R.drawable.glyph_more, getString(R.string.more), () -> { save(); List<Over.Item> can = MainActivity.can(this, Shelf.find(id), this::threw); if (!can.isEmpty()) { keys(false); Over.menu(more[0], can); } });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(this, 52), dp(this, 52));
        p.leftMargin = dp(this, 10);
        bar.addView(more[0], p);
        page.addView(bar, box(0, 0, 0));

        scroll.setFillViewport(true);
        paper = new Paper(this, this::typed);
        paper.setHint(R.string.write);
        LinearLayout.LayoutParams q = box(8, 16, 8);
        q.height = 0;
        q.weight = 1;
        paper.setMinHeight(dp(this, 260));
        page.addView(paper, q);

        LinearLayout tools = new LinearLayout(this);
        tools.setClipChildren(false);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        undo = Parts.button(this, R.drawable.glyph_undo, getString(R.string.undo), () -> paper.undo());
        redo = Parts.button(this, R.drawable.glyph_redo, getString(R.string.redo), () -> paper.redo());
        View[] all = {Parts.button(this, R.drawable.glyph_check_circle, getString(R.string.to_tick), () -> paper.turn(Lines.OPEN)), Parts.button(this, R.drawable.glyph_bullets, getString(R.string.dots), () -> paper.turn(Lines.DOT)), new View(this), undo, redo};
        for (int i = 0; i < all.length; i++) {
            LinearLayout.LayoutParams t = i == 2 ? new LinearLayout.LayoutParams(0, 1, 1) : new LinearLayout.LayoutParams(dp(this, 52), dp(this, 52));
            if (i > 0) t.leftMargin = dp(this, 10);
            tools.addView(all[i], t);
        }
        dock(tools);
        if (state == null) rise();
        steps();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putString(ID, id); }
    @Override protected void onStart() { super.onStart(); Shelf.watch(this, loaded); loaded(); }
    @Override protected void onStop() { save(); Shelf.unwatch(loaded); super.onStop(); }
    @Override protected void onPause() { save(); super.onPause(); }

    /** What another app handed over, as text. */
    private String given(Intent i) {
        String said = Intent.ACTION_PROCESS_TEXT.equals(i.getAction()) ? String.valueOf(i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)) : Intent.ACTION_SEND.equals(i.getAction()) && i.getCharSequenceExtra(Intent.EXTRA_TEXT) != null ? i.getCharSequenceExtra(Intent.EXTRA_TEXT).toString() : null;
        String about = i.getStringExtra(Intent.EXTRA_SUBJECT);
        if (said != null) return Lines.in(about == null || about.isBlank() || said.startsWith(about) ? said : about + "\n" + said);
        Uri file = Intent.ACTION_SEND.equals(i.getAction()) ? i.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class) : null;
        if (file == null) return null;
        try (InputStream in = getContentResolver().openInputStream(file)) {
            return in == null ? null : Lines.in(new String(in.readNBytes(1 << 20), StandardCharsets.UTF_8));
        } catch (IOException | SecurityException e) {
            android.util.Log.w("DumbifyNotes", "can't read what was shared", e);
            return null;
        }
    }

    /** Once all notes are read, or right away. */
    private void loaded() {
        if (filled || !Shelf.read()) return;
        filled = true;
        Shelf.Note n = Shelf.find(id);
        if (n != null) paper.set(n.text());
        else if (given != null) { paper.set(given); save(); }
        else {
            paper.requestFocus();
            paper.postDelayed(() -> keys(true), 350);
        }
        pinned(false);
        steps();
    }

    private void keys(boolean on) {
        if (paper.getWindowInsetsController() == null) return;
        if (on) paper.getWindowInsetsController().show(WindowInsets.Type.ime()); else paper.getWindowInsetsController().hide(WindowInsets.Type.ime());
    }

    private void typed() {
        main.removeCallbacks(save);
        main.postDelayed(save, 500);
        steps();
        paper.post(this::follow);
    }

    /** The line being written stays above the keyboard. */
    private void follow() {
        if (paper.getLayout() == null || !paper.hasFocus() || paper.getSelectionEnd() < 0) return;
        int l = paper.getLayout().getLineForOffset(paper.getSelectionEnd());
        paper.requestRectangleOnScreen(new android.graphics.Rect(0, paper.getLayout().getLineTop(l), 1, paper.getLayout().getLineBottom(l) + dp(this, 80)));
    }

    private void steps() {
        for (ImageView v : new ImageView[] {undo, redo}) {
            boolean can = v == undo ? paper.canUndo() : paper.canRedo();
            if (v.isEnabled() == can && v.getImageAlpha() == (can ? 255 : 90)) continue;
            v.setEnabled(can);
            v.setImageAlpha(can ? 255 : 90);
        }
    }

    private void pinned(boolean softly) {
        Shelf.Note n = Shelf.find(id);
        boolean on = n != null && n.pinned();
        if (softly) Parts.change(pin, on ? R.drawable.glyph_pin_on : R.drawable.glyph_pin, getString(on ? R.string.unpin : R.string.pin));
        else { pin.setImageResource(on ? R.drawable.glyph_pin_on : R.drawable.glyph_pin); pin.setContentDescription(getString(on ? R.string.unpin : R.string.pin)); }
        pin.setColorFilter(on ? Accent.light() : Parts.WHITE);
    }

    private void save() {
        main.removeCallbacks(save);
        if (!filled || gone) return;
        String words = paper.words();
        Shelf.Note n = Shelf.find(id);
        if (words.isBlank()) { if (n != null) Shelf.delete(this, new ArrayList<>(List.of(n))); return; }
        if (n != null && n.text().equals(words)) return;
        long now = System.currentTimeMillis();
        Shelf.put(this, new Shelf.Note(id, words, n == null ? now : n.made(), now, n != null && n.pinned(), n == null ? 0 : n.trashed()));
    }

    private void threw() { gone = true; finish(); }
}
