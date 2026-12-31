package org.dumbify.contacts;

import static org.dumbify.look.Parts.dp;
import static org.dumbify.look.Parts.text;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Event;
import android.provider.ContactsContract.CommonDataKinds.Note;
import android.provider.ContactsContract.CommonDataKinds.Organization;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal;
import android.provider.ContactsContract.CommonDataKinds.Website;
import android.telephony.PhoneNumberUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.Face;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** One person: call them, write to them, and what else is known. */
public final class PersonActivity extends GlassActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private People.Card card;
    private Uri where;
    private String waiting;                             // the number to call once allowed

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
        where = getIntent().getData();
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            startActivity(new Intent(this, MainActivity.class));                 // which asks for it
            finish();
        }
    }

    @Override protected void onStart() {
        super.onStart();
        if (!isFinishing()) read();
    }

    private void read() {
        new Thread(() -> {
            String how = where == null ? null : where.getScheme();
            if ("tel".equals(how) || "mailto".equals(how)) {
                Uri found = People.who(this, where);
                if (found == null) { main.post(this::unknown); return; }
                where = found;
            }
            People.Card d = People.open(this, where);
            main.post(() -> { if (!isDestroyed()) show(d); });
        }).start();
    }

    /** Nobody has this number yet. */
    private void unknown() {
        Intent i = new Intent(this, MainActivity.class).setAction(Intent.ACTION_INSERT_OR_EDIT).setType("vnd.android.cursor.item/contact");
        i.putExtra("tel".equals(where.getScheme()) ? android.provider.ContactsContract.Intents.Insert.PHONE : android.provider.ContactsContract.Intents.Insert.EMAIL, Uri.decode(where.getSchemeSpecificPart()));
        startActivity(i);
        finish();
    }

    private void show(People.Card d) {
        boolean first = card == null;
        card = d;
        page.removeAllViews();
        if (d == null) { title(R.string.contacts); page.addView(text(this, getString(R.string.gone), 17, Parts.SOFT, 500), box(8, 14, 8)); foot.setVisibility(View.GONE); return; }
        where = d.uri();                                // it can move when it is changed
        setTitle(d.name);
        Face face = new Face(this);
        Faces.show(this, face, d.name, d.picture);
        LinearLayout.LayoutParams p = box(0, 4, 0);
        p.width = p.height = dp(this, 124);
        p.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(face, p);
        TextView name = text(this, d.name.isEmpty() ? getString(R.string.unnamed) : d.name, 32, Parts.WHITE, 650);
        name.setGravity(Gravity.CENTER);
        name.setAccessibilityHeading(true);
        page.addView(name, box(8, 16, 8));
        String company = d.first(Organization.CONTENT_ITEM_TYPE);
        if (!company.isEmpty()) {
            TextView t = text(this, company, 16, Parts.SOFT, 500);
            t.setGravity(Gravity.CENTER);
            page.addView(t, box(8, 4, 8));
        }

        List<People.Detail> numbers = d.of(Phone.CONTENT_ITEM_TYPE);
        if (!numbers.isEmpty()) {
            page.addView(pair(Parts.pill(this, R.drawable.glyph_phone, getString(R.string.call), Accent.main(), () -> call(numbers.get(0).value)), Parts.pill(this, R.drawable.glyph_message, getString(R.string.message), Parts.QUIET, () -> message(numbers.get(0).value))), box(0, 20, 0));
            LinearLayout a = panel();
            for (People.Detail x : numbers) {
                if (a.getChildCount() > 0) line(a);
                TextView write = Parts.pill(this, R.drawable.glyph_message, getString(R.string.message), Parts.QUIET, () -> message(x.value));
                write.setTextSize(14);
                write.setMinHeight(dp(this, 48));
                String nice = PhoneNumberUtils.formatNumber(x.value, Locale.getDefault().getCountry());
                detail(a, R.drawable.glyph_phone, nice == null ? x.value : nice, label(x), numbers.size() > 1 ? write : null, () -> call(x.value));
            }
        }
        LinearLayout f = panel();
        flip(f, R.drawable.glyph_star, R.string.favourite, d.star, getString(R.string.favourite_on), getString(R.string.favourite_off), on -> new Thread(() -> People.star(this, d, on)).start());

        LinearLayout[] b = {null};
        for (People.Detail x : d.details) {
            Intent open = switch (x.kind) {
                case Email.CONTENT_ITEM_TYPE -> new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", x.value, null));
                case StructuredPostal.CONTENT_ITEM_TYPE -> new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(x.value)));
                case Website.CONTENT_ITEM_TYPE -> new Intent(Intent.ACTION_VIEW, Uri.parse(x.value.contains("://") ? x.value : "https://" + x.value));
                default -> null;
            };
            int what = switch (x.kind) {
                case Email.CONTENT_ITEM_TYPE -> R.string.email;
                case StructuredPostal.CONTENT_ITEM_TYPE -> R.string.address;
                case Website.CONTENT_ITEM_TYPE -> R.string.website;
                case Event.CONTENT_ITEM_TYPE -> R.string.birthday;
                case Note.CONTENT_ITEM_TYPE -> R.string.notes;
                default -> 0;
            };
            if (what == 0) continue;
            if (b[0] == null) b[0] = panel(); else line(b[0]);
            detail(b[0], what == R.string.email ? R.drawable.glyph_mail : what == R.string.address ? R.drawable.glyph_location : what == R.string.website ? R.drawable.glyph_globe : what == R.string.birthday ? R.drawable.glyph_cake : R.drawable.glyph_notes, what == R.string.birthday ? date(x.value) : x.value, getString(what), null, open == null || open.resolveActivity(getPackageManager()) == null ? null : () -> startActivity(open));
        }
        if (!d.writable) page.addView(text(this, getString(R.string.read_only), 15, Parts.SOFT, 500), box(12, 18, 12));
        TextView share = Parts.pill(this, R.drawable.glyph_share, getString(R.string.share), Parts.QUIET, this::share), edit = Parts.pill(this, R.drawable.glyph_edit, getString(R.string.edit), Parts.QUIET, this::edit);
        if (d.writable) pin(pair(share, edit)); else pin(share);
        if (first) rise();
    }

    private LinearLayout pair(TextView a, TextView b) {
        LinearLayout row = new LinearLayout(this);
        row.addView(a, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.leftMargin = dp(this, 10);
        row.addView(b, p);
        return row;
    }

    private void detail(LinearLayout in, int glyph, String value, String what, View end, Runnable tap) {
        LinearLayout row = new LinearLayout(this), words = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(this, 20), dp(this, 13), dp(this, end == null ? 20 : 12), dp(this, 13));
        LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(dp(this, 24), dp(this, 24));
        g.rightMargin = dp(this, 18);
        row.addView(Parts.glyph(this, glyph, 24), g);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(this, value, 18, Parts.WHITE, 550));
        words.addView(text(this, what, 14, Parts.SOFT, 450), box(0, 2, 0));
        row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (end != null) row.addView(end);
        if (tap != null) { row.setOnClickListener(v -> tap.run()); Parts.press(row); }
        in.addView(row);
    }

    private String label(People.Detail x) { return Phone.getTypeLabel(getResources(), x.type, x.label).toString(); }

    /** 1985-04-12, or --04-12 when nobody knows the year. */
    private static String date(String v) {
        try {
            boolean year = !v.startsWith("--");
            LocalDate d = LocalDate.parse(year ? v.substring(0, Math.min(10, v.length())) : "2000-" + v.substring(2));
            return DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), year ? "dMMMMy" : "dMMMM"), Locale.getDefault()).format(d);
        } catch (DateTimeException e) {
            return v;
        }
    }

    private void call(String number) {
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) { waiting = number; requestPermissions(new String[] {Manifest.permission.CALL_PHONE}, 1); return; }
        startActivity(new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)));
    }

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] said) {
        if (waiting == null) return;
        boolean yes = said.length > 0 && said[0] == PackageManager.PERMISSION_GRANTED;
        startActivity(new Intent(yes ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.fromParts("tel", waiting, null)));        // or the keypad, with the number in it
        waiting = null;
    }

    private void message(String number) { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))); }

    private void share() {
        Uri u = Uri.withAppendedPath(android.provider.ContactsContract.Contacts.CONTENT_VCARD_URI, Uri.encode(card.key));
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null));
    }

    private void edit() {
        startActivity(new Intent(Intent.ACTION_EDIT, card.uri(), this, EditActivity.class));
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }

    static void open(Context c, Uri who) { c.startActivity(new Intent(Intent.ACTION_VIEW, who, c, PersonActivity.class)); }
}
