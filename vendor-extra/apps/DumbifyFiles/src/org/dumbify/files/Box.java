package org.dumbify.files;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** What can be done with files. Never on the main thread. Nothing is ever written over: a second "a.txt" becomes "a (2).txt". */
final class Box {
    private static final String TAG = "DumbifyFiles";
    static final class Full extends IOException { Full() { super("no room"); } }

    /** A name nothing else has there. */
    static File free(File in, String name) {
        File f = new File(in, name);
        int dot = name.lastIndexOf('.');
        String head = dot <= 0 ? name : name.substring(0, dot), tail = dot <= 0 ? "" : name.substring(dot);
        for (int i = 2; f.exists(); i++) f = new File(in, head + " (" + i + ")" + tail);
        return f;
    }

    static long size(File f) {
        if (!f.isDirectory()) return f.length();
        long n = 0;
        File[] all = f.listFiles();
        if (all != null) for (File x : all) n += size(x);
        return n;
    }

    static List<File> all(File f) {
        List<File> out = new ArrayList<>();
        File[] in = f.isDirectory() ? f.listFiles() : null;
        if (in == null) out.add(f); else for (File x : in) out.addAll(all(x));
        return out;
    }

    /** @return whether to is f, or somewhere inside it */
    static boolean within(File to, File f) { return (to.getPath() + "/").startsWith(f.getPath() + "/"); }

    static void copy(Context c, File f, File to) throws IOException {
        if (within(to, f)) throw new IOException("into itself");
        if (size(f) + 20_000_000 > to.getUsableSpace()) throw new Full();
        File out = free(to, f.getName());
        try {
            into(f, out);
        } catch (IOException e) {
            wipe(out);                                                  // no half copies
            throw e;
        }
        scan(c, all(out));
    }

    private static void into(File f, File out) throws IOException {
        if (f.isDirectory()) {
            if (!out.mkdir()) throw new IOException("no folder " + out);
            File[] all = f.listFiles();
            if (all == null) throw new IOException("closed " + f);
            for (File x : all) into(x, new File(out, x.getName()));
        } else {
            try (InputStream i = new FileInputStream(f); FileOutputStream o = new FileOutputStream(out)) {
                pour(i, o);
                o.getFD().sync();
            }
            if (out.length() != f.length()) throw new IOException("not whole " + out);
        }
        if (!out.setLastModified(f.lastModified())) Log.i(TAG, "dated today: " + out);
    }

    private static void pour(InputStream i, OutputStream o) throws IOException {
        byte[] b = new byte[1 << 17];
        for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
    }

    /** On the same storage it only changes its name. To another, it is copied, and deleted when all of it has arrived. */
    static void move(Context c, File f, File to) throws IOException {
        if (within(to, f)) throw new IOException("into itself");
        if (to.equals(f.getParentFile())) return;
        List<File> was = all(f);
        File out = free(to, f.getName());
        if (f.renameTo(out)) scan(c, all(out));
        else {
            copy(c, f, to);
            if (!wipe(f)) throw new IOException("still there " + f);
        }
        scan(c, was);                                                   // so that Android forgets where they were
    }

    static void rename(Context c, File f, String name) throws IOException {
        List<File> was = all(f);
        File out = new File(f.getParentFile(), name);
        // "A.txt" to "a.txt" is the same file to this storage, so it goes there by way of another name.
        if (out.exists() && !out.getName().equalsIgnoreCase(f.getName())) throw new IOException("taken");
        File by = out.exists() ? free(f.getParentFile(), name + ".renaming") : null;
        if (by != null ? !f.renameTo(by) || !by.renameTo(out) : !f.renameTo(out)) throw new IOException("not renamed");
        scan(c, all(out));
        scan(c, was);
    }

    static boolean wipe(File f) {
        File[] all = java.nio.file.Files.isSymbolicLink(f.toPath()) ? null : f.listFiles();
        if (all != null) for (File x : all) wipe(x);
        return f.delete() || !f.exists();
    }

    /** Tells Android about files that are new or gone, and waits until it knows. */
    private static void scan(Context c, List<File> some) {
        if (some.isEmpty()) return;
        CountDownLatch left = new CountDownLatch(some.size());
        MediaScannerConnection.scanFile(c, some.stream().map(File::getPath).toArray(String[]::new), null, (path, u) -> left.countDown());
        try {
            if (!left.await(Math.min(20, 4 + some.size() / 50), TimeUnit.SECONDS)) Log.i(TAG, "Android is still looking");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- Trash, which is Android's own: it empties it after 30 days, and the Gallery shows the same one for pictures

    record Gone(Uri uri, String name, long size, String type) {}

    /** File by file: Android's Trash knows no folders. Restoring a file makes its folder again. */
    static void trash(Context c, File f) throws IOException {
        List<File> all = all(f);
        List<File> files = new ArrayList<>(all);
        files.removeIf(File::isDirectory);
        for (File x : files) if (find(c, x) == null) { scan(c, files); break; }
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.IS_TRASHED, 1);
        for (File x : files) {
            Uri u = find(c, x);
            if (u == null || c.getContentResolver().update(u, v, null, null) == 0) throw new IOException("not to Trash: " + x);
        }
        if (f.isDirectory() && !hollow(f)) throw new IOException("not empty: " + f);
    }

    /** Deletes folders, and only folders. */
    private static boolean hollow(File f) {
        File[] all = f.listFiles();
        if (all != null) for (File x : all) if (x.isDirectory()) hollow(x);
        return f.delete();
    }

    private static Uri find(Context c, File f) {
        Uri in = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL);
        try (Cursor q = c.getContentResolver().query(in, new String[] {"_id", "volume_name"}, "_data=?", new String[] {f.getPath()}, null)) {
            return q != null && q.moveToFirst() ? ContentUris.withAppendedId(MediaStore.Files.getContentUri(q.getString(1)), q.getLong(0)) : null;
        }
    }

