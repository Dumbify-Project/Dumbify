package org.dumbify.contacts;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.accounts.Account;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Note;
import android.provider.ContactsContract.CommonDataKinds.Organization;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.dumbify.look.Accent;
import org.dumbify.look.Face;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Making and changing a contact. An empty line is always ready for the next number. */
public final class EditActivity extends GlassActivity {
    private static final int PHOTO = 1, NAMES = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS;
    private static final int[] FOR_PHONE = {Phone.TYPE_MOBILE, Phone.TYPE_HOME, Phone.TYPE_WORK, Phone.TYPE_OTHER}, FOR_EMAIL = {Email.TYPE_HOME, Email.TYPE_WORK, Email.TYPE_OTHER};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OnBackInvokedCallback back = this::leaving;
    private People.Card card;
    private Face face;
    private TextView picture;
    private boolean guarded, busy;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            startActivity(new Intent(this, MainActivity.class));                 // which asks for it
            finish();
            return;
        }
        boolean fresh = !Intent.ACTION_EDIT.equals(getIntent().getAction());
        new Thread(() -> {
            People.Card d = fresh ? new People.Card() : People.open(this, getIntent().getData());
            List<Account> places = fresh ? People.places(this) : List.of();
            if (d != null) People.fill(d, getIntent());
            main.post(() -> { if (!isDestroyed()) build(d, places); });
        }).start();
    }

    private void build(People.Card d, List<Account> places) {
        card = d;
        title(d == null || d.id != 0 ? R.string.edit_contact : R.string.new_contact);
        if (d == null || !d.writable) { page.addView(text(this, getString(d == null ? R.string.gone : R.string.read_only), 17, Parts.SOFT, 500), box(8, 14, 8)); return; }

        LinearLayout top = panel(), who = new LinearLayout(this);
        who.setGravity(Gravity.CENTER_VERTICAL);
        who.setPadding(dp(this, 14), dp(this, 14), dp(this, 14), dp(this, 14));
        face = new Face(this);
        Faces.show(this, face, d.name, d.picture);
        who.addView(face, new LinearLayout.LayoutParams(dp(this, 72), dp(this, 72)));
        picture = Parts.pill(this, d.picture == null ? R.drawable.glyph_photo : R.drawable.glyph_close, getString(d.picture == null ? R.string.photo_choose : R.string.photo_remove), Parts.QUIET, this::photo);
        picture.setTextSize(15);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(this, 14);
        who.addView(picture, p);
        top.addView(who);
        EditText name = field(R.drawable.glyph_person, R.string.name, d.name, NAMES, s -> { d.name = s; if (d.picture == null && d.photo == null) face.name(s); });
        name.setTextSize(20);
        p = box(14, 0, 14);
        p.bottomMargin = dp(this, 14);
        top.addView(name, p);

        section(R.string.numbers);
        several(panel(), Phone.CONTENT_ITEM_TYPE, R.string.number, InputType.TYPE_CLASS_PHONE, FOR_PHONE);
        section(R.string.emails);
        several(panel(), Email.CONTENT_ITEM_TYPE, R.string.email, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, FOR_EMAIL);
        section(R.string.more);
        LinearLayout more = panel();
        more.setPadding(dp(this, 14), dp(this, 4), dp(this, 14), dp(this, 14));
        one(more, StructuredPostal.CONTENT_ITEM_TYPE, R.string.address, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        one(more, Organization.CONTENT_ITEM_TYPE, R.string.company, NAMES);
        one(more, Note.CONTENT_ITEM_TYPE, R.string.notes, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);

        if (!places.isEmpty()) d.account = places.get(0);
        if (places.size() > 1) {
            LinearLayout k = panel(), row = row(k, R.drawable.glyph_storage, R.string.kept_in, place(d.account), arrow());
            row.setOnClickListener(v -> {
                d.account = places.get((places.indexOf(d.account) + 1) % places.size());
                Parts.say(row.findViewById(android.R.id.summary), place(d.account));
            });
        }
        buttons();
        rise();
        if (d.id == 0 && d.name.isEmpty()) {
            name.requestFocus();
            name.postDelayed(() -> getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(name, 0), 350);
        }
        touched();
    }

    private String place(Account a) { return a == null ? getString(R.string.phone) : a.name; }

    private EditText field(int glyph, int hint, String words, int kind, Consumer<String> set) {
        EditText e = Parts.field(this, glyph, hint, words, kind);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { set.accept(s.toString()); touched(); }
        });
        return e;
    }

    // ---- Lines

    private void several(LinearLayout in, String kind, int hint, int input, int[] types) {
        in.setPadding(dp(this, 14), dp(this, 4), dp(this, 14), dp(this, 14));
        for (People.Detail x : card.of(kind)) if (x.writable) entry(in, x, hint, input, types);
        next(in, kind, hint, input, types);
    }

    /** The empty line at the end. Once something is in it, another one comes. */
    private void next(LinearLayout in, String kind, int hint, int input, int[] types) {
        People.Detail x = new People.Detail(kind, "", types[Math.min(card.of(kind).size(), types.length - 1)]);
        card.details.add(x);
        boolean[] used = {false};
        EditText e = entry(in, x, hint, input, types);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (used[0] || s.length() == 0) return;
                used[0] = true;
                Parts.unfold(page);
                next(in, kind, hint, input, types);
            }
        });
    }

    /** What to type, and what it is for. Emptying the line removes it. */
    private EditText entry(LinearLayout in, People.Detail x, int hint, int input, int[] types) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        EditText e = field(x.kind.equals(Phone.CONTENT_ITEM_TYPE) ? R.drawable.glyph_phone : R.drawable.glyph_mail, hint, x.value, input, s -> x.value = s);
        row.addView(e, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView[] type = {null};
        type[0] = Parts.pill(this, label(x), Parts.QUIET, () -> {
            int at = -1;
            for (int i = 0; i < types.length; i++) if (types[i] == x.type) at = i;
            x.type = types[(at + 1) % types.length];
            Parts.say(type[0], label(x));
            touched();
        });
        type[0].setTextSize(14);
        type[0].setSingleLine();
        type[0].setMinHeight(dp(this, 48));
        type[0].setMinWidth(dp(this, 92));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(this, 8);
        row.addView(type[0], p);
        in.addView(row, box(0, 10, 0));
        return e;
    }

    private String label(People.Detail x) {
        boolean phone = x.kind.equals(Phone.CONTENT_ITEM_TYPE);
        if (x.type == (phone ? Phone.TYPE_MOBILE : Email.TYPE_MOBILE)) return getString(R.string.mobile);
        if (x.type == (phone ? Phone.TYPE_HOME : Email.TYPE_HOME)) return getString(R.string.home);
        if (x.type == (phone ? Phone.TYPE_WORK : Email.TYPE_WORK)) return getString(R.string.work);
        if (x.type == (phone ? Phone.TYPE_OTHER : Email.TYPE_OTHER)) return getString(R.string.other);
        return (phone ? Phone.getTypeLabel(getResources(), x.type, x.label) : Email.getTypeLabel(getResources(), x.type, x.label)).toString();
    }

    private void one(LinearLayout in, String kind, int hint, int input) {
        People.Detail x = card.of(kind).stream().filter(d -> d.writable).findFirst().orElse(null);
        if (x == null) card.details.add(x = new People.Detail(kind, "", kind.equals(StructuredPostal.CONTENT_ITEM_TYPE) ? StructuredPostal.TYPE_HOME : 0));
        People.Detail y = x;
        EditText e = field(kind.equals(StructuredPostal.CONTENT_ITEM_TYPE) ? R.drawable.glyph_location : kind.equals(Organization.CONTENT_ITEM_TYPE) ? R.drawable.glyph_building : R.drawable.glyph_notes, hint, x.value, input, s -> y.value = s);
        e.setMaxLines(6);
        in.addView(e, box(0, 10, 0));
    }

    // ---- Photo

    private void photo() {
        if (card.photo != null || card.picture != null && !card.noPhoto) {
            card.photo = null;
            card.noPhoto = card.picture != null;
            face.name(card.name);
            Parts.say(picture, R.drawable.glyph_photo, getString(R.string.photo_choose));
            touched();
        } else startActivityForResult(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PHOTO);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code != PHOTO || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        new Thread(() -> {
            Bitmap b;
            try {
                Bitmap all = Faces.read(this, u, 720);
                int side = Math.min(all.getWidth(), all.getHeight());
                b = Bitmap.createBitmap(all, (all.getWidth() - side) / 2, (all.getHeight() - side) / 3, side, side);     // faces are usually above the middle
            } catch (IOException | RuntimeException e) {
                return;
            }
            main.post(() -> { card.photo = b; face.picture(b, true); Parts.say(picture, R.drawable.glyph_close, getString(R.string.photo_remove)); touched(); });
        }).start();
    }

    // ---- Leaving, saving, deleting

    private void touched() {
        boolean want = card.changed();
        if (want == guarded) return;
        guarded = want;
        if (want) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        else getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
    }

    private TextView pill(int name, int color, Runnable run) {
        int glyph = name == R.string.save ? R.drawable.glyph_check : name == R.string.delete ? R.drawable.glyph_trash : name == R.string.throw_away ? R.drawable.glyph_close : 0;
        return Parts.pill(this, glyph, getString(name), color, run);
    }

    private void buttons() {
        TextView save = pill(R.string.save, Accent.main(), this::save);
        if (card.id == 0) pin(save); else pin(pair(pill(R.string.delete, Parts.QUIET, this::delete), save));
    }

    private LinearLayout pair(TextView a, TextView b) {
        LinearLayout row = new LinearLayout(this);
        row.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(this, 10);
        row.addView(b, p);
        return row;
    }

    private void question(int words, TextView a, TextView b) {
        getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(), 0);
        page.clearFocus();
        Parts.unfold((ViewGroup) foot.getParent());
        TextView t = text(this, getString(words), 17, Parts.WHITE, 550);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(this, 6), 0, dp(this, 4));
        pin(t, pair(a, b));
    }

    private void leaving() { question(R.string.leave, pill(R.string.throw_away, Parts.QUIET, this::finish), pill(R.string.save, Accent.main(), this::save)); }

    private void delete() {
        question(R.string.delete_sure, pill(R.string.keep, Parts.QUIET, () -> { Parts.unfold((ViewGroup) foot.getParent()); buttons(); }),
                pill(R.string.delete, Accent.main(), () -> work(() -> { People.delete(this, card); return null; })));
    }

    private void save() {
        if (!card.changed()) { finish(); return; }
        work(() -> People.save(this, card));
    }

    private void work(Callable<Uri> what) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            Uri[] now = {null};
            boolean done = false;
            try {
                now[0] = what.call();
                done = true;
            } catch (Exception e) {
                android.util.Log.e("DumbifyContacts", "not saved", e);
            }
            boolean well = done;
            main.post(() -> {
                busy = false;
                if (!well) { question(R.string.not_saved, pill(R.string.throw_away, Parts.QUIET, this::finish), pill(R.string.save, Accent.main(), this::save)); return; }
                setResult(RESULT_OK, new Intent().setData(now[0]));
                if (card.id == 0 && getCallingActivity() == null && now[0] != null) PersonActivity.open(this, now[0]);
                finish();
            });
        }).start();
    }
}
