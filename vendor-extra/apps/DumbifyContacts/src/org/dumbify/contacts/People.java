package org.dumbify.contacts;

import android.accounts.Account;
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.OperationApplicationException;
import android.content.SyncAdapterType;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.RemoteException;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Event;
import android.provider.ContactsContract.CommonDataKinds.Note;
import android.provider.ContactsContract.CommonDataKinds.Organization;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.Photo;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal;
import android.provider.ContactsContract.CommonDataKinds.Website;
import android.provider.ContactsContract.Contacts;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.Intents.Insert;
import android.provider.ContactsContract.RawContacts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads and writes Android's contacts storage. Never on the main thread.
 *
 * One person there can be several entries joined together: one of this phone, one of a sync service, one of a messenger. All are
 * shown as one. Only details that belong to this phone, or to a service that takes changes, are changed.
 */
final class People {
    record Person(long id, String key, String name, String photo, boolean star) {
        Uri uri() { return Contacts.getLookupUri(id, key); }
    }

    /** One detail. id 0: new. */
    static final class Detail {
        long id;
        String kind, value = "", label;
        int type;
        boolean writable = true;
        private String was = "";
        private int wasType;

        Detail(String kind, String value, int type) { this.kind = kind; this.value = value; this.type = type; }
        boolean changed() { return !value.equals(was) || type != wasType; }
    }

    static final class Card {
        long id, home;                                  // home: the entry new details go to. 0: a new person
        String key, name = "", picture;
        boolean star, writable = true;
        final List<Detail> details = new ArrayList<>();
        Account account;                                // where a new one is kept. Null: only on this phone
        Bitmap photo;                                   // a new one
        boolean noPhoto;                                // the old one has to go
        private String was = "";
        private final List<Long> names = new ArrayList<>();

        Uri uri() { return Contacts.getLookupUri(id, key); }
        List<Detail> of(String kind) { return details.stream().filter(d -> d.kind.equals(kind)).toList(); }
        String first(String kind) { List<Detail> all = of(kind); return all.isEmpty() ? "" : all.get(0).value; }
        boolean changed() { return !name.equals(was) || photo != null || noPhoto || details.stream().anyMatch(d -> d.changed() && (d.id != 0 || !d.value.isBlank())); }
    }

    // ---- Reading

    static List<Person> all(Context c, String like) {
        List<Person> all = new ArrayList<>();
        String part = like.replaceAll("[^0-9]", "");
        if (part.length() >= 3 && like.matches("[0-9 +().-]+")) {
            // Android only looks at how a number starts. People remember how it ends.
            Set<Long> whose = new HashSet<>();
            try (Cursor q = c.getContentResolver().query(Phone.CONTENT_URI, new String[] {Phone.CONTACT_ID, Phone.NUMBER}, null, null, null)) {
                while (q != null && q.moveToNext()) if (String.valueOf(q.getString(1)).replaceAll("[^0-9]", "").contains(part)) whose.add(q.getLong(0));
            }
            return all(c, "").stream().filter(p -> whose.contains(p.id)).toList();
        }
        Uri from = like.isBlank() ? Contacts.CONTENT_URI : Uri.withAppendedPath(Contacts.CONTENT_FILTER_URI, Uri.encode(like.trim()));
        String[] want = {Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_THUMBNAIL_URI, Contacts.STARRED};
        try (Cursor q = c.getContentResolver().query(from, want, null, null, Contacts.SORT_KEY_PRIMARY)) {
            while (q != null && q.moveToNext()) all.add(new Person(q.getLong(0), q.getString(1), q.isNull(2) ? "" : q.getString(2), q.getString(3), q.getInt(4) == 1));
        }
        return all;
    }

