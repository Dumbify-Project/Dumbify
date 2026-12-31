package org.dumbify.notes;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** All notes. Each is a file of its own, written whole or not at all, so that one that goes wrong can't take the others along. From the main thread. */
final class Shelf {
    /** @param trashed when it went to Trash, or 0 */
    record Note(String id, String text, long made, long changed, boolean pinned, long trashed) {}

    private static final long KEEP = 30L * 24 * 3_600_000;
    private static final String TAG = "DumbifyNotes";
    private static List<Note> all;
    private static final Set<Runnable> watching = new LinkedHashSet<>();
    private static final ExecutorService files = Executors.newSingleThreadExecutor();          // in the order they were asked for
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static boolean reading;

    private static File folder(Context c) { File f = new File(c.getFilesDir(), "notes"); if (!f.isDirectory() && !f.mkdirs()) android.util.Log.e(TAG, "no folder"); return f; }

    static boolean read() { return all != null; }

    static void watch(Context c, Runnable told) {
        watching.add(told);
        if (all != null || reading) return;
        reading = true;
        Context app = c.getApplicationContext();
        files.execute(() -> {
            List<Note> found = new ArrayList<>();
            File[] in = folder(app).listFiles((d, n) -> n.endsWith(".json"));
            for (File f : in == null ? new File[0] : in) {
                try {
                    JSONObject o = new JSONObject(new String(new AtomicFile(f).readFully(), StandardCharsets.UTF_8));
                    Note n = new Note(f.getName().substring(0, f.getName().length() - 5), o.getString("text"), o.getLong("made"), o.getLong("changed"), o.optBoolean("pinned"), o.optLong("trashed"));
                    if (n.trashed() > 0 && System.currentTimeMillis() - n.trashed() > KEEP) new AtomicFile(f).delete(); else found.add(n);
                } catch (IOException | JSONException e) {
                    android.util.Log.e(TAG, f.getName() + " can't be read, and is left as it is", e);
                }
            }
            main.post(() -> { all = found; tell(); });
        });
    }

    static void unwatch(Runnable told) { watching.remove(told); }
    private static void tell() { for (Runnable r : new ArrayList<>(watching)) r.run(); }

    static Note find(String id) { if (all != null) for (Note n : all) if (n.id().equals(id)) return n; return null; }

    /** Pinned ones first, then what was changed last. */
    static List<Note> notes(boolean trash) {
        List<Note> out = new ArrayList<>();
        if (all != null) for (Note n : all) if (n.trashed() > 0 == trash) out.add(n);
        out.sort(trash ? Comparator.comparingLong(Note::trashed).reversed() : Comparator.comparing(Note::pinned).reversed().thenComparing(Comparator.comparingLong(Note::changed).reversed()));
        return out;
    }

    static String fresh() { return UUID.randomUUID().toString(); }

    static void put(Context c, Note n) {
        if (all == null) all = new ArrayList<>();
        all.removeIf(o -> o.id().equals(n.id()));
        all.add(n);
        write(c, n);
        tell();
    }

    private static void write(Context c, Note n) {
        Context app = c.getApplicationContext();
        files.execute(() -> {
            AtomicFile f = new AtomicFile(new File(folder(app), n.id() + ".json"));
            FileOutputStream to = null;
            try {
                byte[] b = new JSONObject().put("text", n.text()).put("made", n.made()).put("changed", n.changed()).put("pinned", n.pinned()).put("trashed", n.trashed()).toString().getBytes(StandardCharsets.UTF_8);
                to = f.startWrite();
                to.write(b);
                f.finishWrite(to);
            } catch (IOException | JSONException e) {
                if (to != null) f.failWrite(to);
                android.util.Log.e(TAG, "not saved", e);
                main.post(() -> android.widget.Toast.makeText(app, R.string.not_saved, android.widget.Toast.LENGTH_LONG).show());
            }
        });
    }

    static void pin(Context c, Note n, boolean on) { put(c, new Note(n.id(), n.text(), n.made(), n.changed(), on, n.trashed())); }
    static void trash(Context c, Note n, boolean on) { put(c, new Note(n.id(), n.text(), n.made(), n.changed(), n.pinned() && !on, on ? System.currentTimeMillis() : 0)); }

    /** For good. */
    static void delete(Context c, List<Note> which) {
        Context app = c.getApplicationContext();
        for (Note n : List.copyOf(which)) {
            all.removeIf(o -> o.id().equals(n.id()));
            files.execute(() -> new AtomicFile(new File(folder(app), n.id() + ".json")).delete());
        }
        tell();
    }

    /** Reads or writes something large, in order with everything else. */
    static void work(Runnable r) { files.execute(r); }

    private Shelf() {}
}
