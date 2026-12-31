package org.dumbify.music;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The owner's playlists, in a file of our own: Android gave up keeping them. A song is remembered by its number in Android's index and by
 * its place among the files, because the numbers can change when a card is taken out or the index is built again. All from the main thread.
 */
final class Lists {
    /** @param id 1 is Favorites, which is always there */
    record Mix(long id, String name, List<Entry> entries) {}
    record Entry(long id, String where) {}
    static final long FAVORITES = 1;

    private static List<Mix> all;
    private static final Set<Runnable> watching = new LinkedHashSet<>();
    private static final java.util.concurrent.ExecutorService writer = java.util.concurrent.Executors.newSingleThreadExecutor();

    private static AtomicFile file(Context c) { return new AtomicFile(new File(c.getFilesDir(), "playlists.json")); }

    static List<Mix> all(Context c) {
        if (all != null) return all;
        List<Mix> read = new ArrayList<>();
        AtomicFile f = file(c);
        if (f.getBaseFile().exists()) try {
            JSONArray in = new JSONArray(new String(f.readFully(), StandardCharsets.UTF_8));
            for (int i = 0; i < in.length(); i++) {
                JSONObject o = in.getJSONObject(i);
                JSONArray e = o.getJSONArray("songs");
                List<Entry> songs = new ArrayList<>();
                for (int k = 0; k < e.length(); k++) songs.add(new Entry(e.getJSONArray(k).getLong(0), e.getJSONArray(k).getString(1)));
                read.add(new Mix(o.getLong("id"), o.getString("name"), List.copyOf(songs)));
            }
        } catch (IOException | JSONException e) {
            android.util.Log.e("DumbifyMusic", "the playlists can't be read", e);
            // Never write over them: maybe they can still be saved.
            File broken = new File(c.getFilesDir(), "playlists-broken-" + System.currentTimeMillis() + ".json");
            if (!f.getBaseFile().renameTo(broken)) android.util.Log.e("DumbifyMusic", "nor put aside");
            read.clear();
        }
        if (read.stream().noneMatch(m -> m.id() == FAVORITES)) read.add(0, new Mix(FAVORITES, "", List.of()));
        return all = List.copyOf(read);
    }

    private static void set(Context c, List<Mix> now) {
        all = List.copyOf(now);
        List<Mix> out = all;
        AtomicFile f = file(c);
        writer.execute(() -> {
            FileOutputStream to = null;
            try {
                JSONArray a = new JSONArray();
                for (Mix m : out) {
                    JSONArray songs = new JSONArray();
                    for (Entry e : m.entries()) songs.put(new JSONArray().put(e.id()).put(e.where()));
                    a.put(new JSONObject().put("id", m.id()).put("name", m.name()).put("songs", songs));
                }
                to = f.startWrite();
                to.write(a.toString().getBytes(StandardCharsets.UTF_8));
                f.finishWrite(to);
            } catch (IOException | JSONException e) {
                if (to != null) f.failWrite(to);
                android.util.Log.e("DumbifyMusic", "the playlists weren't saved", e);
            }
        });
        for (Runnable r : new ArrayList<>(watching)) r.run();
    }

    static void watch(Runnable told) { watching.add(told); }
    static void unwatch(Runnable told) { watching.remove(told); }

    static Mix find(Context c, long id) { for (Mix m : all(c)) if (m.id() == id) return m; return null; }
    static String name(Context c, Mix m) { return m.id() == FAVORITES ? c.getString(R.string.favorites) : m.name(); }

    /** The songs in it that are on the phone now, each with its place in the list. Missing ones stay in the list: a card may come back. */
    static List<Placed> songs(Mix m) {
        Library.All lib = Library.all();
        Map<String, Song> byPlace = new HashMap<>();
        for (Song s : lib.songs()) byPlace.put(s.where(), s);
        List<Placed> out = new ArrayList<>();
        for (int i = 0; i < m.entries().size(); i++) {
            Entry e = m.entries().get(i);
            Song s = byPlace.get(e.where());
            if (s == null) s = lib.byId().get(e.id());                                  // moved or renamed: the number is the same
            if (s != null) out.add(new Placed(i, s));
        }
        return out;
    }
    record Placed(int at, Song song) {}

    private static void change(Context c, long id, java.util.function.UnaryOperator<List<Entry>> how) {
        List<Mix> now = new ArrayList<>(all(c));
        now.replaceAll(m -> m.id() != id ? m : new Mix(m.id(), m.name(), List.copyOf(how.apply(new ArrayList<>(m.entries())))));
        set(c, now);
    }

    static long create(Context c, String name, List<Song> with) {
        long id = Math.max(FAVORITES + 1, System.currentTimeMillis());
        for (Mix m : all(c)) if (m.id() >= id) id = m.id() + 1;
        List<Mix> now = new ArrayList<>(all(c));
        now.add(new Mix(id, name, entries(with)));
        set(c, now);
        return id;
    }

    private static List<Entry> entries(List<Song> of) { return of.stream().filter(s -> s.id() != 0).map(s -> new Entry(s.id(), s.where())).toList(); }

    static void rename(Context c, long id, String name) {
        List<Mix> now = new ArrayList<>(all(c));
        now.replaceAll(m -> m.id() == id ? new Mix(id, name, m.entries()) : m);
        set(c, now);
    }

    /** The list, never the songs. */
    static void delete(Context c, long id) {
        if (id == FAVORITES) return;
        List<Mix> now = new ArrayList<>(all(c));
        now.removeIf(m -> m.id() == id);
        set(c, now);
    }

    static void add(Context c, long id, List<Song> songs) { change(c, id, e -> { e.addAll(entries(songs)); return e; }); }
    static void take(Context c, long id, int at) { change(c, id, e -> { if (at >= 0 && at < e.size()) e.remove(at); return e; }); }
    static void move(Context c, long id, int from, int to) { change(c, id, e -> { if (from >= 0 && to >= 0 && from < e.size() && to < e.size()) e.add(to, e.remove(from)); return e; }); }

    static boolean favorite(Context c, Song s) { return s.id() != 0 && find(c, FAVORITES).entries().stream().anyMatch(e -> e.id() == s.id() || e.where().equals(s.where())); }

    /** Newest first. */
    static void favorite(Context c, Song s, boolean on) {
        if (s.id() == 0 || on == favorite(c, s)) return;
        change(c, FAVORITES, e -> { if (on) e.add(0, new Entry(s.id(), s.where())); else e.removeIf(x -> x.id() == s.id() || x.where().equals(s.where())); return e; });
    }

    private Lists() {}
}