    /** From any of the ways apps point at someone: the person, or one entry of theirs. Null when gone. */
    static Card open(Context c, Uri u) {
        ContentResolver r = c.getContentResolver();
        if (u == null) return null;
        try {
            if (String.valueOf(r.getType(u)).equals(RawContacts.CONTENT_ITEM_TYPE)) u = RawContacts.getContactLookupUri(r, u);
        } catch (IllegalArgumentException e) {
            return null;
        }
        Card d = new Card();
        String[] want = {Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY, Contacts.PHOTO_URI, Contacts.STARRED};
        if (u == null) return null;
        try (Cursor q = r.query(u, want, null, null, null)) {
            if (q == null || !q.moveToFirst()) return null;
            d.id = q.getLong(0);
            d.key = q.getString(1);
            d.name = d.was = q.isNull(2) ? "" : q.getString(2);
            d.picture = q.getString(3);
            d.star = q.getInt(4) == 1;
        }
        Set<Long> ours = new HashSet<>();
        Set<String> takes = takes();
        String phone = RawContacts.getLocalAccountType(c);          // what this phone calls its own. Often nothing, but not in LineageOS
        try (Cursor q = r.query(RawContacts.CONTENT_URI, new String[] {RawContacts._ID, RawContacts.ACCOUNT_TYPE}, RawContacts.CONTACT_ID + "=" + d.id + " AND " + RawContacts.DELETED + "=0", null, RawContacts._ID)) {
            while (q != null && q.moveToNext()) if (q.isNull(1) || q.getString(1).equals(phone) || takes.contains(q.getString(1))) { ours.add(q.getLong(0)); if (d.home == 0) d.home = q.getLong(0); }
        }
        d.writable = !ours.isEmpty();
        String[] some = {Data._ID, Data.RAW_CONTACT_ID, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3};
        Set<String> seen = new HashSet<>();
        try (Cursor q = r.query(Data.CONTENT_URI, some, Data.CONTACT_ID + "=" + d.id, null, Data.IS_SUPER_PRIMARY + " DESC, " + Data.IS_PRIMARY + " DESC, " + Data._ID)) {
            while (q != null && q.moveToNext()) {
                String kind = q.getString(2), value = q.isNull(3) ? "" : q.getString(3);
                boolean mine = ours.contains(q.getLong(1));
                if (kind.equals(StructuredName.CONTENT_ITEM_TYPE)) { if (mine) d.names.add(q.getLong(0)); continue; }
                boolean known = kind.equals(Phone.CONTENT_ITEM_TYPE) || kind.equals(Email.CONTENT_ITEM_TYPE) || kind.equals(StructuredPostal.CONTENT_ITEM_TYPE) || kind.equals(Note.CONTENT_ITEM_TYPE)
                        || kind.equals(Organization.CONTENT_ITEM_TYPE) || kind.equals(Website.CONTENT_ITEM_TYPE) || kind.equals(Event.CONTENT_ITEM_TYPE) && q.getInt(4) == Event.TYPE_BIRTHDAY;
                if (!known || value.isBlank()) continue;
                // The same number from two services is one number. If one of them may be changed, that is the one to have.
                String same = kind + (kind.equals(Phone.CONTENT_ITEM_TYPE) ? digits(value) : value.trim().toLowerCase(java.util.Locale.ROOT));
                if (!seen.add(same)) {
                    if (!mine) continue;
                    if (!d.details.removeIf(x -> !x.writable && same.equals(x.kind + (x.kind.equals(Phone.CONTENT_ITEM_TYPE) ? digits(x.value) : x.value.trim().toLowerCase(java.util.Locale.ROOT))))) continue;
                }
                Detail x = new Detail(kind, value, q.getInt(4));
                x.id = q.getLong(0);
                x.label = q.getString(5);
                x.writable = mine;
                x.was = value;
                x.wasType = x.type;
                d.details.add(x);
            }
        }
        return d;
    }

    /** The last nine say who it is. What comes before is how you dial it from here. */
    static String digits(String number) {
        String d = number.replaceAll("[^0-9*#]", "");
        return d.length() > 9 ? d.substring(d.length() - 9) : d;
    }

    /** Kinds of accounts that take changes made on the phone. */
    private static Set<String> takes() {
        Set<String> all = new HashSet<>();
        for (SyncAdapterType t : ContentResolver.getSyncAdapterTypes()) if (ContactsContract.AUTHORITY.equals(t.authority) && t.supportsUploading()) all.add(t.accountType);
        return all;
    }

