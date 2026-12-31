package org.dumbify.gallery;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;
import android.util.Size;

import org.dumbify.gallery.Shots.Shot;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.IntConsumer;

import javax.crypto.AEADBadTagException;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pictures nobody else is to see, encrypted in this app's own storage.
 *
 * One random key opens the vault. It is stored encrypted, and what decrypts it is worked out from two things together: the PIN, and a
 * key in the phone's security hardware that can't be copied off the phone. So the files alone are worthless, and guessing a PIN has
 * to be done on this phone, where each wrong one costs time. There is no other way in: a forgotten PIN means the pictures are gone.
 *
 * The key is in memory only while one of the vault's screens is open.
 */
final class Vault {
    static final String AUTHORITY = "org.dumbify.gallery.vault";
    static final int SHORTEST = 4, LONGEST = 16;
    private static final String TAG = "DumbifyGallery", HARD = "vault", DOOR = "door", SHOWN = "shown";
    private static final int ROUNDS = 310_000, FREE = 5;
    private static volatile SecretKey open;
    private static int watching;

    // ---- The door

    static boolean made(Context c) { return prefs(c).contains(DOOR); }
    static boolean isOpen() { return open != null; }
    static boolean shown(Context c) { return prefs(c).getBoolean(SHOWN, true); }
    static void shown(Context c, boolean on) { prefs(c).edit().putBoolean(SHOWN, on).apply(); }

    /** Sets the first PIN, or another one once the vault is open. The pictures needn't be encrypted again. */
    static void pin(Context c, String pin) throws GeneralSecurityException, IOException {
        SecretKey k = open;
        if (k == null) {
            if (made(c)) throw new GeneralSecurityException("locked");
            KeyGenerator g = KeyGenerator.getInstance("AES");
            g.init(256);
            k = g.generateKey();
        }
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String door = text(salt) + ":" + text(Sealed.seal(from(pin, salt), k.getEncoded(), DOOR));
        if (!prefs(c).edit().putString(DOOR, door).remove("wrong").remove("until").commit()) throw new IOException("not saved");
        open = k;
    }

    /** @return whether it was the right one. Slow on purpose: never on the main thread */
    static synchronized boolean unlock(Context c, String pin) throws GeneralSecurityException, IOException {
        if (wait(c) > 0) return false;
        int wrong = prefs(c).getInt("wrong", 0) + 1;
        // Counted before it is tried, so that pulling the battery doesn't give another go.
        long pause = wrong < FREE ? 0 : Math.min(3600, 30L << Math.min(7, wrong - FREE)) * 1000;
        SharedPreferences.Editor e = prefs(c).edit().putInt("wrong", wrong).putInt("start", starts(c));
        if (!e.putLong("until", pause == 0 ? 0 : SystemClock.elapsedRealtime() + pause).putLong("pause", pause).commit()) throw new IOException("not saved");
        String[] door = prefs(c).getString(DOOR, "").split(":");
        try {
            open = new SecretKeySpec(Sealed.open(from(pin, bytes(door[0])), bytes(door[1]), DOOR), "AES");
        } catch (AEADBadTagException x) {
            return false;
        }
        prefs(c).edit().remove("wrong").remove("until").remove("pause").apply();
        tidy(c);
        return true;
    }

    /** How long until another PIN may be tried, in ms. Restarting the phone starts the wait again rather than ending it. */
    static long wait(Context c) {
        SharedPreferences p = prefs(c);
        long until = p.getLong("until", 0), now = SystemClock.elapsedRealtime();
        if (until == 0) return 0;
        if (p.getInt("start", 0) != starts(c)) p.edit().putInt("start", starts(c)).putLong("until", until = now + p.getLong("pause", 0)).commit();
        return Math.max(0, until - now);
    }

