package org.dumbify.torrents;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.More;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One torrent: what is in it, which of that is wanted, and how far it is. Also where links and torrent files from other apps arrive. */
public final class TorrentActivity extends GlassActivity {
    static final String ID = "id";
    private static final int MOST = 10 << 20;
    private final Runnable told = this::fill;
    private String id;
    private TextView name, how, about, main_;
    private More.Progress far;
    private LinearLayout files;
    private ImageView more, turn;
    private boolean[] want;
    private List<Line> lines = List.of();
    private Engine.State was;
    private boolean closing;

    private record Line(LinearLayout row, More.Check check, TextView under, int at) {}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        setTitle(R.string.torrent);
        LinearLayout bar = new LinearLayout(this);
        bar.addView(Parts.button(this, R.drawable.glyph_chevron_left, getString(R.string.back), this::finish));
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        turn = Parts.button(this, R.drawable.glyph_pause, getString(R.string.pause), () -> { Engine.Item i = Engine.find(id); if (i != null) { if (i.state() == Engine.State.FAILED) Engine.again(this, id); else Engine.pause(this, id, i.state() != Engine.State.PAUSED); } });
        bar.addView(turn);
        more = Parts.button(this, R.drawable.glyph_more, getString(R.string.more), () -> { Engine.Item i = Engine.find(id); if (i != null) Over.menu(more, MainActivity.can(this, i, this::finish)); });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(this, 52), dp(this, 52));
        p.leftMargin = dp(this, 10);
        bar.addView(more, p);
        page.addView(bar, box(0, 0, 0));
        name = text(this, getString(R.string.one_moment), 25, Parts.WHITE, 650);
        name.setAccessibilityHeading(true);
        page.addView(name, box(8, 14, 8));
        how = text(this, "", 15.5f, Parts.SOFT, 500);
        how.setFontFeatureSettings("tnum");
        page.addView(how, box(8, 6, 8));
        far = new More.Progress(this);
        page.addView(far, box(8, 14, 8));
        about = text(this, "", 14.5f, Parts.SOFT, 480);
        page.addView(about, box(8, 12, 8));
        files = Parts.glass(this);
        files.setVisibility(View.GONE);
        page.addView(files, box(0, 18, 0));
        turn.setVisibility(View.INVISIBLE);
        far.show(-1);
        id = state != null ? state.getString(ID) : getIntent().getStringExtra(ID);
        if (id == null) come(getIntent());
        if (state == null) rise();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putString(ID, id); }
    @Override protected void onStart() { super.onStart(); Engine.watch(told); if (id != null) Engine.look(this, id); fill(); }
    @Override protected void onStop() { Engine.unwatch(told); super.onStop(); }

    // ---- A link or a file from somewhere

    private void come(Intent i) {
        Uri u = i.getData();
        String s = u != null ? u.toString() : i.getStringExtra(Intent.EXTRA_TEXT) == null ? "" : i.getStringExtra(Intent.EXTRA_TEXT).strip();
        if (s.toLowerCase(Locale.ROOT).startsWith("magnet:")) { Engine.add(this, s, this::came); return; }
        if (!s.matches("(?i)(https?|content)://.*")) { bad(); return; }
        new Thread(() -> {
            byte[] b = null;
            try { b = s.toLowerCase(Locale.ROOT).startsWith("http") ? fetch(s) : read(getContentResolver().openInputStream(Uri.parse(s))); }
            catch (IOException | RuntimeException e) { android.util.Log.w("DumbifyTorrents", "can't get it", e); }
            byte[] got = b;
            runOnUiThread(() -> { if (isDestroyed()) return; if (got == null || got.length == 0 || got[0] != 'd') bad(); else Engine.add(this, got, this::came); });
        }).start();
    }

    private static byte[] read(InputStream in) throws IOException {
        if (in == null) return null;
        try (in) { byte[] b = in.readNBytes(MOST + 1); return b.length > MOST ? null : b; }
    }

    /** Only over a line nobody can listen in on or change. */
    private static byte[] fetch(String s) throws IOException {
        for (int hops = 0; hops < 6; hops++) {
            URI at = URI.create(s);
            if (!"https".equalsIgnoreCase(at.getScheme())) throw new IOException("not https");
            HttpURLConnection h = (HttpURLConnection) at.toURL().openConnection();
            h.setConnectTimeout(20_000);
            h.setReadTimeout(30_000);
            h.setInstanceFollowRedirects(false);
            h.setRequestProperty("User-Agent", "Dumbify");
            int code = h.getResponseCode();
            if (code / 100 == 3 && h.getHeaderField("Location") != null) { s = at.resolve(h.getHeaderField("Location")).toString(); h.disconnect(); continue; }
            if (code != 200) throw new IOException("answer " + code);
            return read(h.getInputStream());
        }
        throw new IOException("sent around in circles");
    }

    private void came(String got) {
        if (isDestroyed()) return;
        if (got == null) { bad(); return; }
        id = got;
        Engine.look(this, id);
        fill();
    }

    private void bad() {
        Parts.say(name, getString(R.string.no_torrent));
        Parts.say(how, getString(R.string.no_torrent_text));
        far.setVisibility(View.GONE);
        more.setVisibility(View.INVISIBLE);
    }

    // ---- Showing

    private void fill() {
        if (id == null || !Engine.read()) return;
        Engine.Item i = Engine.find(id);
        if (i == null) { if (was != null && !closing) { closing = true; finish(); } return; }
        boolean first = was == null, other = was != i.state(), choosing = i.state() == Engine.State.CHOOSE;
        if (!i.name().contentEquals(name.getText())) { if (first) name.setText(i.name()); else Parts.say(name, i.name()); }
        String s = Say.how(this, i);
        if (other && !first) Parts.say(how, s); else put(how, s);
        how.setTextColor(i.state() == Engine.State.FAILED ? 0xFFFF9C8F : Parts.SOFT);
        boolean done = i.state() == Engine.State.DONE || i.state() == Engine.State.SHARING, running = !done && !choosing && i.state() != Engine.State.MOVING;
        // Taking the button away makes room by itself. Two of these at once get in each other's way.
        if (other && (main_ == null || choosing)) Parts.unfold(page);
        far.setVisibility(done || choosing ? View.GONE : View.VISIBLE);
        far.show(i.state() == Engine.State.LOOKING || i.state() == Engine.State.MOVING ? -1 : i.part());
        turn.setVisibility(running ? View.VISIBLE : View.INVISIBLE);
        boolean stands = i.state() == Engine.State.PAUSED || i.state() == Engine.State.FAILED;
        Parts.change(turn, i.state() == Engine.State.FAILED ? R.drawable.glyph_refresh : stands ? R.drawable.glyph_play : R.drawable.glyph_pause, getString(i.state() == Engine.State.FAILED ? R.string.again : stands ? R.string.resume : R.string.pause));
        String a = i.state() == Engine.State.LOOKING ? getString(R.string.looking_text) : choosing ? "" : (i.peers() > 0 ? getResources().getQuantityString(R.plurals.peers, i.peers(), i.peers()) + "  ·  " : "") + (i.shared() > 0 ? getString(R.string.gave, Say.size(this, i.shared())) + "  ·  " : "") + (done ? getString(R.string.where) : getString(R.string.shares));
        put(about, a);
        if ((about.getVisibility() == View.GONE) != a.isEmpty()) about.setVisibility(a.isEmpty() ? View.GONE : View.VISIBLE);
        was = i.state();
        if (i.parts().isEmpty()) return;
        if (want == null || want.length != i.parts().size() || first) { want = new boolean[i.parts().size()]; for (int k = 0; k < want.length; k++) want[k] = i.parts().get(k).wanted(); }
        if (lines.isEmpty()) rows(i);
        for (Line l : lines) {
            Engine.Part p = i.parts().get(l.at());
            put(l.under(), choosing || done ? Say.size(this, p.size()) : !p.wanted() ? getString(R.string.not_wanted) : p.done() >= p.size() ? Say.size(this, p.size()) : getString(R.string.of, Math.round(100f * p.done() / Math.max(1, p.size())) + "%", Say.size(this, p.size())));
        }
        buttons(i);
    }

    /** Only when it is something else: a page that says the same again and again can't be read out. */
    static void put(TextView t, String words) { if (!words.contentEquals(t.getText())) t.setText(words); }

    private void rows(Engine.Item i) {
        List<Line> out = new ArrayList<>();
        files.removeAllViews();
        for (int k = 0; k < i.parts().size(); k++) {
            Engine.Part p = i.parts().get(k);
            if (p.path().isEmpty()) continue;                       // only there to fill up
            if (out.size() == 400) { files.addView(text(this, getString(R.string.too_many, i.parts().size() - 400), 14.5f, Parts.SOFT, 500), box(20, 14, 20)); break; }
            int at = k;
            if (!out.isEmpty()) line(files);
            More.Check c = new More.Check(this, want[k], false);
            LinearLayout r = row(files, sign(p.path()), R.string.torrent, " ", c);
            TextView n = (TextView) ((LinearLayout) r.getChildAt(1)).getChildAt(0);
            n.setText(p.path().substring(p.path().lastIndexOf('/') + 1));
            n.setTextSize(16);
            n.setMaxLines(2);
            n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            Parts.asSwitch(r, () -> want[at]);
            r.setOnClickListener(v -> tap(at));
            r.setOnLongClickListener(v -> { flip(at); return true; });
            c.setOnClickListener(v -> flip(at));
            out.add(new Line(r, c, r.findViewById(android.R.id.summary), k));
        }
        files.setVisibility(View.VISIBLE);
        lines = out;
    }

    private static int sign(String path) {
        String t = type(path);
        return t.startsWith("audio") ? R.drawable.glyph_music : t.startsWith("video") ? R.drawable.glyph_video : t.startsWith("image") ? R.drawable.glyph_photo : t.startsWith("text") || t.endsWith("pdf") ? R.drawable.glyph_document : R.drawable.glyph_file;
    }

    private static String type(String path) {
        String t = MimeTypeMap.getSingleton().getMimeTypeFromExtension(path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
        return t == null ? "application/octet-stream" : t;
    }

    private void flip(int at) {
        want[at] = !want[at];
        for (Line l : lines) if (l.at() == at) l.check().set(want[at]);
        Engine.Item i = Engine.find(id);
        if (i != null) buttons(i);
    }

    /** A file that is there opens. Any other is ticked or not. */
    private void tap(int at) {
        Engine.Item i = Engine.find(id);
        if (i == null || at >= i.parts().size()) return;
        Engine.Part p = i.parts().get(at);
        if (i.state() != Engine.State.DONE && i.state() != Engine.State.SHARING || !p.wanted()) { flip(at); return; }
        File f = new File(i.folder(), p.path());
        android.media.MediaScannerConnection.scanFile(this, new String[] {f.getPath()}, null, (path, uri) -> runOnUiThread(() -> {
            try {
                if (uri == null) throw new android.content.ActivityNotFoundException();
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, type(path)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            } catch (android.content.ActivityNotFoundException e) {
                Over.alert(this, null, getString(R.string.no_app), getString(R.string.where), List.of(new Over.Answer(getString(R.string.ok), false, null)));
            }
        }));
    }

    /** One button, when there is something to decide. */
    private void buttons(Engine.Item i) {
        long size = 0, extra = 0;
        boolean changed = false;
        for (int k = 0; k < want.length; k++) {
            Engine.Part p = i.parts().get(k);
            if (want[k]) { size += p.size(); extra += p.size() - p.done(); }
            changed |= want[k] != p.wanted() && !p.path().isEmpty();
        }
        boolean choosing = i.state() == Engine.State.CHOOSE;
        if (!choosing && !changed || i.state() == Engine.State.MOVING) { unpin(); main_ = null; return; }
        boolean fits = extra + (200L << 20) < Engine.room();
        String words = size == 0 ? getString(R.string.pick_one) : !fits ? getString(R.string.no_room, Say.size(this, extra)) : choosing ? getString(R.string.download, Say.size(this, size)) : getString(R.string.change);
        if (main_ == null) {
            main_ = Parts.pill(this, R.drawable.glyph_download, words, Accent.main(), () -> { if (!main_.isEnabled()) return; Engine.begin(this, id, want.clone()); });
            pin(main_);
        } else if (!words.contentEquals(main_.getText())) main_.setText(words);
        main_.setEnabled(size > 0 && fits);
        main_.setAlpha(size > 0 && fits ? 1 : .55f);
    }
}
