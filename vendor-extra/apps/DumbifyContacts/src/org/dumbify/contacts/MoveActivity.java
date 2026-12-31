package org.dumbify.contacts;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.accounts.Account;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract.Contacts;
import android.provider.SimPhonebookContract.ElementaryFiles;
import android.provider.SimPhonebookContract.SimRecords;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Contacts from another phone, from a SIM card, and all of them out to a file. Nothing is added before it says how many there are. */
public final class MoveActivity extends GlassActivity {
    private static final int OPEN = 1, KEEP = 2, SIM = 3;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView said;
    private volatile boolean busy;

    /** Goes over everyone in a file or a SIM card, one at a time. Done twice: to count, then to add. */
    private interface Source { void each(Consumer<Vcard> to) throws IOException; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            startActivity(new Intent(this, MainActivity.class));                 // which asks for it
            finish();
            return;
        }
        title(R.string.move_title);
        LinearLayout a = panel();
        row(a, R.drawable.glyph_file, R.string.from_file, getString(R.string.from_file_text), arrow()).setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/vcard", "text/x-vcard", "text/directory", "application/octet-stream"}), OPEN));
        line(a);
        row(a, R.drawable.glyph_sim, R.string.from_sim, null, arrow()).setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) look(this::sim);
            else requestPermissions(new String[] {Manifest.permission.READ_PHONE_STATE}, SIM);
        });
        LinearLayout b = panel();
        row(b, R.drawable.glyph_download, R.string.to_file, getString(R.string.to_file_text), arrow()).setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/x-vcard").putExtra(Intent.EXTRA_TITLE, "contacts-" + java.time.LocalDate.now() + ".vcf"), KEEP));
        said = text(this, "", 17, Parts.WHITE, 550);
        said.setGravity(Gravity.CENTER);
        said.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if (state == null) rise();
        if (state == null && getIntent().getData() != null) { Uri u = getIntent().getData(); look(to -> file(u, to)); }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (code == OPEN) look(to -> file(u, to)); else keep(u);
    }

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] answer) {
        if (code == SIM && answer.length > 0 && answer[0] == PackageManager.PERMISSION_GRANTED) look(this::sim);
    }

    private void file(Uri u, Consumer<Vcard> to) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(u)) {
            if (in == null) throw new IOException("nothing there");
            Vcard.read(new BufferedReader(new InputStreamReader(in, StandardCharsets.ISO_8859_1), 1 << 16), to);
        }
    }

    private void sim(Consumer<Vcard> to) {
        List<Integer> cards = new ArrayList<>();
        try (Cursor q = getContentResolver().query(ElementaryFiles.CONTENT_URI, new String[] {ElementaryFiles.SUBSCRIPTION_ID, ElementaryFiles.EF_TYPE}, null, null, null)) {
            while (q != null && q.moveToNext()) if (q.getInt(1) == ElementaryFiles.EF_ADN) cards.add(q.getInt(0));
        }
        for (int card : cards) try (Cursor q = getContentResolver().query(SimRecords.getContentUri(card, ElementaryFiles.EF_ADN), new String[] {SimRecords.NAME, SimRecords.PHONE_NUMBER}, null, null, null)) {
            while (q != null && q.moveToNext()) {
                Vcard v = new Vcard();
                v.name = q.isNull(0) ? "" : q.getString(0).trim();
                if (!q.isNull(1) && !q.getString(1).isBlank()) v.numbers.add(new Vcard.Item(q.getString(1), "mobile"));
                if (!v.name.isEmpty() || !v.numbers.isEmpty()) to.accept(v);
            }
        }
    }

    // ---- What it says at the bottom

    private void say(String words, View... under) {
        Parts.unfold((ViewGroup) foot.getParent());
        said.setText(words);
        said.setPadding(dp(this, 8), dp(this, 6), dp(this, 8), dp(this, under.length == 0 ? 10 : 4));
        if (said.getParent() != null) ((ViewGroup) said.getParent()).removeView(said);
        View[] all = new View[under.length + 1];
        all[0] = said;
        System.arraycopy(under, 0, all, 1, under.length);
        pin(all);
    }

    private static String number(int n) { return NumberFormat.getInstance().format(n); }
    private String many(int what, int n) { return getResources().getQuantityString(what, n, number(n)); }

    private void look(Source from) {
        if (busy) return;
        busy = true;
        say(getString(R.string.looking));
        new Thread(() -> {
            int[] n = {0};
            String wrong = null;
            try {
                from.each(v -> n[0]++);
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("DumbifyContacts", "can't read it", e);
                wrong = getString(R.string.cant_read);
            }
            String said = wrong != null ? wrong : n[0] == 0 ? getString(R.string.nothing_found) : null;
            main.post(() -> {
                busy = false;
                if (isDestroyed()) return;
                if (said != null) { say(said); return; }
                LinearLayout two = new LinearLayout(this);
                two.addView(Parts.pill(this, R.drawable.glyph_close, getString(R.string.cancel), Parts.QUIET, () -> { unpin(); }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                p.leftMargin = dp(this, 10);
                two.addView(Parts.pill(this, R.drawable.glyph_person_plus, getString(R.string.add_all), Accent.main(), () -> add(from, n[0])), p);
                say(many(R.plurals.add_them, n[0]), two);
            });
        }).start();
    }

    private void add(Source from, int all) {
        if (busy) return;
        busy = true;
        say(getString(R.string.adding, number(0), number(all)));
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            int[] n = {0, 0, 0};                        // added, here already, failed
            long[] told = {0};
            boolean whole = true;
            try {
                List<Account> places = People.places(this);
                Set<String> known = People.known(this);
                from.each(v -> {
                    if (People.here(v, known)) n[1]++;
                    else try {
                        People.add(this, v, places.get(0));
                        n[0]++;
                    } catch (Exception e) {
                        android.util.Log.w("DumbifyContacts", "one not added", e);
                        n[2]++;
                    }
                    long now = android.os.SystemClock.uptimeMillis();
                    if (now - told[0] < 200) return;
                    told[0] = now;
                    int at = n[0] + n[1] + n[2];
                    main.post(() -> { if (busy) said.setText(getString(R.string.adding, number(at), number(all))); });
                });
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("DumbifyContacts", "stopped halfway", e);
                whole = false;
            }
            String done = many(R.plurals.added, n[0]) + (n[1] > 0 ? " " + many(R.plurals.known, n[1]) : "") + (n[2] > 0 ? " " + many(R.plurals.failed, n[2]) : "") + (whole ? "" : " " + getString(R.string.cant_read));
            main.post(() -> { busy = false; getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (!isDestroyed()) say(done); });
        }).start();
    }

    /** Android itself writes each person as a card. They only have to be put one after the other. */
    private void keep(Uri to) {
        if (busy) return;
        busy = true;
        say(getString(R.string.looking));
        new Thread(() -> {
            String done;
            int n = 0;
            try (OutputStream out = getContentResolver().openOutputStream(to, "wt")) {
                for (People.Person p : People.all(this, "")) {
                    try (InputStream in = getContentResolver().openInputStream(Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, Uri.encode(p.key())))) { in.transferTo(out); }
                    n++;
                }
                done = many(R.plurals.saved, n);
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("DumbifyContacts", "not saved", e);
                done = getString(R.string.cant_save);
            }
            String words = done;
            main.post(() -> { busy = false; if (!isDestroyed()) say(words); });
        }).start();
    }
}