    private static int starts(Context c) { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0); }

    static void lock() {
        open = null;
        Shots.forget();
    }

    /** Each of the vault's screens says when it comes and goes. When the last one is gone, the vault locks. */
    static void watch(boolean here, boolean onlyTurning) {
        watching += here ? 1 : -1;
        if (watching == 0 && !onlyTurning) lock();
    }

    /** Everything in it, and the PIN. For good. */
    static void erase(Context c) throws GeneralSecurityException, IOException {
        lock();
        prefs(c).edit().clear().commit();
        KeyStore s = KeyStore.getInstance("AndroidKeyStore");
        s.load(null);
        s.deleteEntry(HARD);                                            // from here on nothing can open the files
        File[] all = place(c).listFiles();
        if (all != null) for (File f : all) if (!f.delete()) Log.w(TAG, "still there: " + f.getName());
    }

    private static SecretKey from(String pin, byte[] salt) throws GeneralSecurityException, IOException {
        PBEKeySpec p = new PBEKeySpec(pin.toCharArray(), salt, ROUNDS, 256);
        byte[] soft = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(p).getEncoded();
        p.clearPassword();
        KeyStore s = KeyStore.getInstance("AndroidKeyStore");
        s.load(null);
        SecretKey hard = (SecretKey) s.getKey(HARD, null);
        if (hard == null) {
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(HARD, KeyProperties.PURPOSE_SIGN).build());
            hard = g.generateKey();
        }
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(hard);
        return new SecretKeySpec(m.doFinal(soft), "AES");
    }

    // ---- What is in it: NAME.v is the picture, NAME.t a small one, NAME.m what it was called and when it was taken

    static List<Shot> all(Context c) {
        List<Shot> all = new ArrayList<>();
        SecretKey k = open;
        File[] files = place(c).listFiles((d, n) -> n.endsWith(".m"));
        if (k != null && files != null) for (File f : files) {
            String id = f.getName().substring(0, f.getName().length() - 2);
            try {
                JSONObject o = about(c, k, id);
                all.add(new Shot(uri(id), o.getBoolean("video"), o.getString("type"), o.getLong("taken"), o.getLong("length"), 0, ""));
            } catch (GeneralSecurityException | IOException | JSONException e) {
                Log.w(TAG, "damaged: " + id, e);
            }
        }
        all.sort(Comparator.comparingLong(Shot::taken).reversed());
        return all;
    }

    /**
     * Moves them in. Each is encrypted, read back and compared, and only then is the picture outside deleted: at once, not to Trash.
     * @return how many went in
     */
    static int hide(Context c, List<Shot> some, IntConsumer at) {
        SecretKey k = open;
        int n = 0;
        for (Shot s : some) {
            at.accept(n + 1);
            String id = UUID.randomUUID().toString();
            try {
                if (k == null) throw new GeneralSecurityException("locked");
                take(c, k, s, id);
                if (Shots.delete(c, List.of(s)) == 1) { n++; continue; }
                Log.w(TAG, "couldn't delete the one outside");
            } catch (GeneralSecurityException | IOException | JSONException | RuntimeException e) {
                Log.w(TAG, "not hidden", e);
            }
            remove(c, id);                                              // it is still outside
        }
        return n;
    }

    private static void take(Context c, SecretKey k, Shot s, String id) throws GeneralSecurityException, IOException, JSONException {
        ContentResolver r = c.getContentResolver();
        JSONObject o = new JSONObject().put("video", s.video()).put("type", String.valueOf(s.type())).put("taken", s.taken()).put("length", s.length());
        try (Cursor q = r.query(s.uri(), new String[] {MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.SIZE}, null, null, null)) {
            if (q == null || !q.moveToFirst()) throw new FileNotFoundException();
            o.put("name", q.getString(0)).put("place", q.getString(1));
            if (q.getLong(2) + 50_000_000 > place(c).getUsableSpace()) throw new IOException("no room");
        }
        File f = file(c, id, 'v');
        byte[] in;
        try (InputStream from = whole(c, s.uri())) { in = Sealed.write(from, f, id, k); }
        try (Sealed back = new Sealed(f, id, k)) { if (!MessageDigest.isEqual(in, back.copy(null))) throw new IOException("not the same"); }
        try {
            ByteArrayOutputStream small = new ByteArrayOutputStream();
            r.loadThumbnail(s.uri(), new Size(512, 512), null).compress(Bitmap.CompressFormat.JPEG, 86, small);
            put(file(c, id, 't'), Sealed.seal(k, small.toByteArray(), id + ".t"));
        } catch (IOException e) {
            Log.w(TAG, "no small picture", e);                          // it can do without
        }
        put(file(c, id, 'm'), Sealed.seal(k, o.toString().getBytes(StandardCharsets.UTF_8), id + ".m"));     // last: without it, it isn't there
    }

    /** With the place where it was taken still in it, which Android otherwise leaves out. It has to come back as it was. */
    private static InputStream whole(Context c, Uri u) throws IOException {
        boolean may = c.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        InputStream in = c.getContentResolver().openInputStream(may ? MediaStore.setRequireOriginal(u) : u);
        if (in == null) throw new FileNotFoundException();
        return in;
    }

    /** Back to where they came from. @return how many */
    static int show(Context c, List<Shot> some, IntConsumer at) {
        SecretKey k = open;
        ContentResolver r = c.getContentResolver();
        int n = 0;
        for (Shot s : some) {
            at.accept(n + 1);
            String id = s.uri().getLastPathSegment();
            Uri to = null;
            try {
                if (k == null) throw new GeneralSecurityException("locked");
                JSONObject o = about(c, k, id);
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, o.optString("name", id));
                v.put(MediaStore.MediaColumns.MIME_TYPE, s.type());
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri in = s.video() ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                for (String place : new String[] {o.optString("place", ""), "Pictures/"}) {
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, place);
                    try { to = r.insert(in, v); } catch (IllegalArgumentException e) { continue; }         // Android takes pictures only in some folders
                    if (to != null) break;
                }
                if (to == null) throw new IOException("nowhere to put it");
                byte[] sum;
                try (Sealed from = new Sealed(file(c, id, 'v'), id, k); OutputStream out = r.openOutputStream(to)) {
                    if (out == null) throw new FileNotFoundException();
                    sum = from.copy(out);
                }
                try (InputStream back = whole(c, to)) { if (!MessageDigest.isEqual(sum, sum(back))) throw new IOException("not the same"); }
                try (Cursor q = r.query(to, new String[] {MediaStore.MediaColumns.DATA}, null, null, null)) {
                    if (q != null && q.moveToFirst() && !new File(q.getString(0)).setLastModified(s.taken())) Log.w(TAG, "the date will be today's");
                }
                v.clear();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                r.update(to, v, null, null);
                remove(c, id);
                n++;
            } catch (GeneralSecurityException | IOException | JSONException | RuntimeException e) {
                Log.w(TAG, "still in the vault: " + id, e);
                if (to != null) r.delete(to, null, null);
            }
        }
        return n;
    }

    static int delete(Context c, List<Shot> some) {
        for (Shot s : some) remove(c, s.uri().getLastPathSegment());
        return some.size();
    }

    static Bitmap small(Context c, Uri u) throws IOException {
        SecretKey k = open;
        String id = u.getLastPathSegment();
        try {
            if (k == null) throw new FileNotFoundException();
            byte[] b = Sealed.open(k, Files.readAllBytes(file(c, id, 't').toPath()), id + ".t");
            Bitmap got = BitmapFactory.decodeByteArray(b, 0, b.length);
            if (got == null) throw new IOException("no picture");
            return got;
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /** For {@link VaultProvider}, which only this app can ask. */
    static Sealed read(Context c, String id) throws IOException {
        SecretKey k = open;
        if (k == null || !id.matches("[0-9a-f-]{36}")) throw new FileNotFoundException();
        try { return new Sealed(file(c, id, 'v'), id, k); } catch (GeneralSecurityException e) { throw new IOException(e); }
    }

    static String type(Context c, String id) {
        SecretKey k = open;
        try { return k == null || !id.matches("[0-9a-f-]{36}") ? null : about(c, k, id).getString("type"); } catch (GeneralSecurityException | IOException | JSONException e) { return null; }
    }

    private static JSONObject about(Context c, SecretKey k, String id) throws GeneralSecurityException, IOException, JSONException {
        return new JSONObject(new String(Sealed.open(k, Files.readAllBytes(file(c, id, 'm').toPath()), id + ".m"), StandardCharsets.UTF_8));
    }

    private static byte[] sum(InputStream in) throws IOException, GeneralSecurityException {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n);
        return d.digest();
    }

    private static void put(File f, byte[] b) throws IOException {
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(b); out.getFD().sync(); }
    }

    private static void remove(Context c, String id) {
        for (char kind : new char[] {'m', 't', 'v'}) if (!file(c, id, kind).delete() && file(c, id, kind).exists()) Log.w(TAG, "still there: " + id);
    }

    /** What was half way in when the phone went off. The pictures themselves are still outside then. */
    private static void tidy(Context c) {
        File[] files = place(c).listFiles((d, n) -> n.endsWith(".v") || n.endsWith(".t"));
        if (files != null) for (File f : files) {
            String id = f.getName().substring(0, f.getName().length() - 2);
            if (!file(c, id, 'm').exists() && System.currentTimeMillis() - f.lastModified() > 3600_000 && !f.delete()) Log.w(TAG, "still there: " + id);
        }
    }

    private static File place(Context c) {
        File d = new File(c.getNoBackupFilesDir(), "vault");            // useless on another phone, so it is in no backup
        if (!d.mkdirs() && !d.isDirectory()) Log.w(TAG, "no folder");
        return d;
    }

    private static File file(Context c, String id, char kind) { return new File(place(c), id + "." + kind); }
    private static Uri uri(String id) { return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(id).build(); }
    static boolean ours(Uri u) { return u != null && AUTHORITY.equals(u.getAuthority()); }
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("vault", Context.MODE_PRIVATE); }
    private static String text(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP); }
    private static byte[] bytes(String s) { return Base64.decode(s, Base64.NO_WRAP); }

    private Vault() {}
}