    /** Whoever has this number or address, or null. */
    static Uri who(Context c, Uri asked) {
        String of = Uri.decode(asked.getSchemeSpecificPart());
        boolean tel = "tel".equals(asked.getScheme());
        Uri from = Uri.withAppendedPath(tel ? ContactsContract.PhoneLookup.CONTENT_FILTER_URI : Email.CONTENT_LOOKUP_URI, Uri.encode(of));
        String[] want = tel ? new String[] {ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.LOOKUP_KEY} : new String[] {Email.CONTACT_ID, Email.LOOKUP_KEY};
        try (Cursor q = c.getContentResolver().query(from, want, null, null, null)) {
            return q != null && q.moveToFirst() ? Contacts.getLookupUri(q.getLong(0), q.getString(1)) : null;
        }
    }

    /** Where new contacts may be kept: this phone (null), and accounts that sync. The one chosen in Android's settings first. */
    static List<Account> places(Context c) {
        List<Account> all = new ArrayList<>();
        RawContacts.DefaultAccount.DefaultAccountAndState set = RawContacts.DefaultAccount.getDefaultAccountForNewContacts(c.getContentResolver());
        if (set.getAccount() != null) all.add(set.getAccount());
        boolean onlyThat = set.getState() == RawContacts.DefaultAccount.DefaultAccountAndState.DEFAULT_ACCOUNT_STATE_CLOUD;     // Android then refuses the phone
        if (!onlyThat) all.add(null);
        return all;
    }

    // ---- Writing

    static void star(Context c, Card d, boolean on) {
        ContentValues v = new ContentValues();
        v.put(Contacts.STARRED, on ? 1 : 0);
        c.getContentResolver().update(ContentUris.withAppendedId(Contacts.CONTENT_URI, d.id), v, null, null);
        d.star = on;
    }

    static void delete(Context c, Card d) { c.getContentResolver().delete(d.uri(), null, null); }

    /** Saves, and says where the person is now. */
    static Uri save(Context c, Card d) throws RemoteException, OperationApplicationException, IOException {
        ContentResolver r = c.getContentResolver();
        ArrayList<ContentProviderOperation> todo = new ArrayList<>();
        boolean fresh = d.home == 0;
        if (fresh) todo.add(entry(d.account));
        if (!d.name.equals(d.was)) {
            if (d.names.isEmpty()) { if (!d.name.isBlank()) todo.add(add(fresh, d.home, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, d.name.trim()).build()); }
            // Android takes a whole name apart by itself, but only if the old parts are gone.
            else for (long n : d.names) todo.add(ContentProviderOperation.newUpdate(row(n)).withValue(StructuredName.DISPLAY_NAME, d.name.trim()).withValue(StructuredName.GIVEN_NAME, null)
                    .withValue(StructuredName.FAMILY_NAME, null).withValue(StructuredName.MIDDLE_NAME, null).withValue(StructuredName.PREFIX, null).withValue(StructuredName.SUFFIX, null).build());
        }
        for (Detail x : d.details) {
            if (!x.writable || !x.changed()) continue;
            if (x.value.isBlank()) { if (x.id != 0) todo.add(ContentProviderOperation.newDelete(row(x.id)).build()); continue; }
            ContentProviderOperation.Builder b = x.id != 0 ? ContentProviderOperation.newUpdate(row(x.id)) : add(fresh, d.home, x.kind);
            if (x.kind.equals(StructuredPostal.CONTENT_ITEM_TYPE) && x.id != 0) for (String part : new String[] {StructuredPostal.STREET, StructuredPostal.POBOX, StructuredPostal.NEIGHBORHOOD, StructuredPostal.CITY, StructuredPostal.REGION, StructuredPostal.POSTCODE, StructuredPostal.COUNTRY}) b.withValue(part, null);
            b.withValue(Data.DATA1, x.value.trim());
            if (typed(x.kind)) b.withValue(Data.DATA2, x.type);
            todo.add(b.build());
        }
        ContentProviderResult[] done = todo.isEmpty() ? new ContentProviderResult[0] : r.applyBatch(ContactsContract.AUTHORITY, todo);
        long home = fresh ? ContentUris.parseId(done[0].uri) : d.home;
        if (d.noPhoto && d.photo == null) r.delete(Data.CONTENT_URI, Data.CONTACT_ID + "=" + d.id + " AND " + Data.MIMETYPE + "=? AND " + Data.RAW_CONTACT_ID + "=" + home, new String[] {Photo.CONTENT_ITEM_TYPE});
        if (d.photo != null) {
            Uri to = Uri.withAppendedPath(ContentUris.withAppendedId(RawContacts.CONTENT_URI, home), RawContacts.DisplayPhoto.CONTENT_DIRECTORY);
            try (AssetFileDescriptor f = r.openAssetFileDescriptor(to, "rw"); OutputStream out = f.createOutputStream()) { d.photo.compress(Bitmap.CompressFormat.JPEG, 92, out); }
        }
        return RawContacts.getContactLookupUri(r, ContentUris.withAppendedId(RawContacts.CONTENT_URI, home));
    }

