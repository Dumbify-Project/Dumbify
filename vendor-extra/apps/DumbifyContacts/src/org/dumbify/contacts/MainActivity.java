package org.dumbify.contacts;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.Face;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Everyone, favourites first. Also asks "add to whom?" when another app has a number to put somewhere. */
public final class MainActivity extends GlassActivity {
    private static final int ASK = 1;
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable read = this::read;
    private final ContentObserver changes = new ContentObserver(main) {
        @Override public void onChange(boolean self) { main.removeCallbacks(read); main.postDelayed(read, 200); }
    };
    private final List<Object> rows = new ArrayList<>();            // a heading is a String, a person a Person
    private final Rows adapter = new Rows();
    private EditText search;
    private TextView nobody, move;
    private boolean choosing, loaded;
    private int asked;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        choosing = Intent.ACTION_INSERT_OR_EDIT.equals(getIntent().getAction());
        title(choosing ? R.string.to_whom : R.string.contacts);
        nobody = text(this, "", 17, Parts.SOFT, 500);
        nobody.setVisibility(View.GONE);
        page.addView(nobody, box(8, 14, 8));
        move = Parts.pill(this, R.drawable.glyph_people, getString(R.string.move), Parts.QUIET, () -> go(new Intent(this, MoveActivity.class)));
        move.setTextSize(16);
        list(adapter);
        if (!choosing) {
            LinearLayout end = new LinearLayout(this);
            end.setPadding(dp(this, 16), dp(this, 26), dp(this, 16), dp(this, 8));
            end.addView(move, new LinearLayout.LayoutParams(-1, -2));
            list.addFooterView(end, null, false);
        }

        // At the bottom, where the thumb is.
        search = Parts.field(this, R.drawable.glyph_search, R.string.search, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setSingleLine();
        search.setMinHeight(dp(this, 54));
        search.setBackground(Parts.round(this, 0x40000000, 27));
        search.setPadding(dp(this, 22), 0, dp(this, 22), 0);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { main.removeCallbacks(read); main.postDelayed(read, 90); }
        });
        LinearLayout bar = new LinearLayout(this);
        bar.addView(search, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(this, 10);
        TextView add = Parts.pill(this, R.drawable.glyph_plus, getString(R.string.add), Accent.main(), () -> go(carry(new Intent(this, EditActivity.class).setAction(Intent.ACTION_INSERT))));
        add.setMinWidth(dp(this, 96));
        bar.addView(add, p);
        pin(bar);
        if (state == null) rise();
        if (!allowed()) { ask(); if (state == null) requestPermissions(new String[] {Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, ASK); }
    }

    /** What the other app wants added goes along to the next page. */
    private Intent carry(Intent to) {
        if (choosing && getIntent().getExtras() != null) to.putExtras(getIntent().getExtras());
        return to;
    }

    private void go(Intent i) {
        startActivity(i);
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
        if (choosing) finish();
    }

    @Override protected void onStart() {
        super.onStart();
        if (allowed()) { getContentResolver().registerContentObserver(ContactsContract.AUTHORITY_URI, true, changes); read(); }
    }

    @Override protected void onStop() {
        super.onStop();
        getContentResolver().unregisterContentObserver(changes);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        reader.shutdown();
    }

    // ---- Permission

    private boolean allowed() { return checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED; }

    private void ask() {
        say(getString(R.string.ask));
        move.setText(R.string.allow);
        move.setOnClickListener(v -> {
            if (shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) requestPermissions(new String[] {Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, ASK);
            else startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        });
    }

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] said) { if (allowed()) recreate(); }

    private void say(String words) {
        nobody.setText(words);
        nobody.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---- Everyone

    private void read() {
        if (!allowed() || reader.isShutdown()) return;
        String like = search.getText().toString();
        int now = ++asked;
        reader.execute(() -> {
            if (now != asked) return;                                   // more has been typed since
            List<Object> found = new ArrayList<>();
            List<People.Person> all = People.all(this, like);
            if (like.isBlank()) {
                List<People.Person> stars = all.stream().filter(People.Person::star).toList();
                if (!stars.isEmpty()) { found.add(getString(R.string.favourites)); found.addAll(stars); }
                String last = "";
                for (People.Person p : all) {
                    String l = letter(p.name());
                    if (!l.equals(last)) found.add(last = l);
                    found.add(p);
                }
            } else found.addAll(all);
            main.post(() -> {
                if (now != asked) return;
                if (!found.equals(rows)) {
                    rows.clear();
                    rows.addAll(found);
                    adapter.notifyDataSetChanged();
                    if (!like.isBlank()) list.setSelection(0);
                }
                say(!found.isEmpty() ? "" : getString(like.isBlank() ? R.string.nobody : R.string.nobody_found));
                if (!loaded) { list.setAlpha(0); list.animate().alpha(1).setDuration(260); }
                loaded = true;
            });
        });
    }

    /** É goes with E. Numbers and signs go together at #. */
    private static String letter(String name) {
        if (name.isEmpty()) return "#";
        String s = Normalizer.normalize(name.substring(0, name.offsetByCodePoints(0, 1)), Normalizer.Form.NFD);
        return Character.isLetter(s.codePointAt(0)) ? new String(Character.toChars(s.codePointAt(0))).toUpperCase(Locale.getDefault()) : "#";
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof String ? 0 : 1; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }          // each row answers touch itself

        @Override public View getView(int i, View old, ViewGroup in) {
            if (rows.get(i) instanceof String s) {
                TextView t = old instanceof TextView o ? o : Parts.heading(MainActivity.this, "");
                t.setPadding(dp(MainActivity.this, 28), dp(MainActivity.this, 18), 0, dp(MainActivity.this, 4));
                t.setTextColor(Accent.light());
                t.setText(s);
                return t;
            }
            People.Person p = (People.Person) rows.get(i);
            LinearLayout row = old instanceof LinearLayout o ? o : row();
            Faces.show(MainActivity.this, (Face) row.getChildAt(0), p.name(), p.photo());
            ((TextView) row.getChildAt(1)).setText(p.name().isEmpty() ? getString(R.string.unnamed) : p.name());
            row.setOnClickListener(v -> go(choosing ? carry(new Intent(Intent.ACTION_EDIT, p.uri(), MainActivity.this, EditActivity.class)) : new Intent(Intent.ACTION_VIEW, p.uri(), MainActivity.this, PersonActivity.class)));
            return row;
        }

        private LinearLayout row() {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(MainActivity.this, 24), dp(MainActivity.this, 7), dp(MainActivity.this, 24), dp(MainActivity.this, 7));
            row.addView(new Face(MainActivity.this), new LinearLayout.LayoutParams(dp(MainActivity.this, 44), dp(MainActivity.this, 44)));
            TextView name = text(MainActivity.this, "", 18, Parts.WHITE, 550);
            name.setSingleLine();
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            p.leftMargin = dp(MainActivity.this, 16);
            row.addView(name, p);
            Parts.press(row);
            return row;
        }
    }
}