    static List<Gone> trash(Context c) {
        List<Gone> out = new ArrayList<>();
        Bundle how = new Bundle();
        how.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY);
        how.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "date_expires DESC");
        try (Cursor q = c.getContentResolver().query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), new String[] {"_id", "_display_name", "_size", "mime_type", "volume_name"}, how, null)) {
            while (q != null && q.moveToNext()) {
                if (q.isNull(3) && q.getLong(2) == 0 && q.isNull(1)) continue;
                out.add(new Gone(ContentUris.withAppendedId(MediaStore.Files.getContentUri(q.getString(4)), q.getLong(0)), String.valueOf(q.getString(1)), q.getLong(2), q.getString(3)));
            }
        }
        return out;
    }

    static boolean restore(Context c, Gone g) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.IS_TRASHED, 0);
        return c.getContentResolver().update(g.uri, v, any()) > 0;
    }

    static boolean forGood(Context c, Gone g) { return c.getContentResolver().delete(g.uri, any()) > 0; }

    private static Bundle any() {
        Bundle how = new Bundle();
        how.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
        return how;
    }

    // ---- Zip

    static void pack(Context c, List<File> some, File in, String name) throws IOException {
        long n = 0;
        for (File f : some) n += size(f);
        if (n + 20_000_000 > in.getUsableSpace()) throw new Full();
        File out = free(in, name);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            for (File f : some) pack(z, f, f.getName());
        } catch (IOException e) {
            wipe(out);
            throw e;
        }
        scan(c, List.of(out));
    }

    private static void pack(ZipOutputStream z, File f, String as) throws IOException {
        boolean folder = f.isDirectory();
        ZipEntry e = new ZipEntry(folder ? as + "/" : as);
        e.setTime(f.lastModified());
        z.putNextEntry(e);
        if (!folder) try (InputStream i = new FileInputStream(f)) { pour(i, z); }
        z.closeEntry();
        File[] all = folder ? f.listFiles() : null;
        if (all != null) for (File x : all) pack(z, x, as + "/" + x.getName());
    }

    /** Into a folder of its own, next to it. A file whose name would lead out of that folder ends it, and so does running out of room. */
    static void unpack(Context c, File f) throws IOException {
        String n = f.getName();
        File out = free(f.getParentFile(), n.toLowerCase(java.util.Locale.ROOT).endsWith(".zip") ? n.substring(0, n.length() - 4) : n + " files");
        if (!out.mkdir()) throw new IOException("no folder");
        String home = out.getCanonicalPath() + "/";
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(f))) {
            byte[] b = new byte[1 << 17];
            int things = 0;
            for (ZipEntry e; (e = z.getNextEntry()) != null; things++) {
                File to = new File(out, e.getName());
                if (!(to.getCanonicalPath() + "/").startsWith(home)) throw new IOException("leads out: " + e.getName());
                if (e.isDirectory()) { if (!to.isDirectory() && !to.mkdirs()) throw new IOException("no folder"); continue; }
                File up = to.getParentFile();
                if (!up.isDirectory() && !up.mkdirs()) throw new IOException("no folder");
                try (FileOutputStream o = new FileOutputStream(to)) {
                    long since = 0;
                    for (int k; (k = z.read(b)) > 0; since += k) {
                        if (since == 0 || since > 16_000_000) { if (out.getUsableSpace() < 60_000_000) throw new Full(); since = 0; }
                        o.write(b, 0, k);
                    }
                }
            }
            if (things == 0) throw new IOException("not a zip, or an empty one");
        } catch (IOException | IllegalArgumentException e) {
            wipe(out);
            throw e instanceof IOException x ? x : new IOException(e);
        }
        scan(c, all(out));
    }

    /** Everything under here with this in its name. Stops when told. */
    static void search(File in, String what, Consumer<File> found, java.util.function.BooleanSupplier go) {
        File[] all = in.listFiles();
        if (all == null || !go.getAsBoolean()) return;
        for (File f : all) {
            if (f.isHidden()) continue;
            if (f.getName().toLowerCase(java.util.Locale.getDefault()).contains(what)) found.accept(f);
            if (f.isDirectory()) search(f, what, found, go);
        }
    }

    private Box() {}
}