    static boolean typed(String kind) { return kind.equals(Phone.CONTENT_ITEM_TYPE) || kind.equals(Email.CONTENT_ITEM_TYPE) || kind.equals(StructuredPostal.CONTENT_ITEM_TYPE); }

    private static Uri row(long id) { return ContentUris.withAppendedId(Data.CONTENT_URI, id); }

    private static ContentProviderOperation entry(Account a) {
        return ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.ACCOUNT_TYPE, a == null ? null : a.type).withValue(RawContacts.ACCOUNT_NAME, a == null ? null : a.name).build();
    }

    private static ContentProviderOperation.Builder add(boolean fresh, long home, String kind) {
        ContentProviderOperation.Builder b = ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.MIMETYPE, kind);
        return fresh ? b.withValueBackReference(Data.RAW_CONTACT_ID, 0) : b.withValue(Data.RAW_CONTACT_ID, home);
    }

    /** What another app wants added, put into a card. Empty details come from nobody. */
    static void fill(Card d, Intent i) {
        String name = i.getStringExtra(Insert.NAME);
        if (name != null && d.name.isEmpty()) d.name = name;
        Uri u = i.getData();
        String tel = u != null && "tel".equals(u.getScheme()) ? Uri.decode(u.getSchemeSpecificPart()) : null, mail = u != null && "mailto".equals(u.getScheme()) ? Uri.decode(u.getSchemeSpecificPart()) : null;
        offer(d, Phone.CONTENT_ITEM_TYPE, tel != null ? tel : i.getStringExtra(Insert.PHONE), i.getIntExtra(Insert.PHONE_TYPE, Phone.TYPE_MOBILE));
        offer(d, Phone.CONTENT_ITEM_TYPE, i.getStringExtra(Insert.SECONDARY_PHONE), Phone.TYPE_OTHER);
        offer(d, Email.CONTENT_ITEM_TYPE, mail != null ? mail : i.getStringExtra(Insert.EMAIL), i.getIntExtra(Insert.EMAIL_TYPE, Email.TYPE_HOME));
        offer(d, StructuredPostal.CONTENT_ITEM_TYPE, i.getStringExtra(Insert.POSTAL), StructuredPostal.TYPE_HOME);
        offer(d, Organization.CONTENT_ITEM_TYPE, i.getStringExtra(Insert.COMPANY), 0);
        offer(d, Note.CONTENT_ITEM_TYPE, i.getStringExtra(Insert.NOTES), 0);
    }

    private static void offer(Card d, String kind, String value, int type) {
        if (value == null || value.isBlank()) return;
        for (Detail x : d.of(kind)) if (kind.equals(Phone.CONTENT_ITEM_TYPE) ? digits(x.value).equals(digits(value)) : x.value.equals(value)) return;
        d.details.add(new Detail(kind, value, type));
    }

    // ---- Many at once

    /** Who is here already: each name with their numbers. */
    static Set<String> known(Context c) {
        Set<String> all = new HashSet<>();
        try (Cursor q = c.getContentResolver().query(Phone.CONTENT_URI, new String[] {Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER}, null, null, null)) {
            while (q != null && q.moveToNext()) all.add(q.getString(0) + "|" + digits(String.valueOf(q.getString(1))));
        }
        try (Cursor q = c.getContentResolver().query(Contacts.CONTENT_URI, new String[] {Contacts.DISPLAY_NAME_PRIMARY}, null, null, null)) {
            while (q != null && q.moveToNext()) all.add(q.getString(0) + "|");
        }
        return all;
    }

    /** The same name with all the same numbers. */
    static boolean here(Vcard v, Set<String> known) {
        if (v.numbers.isEmpty()) return known.contains(v.name + "|");
        return v.numbers.stream().allMatch(n -> known.contains(v.name + "|" + digits(n.value())));
    }

    static void add(Context c, Vcard v, Account to) throws RemoteException, OperationApplicationException {
        ArrayList<ContentProviderOperation> todo = new ArrayList<>();
        todo.add(entry(to));
        ContentProviderOperation.Builder n = add(true, 0, StructuredName.CONTENT_ITEM_TYPE);
        if (v.given.isEmpty() && v.family.isEmpty()) n.withValue(StructuredName.DISPLAY_NAME, v.name);
        else n.withValue(StructuredName.DISPLAY_NAME, v.name).withValue(StructuredName.GIVEN_NAME, v.given).withValue(StructuredName.FAMILY_NAME, v.family).withValue(StructuredName.MIDDLE_NAME, v.middle).withValue(StructuredName.PREFIX, v.prefix).withValue(StructuredName.SUFFIX, v.suffix);
        if (!v.name.isEmpty()) todo.add(n.build());
        for (Vcard.Item i : v.numbers) todo.add(add(true, 0, Phone.CONTENT_ITEM_TYPE).withValue(Data.DATA1, i.value()).withValue(Data.DATA2, switch (i.kind()) { case "mobile" -> Phone.TYPE_MOBILE; case "home" -> Phone.TYPE_HOME; case "work" -> Phone.TYPE_WORK; default -> Phone.TYPE_OTHER; }).build());
        for (Vcard.Item i : v.emails) todo.add(add(true, 0, Email.CONTENT_ITEM_TYPE).withValue(Data.DATA1, i.value()).withValue(Data.DATA2, switch (i.kind()) { case "home" -> Email.TYPE_HOME; case "work" -> Email.TYPE_WORK; default -> Email.TYPE_OTHER; }).build());
        for (Vcard.Item i : v.addresses) todo.add(add(true, 0, StructuredPostal.CONTENT_ITEM_TYPE).withValue(Data.DATA1, i.value()).withValue(Data.DATA2, i.kind().equals("work") ? StructuredPostal.TYPE_WORK : StructuredPostal.TYPE_HOME).build());
        if (!v.company.isEmpty()) todo.add(add(true, 0, Organization.CONTENT_ITEM_TYPE).withValue(Data.DATA1, v.company).build());
        if (!v.notes.isEmpty()) todo.add(add(true, 0, Note.CONTENT_ITEM_TYPE).withValue(Data.DATA1, v.notes).build());
        if (!v.birthday.isEmpty()) todo.add(add(true, 0, Event.CONTENT_ITEM_TYPE).withValue(Data.DATA1, v.birthday).withValue(Data.DATA2, Event.TYPE_BIRTHDAY).build());
        byte[] photo = v.photo == null ? null : small(v.photo);
        if (photo != null) todo.add(add(true, 0, Photo.CONTENT_ITEM_TYPE).withValue(Photo.PHOTO, photo).build());
        c.getContentResolver().applyBatch(ContactsContract.AUTHORITY, todo);
    }

    /** At most 720 across: what Android keeps, and small enough to hand over. */
    private static byte[] small(byte[] b) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (o.outWidth <= 0) return null;
        o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / 720);
        o.inJustDecodeBounds = false;
        Bitmap m = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (m == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        m.compress(Bitmap.CompressFormat.JPEG, 85, out);
        return out.toByteArray();
    }

    private People() {}
}
