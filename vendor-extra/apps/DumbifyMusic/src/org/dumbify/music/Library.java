package org.dumbify.music;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio;

import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** All music on the phone, as Android's own index knows it. Read once, and again when a file comes or goes. Nothing is ever looked up online. */
final class Library {
    record Album(long id, String name, String artist, int year, List<Song> songs) {}
    record Artist(String name, List<Album> albums, List<Song> songs) {}
    /** @param read false until it has been read for the first time */
    record All(boolean read, List<Song> songs, List<Album> albums, List<Artist> artists, Map<Long, Song> byId) {}

    enum Sort { TITLE, ARTIST, ADDED }

    private static final All NONE = new All(false, List.of(), List.of(), List.of(), Map.of());
    private static volatile All all = NONE;
    private static final Set<Runnable> watching = new LinkedHashSet<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService reader = Executors.newSingleThreadExecutor();
    private static ContentObserver changes;
    private static String unknown = "";

    static All all() { return all; }
    static boolean allowed(Context c) { return c.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    /** From the main thread. [told] runs there whenever there is something new to show. */
    static void watch(Context c, Runnable told) {
        watching.add(told);
        Context app = c.getApplicationContext();
        if (!allowed(app)) return;
        if (changes == null) {
            Runnable again = () -> read(app);
            changes = new ContentObserver(main) {
                @Override public void onChange(boolean self) { main.removeCallbacks(again); main.postDelayed(again, 600); }       // copying an album in tells once per file
            };
            app.getContentResolver().registerContentObserver(Audio.Media.EXTERNAL_CONTENT_URI, true, changes);
            read(app);
        }
    }

    static void unwatch(Runnable told) { watching.remove(told); }

    private static void read(Context app) {
        reader.execute(() -> {
            All now = load(app);
            if (now == null) return;                                    // Android's index is not to be reached. What we knew stands
            main.post(() -> {
                if (now.read() == all.read() && now.songs().equals(all.songs())) return;
                all = now;
                for (Runnable r : new ArrayList<>(watching)) r.run();
            });
        });
    }

    /** Waits for it. Not from the main thread. */
    static All now(Context c) {
        All known = all;
        if (known.read() || !allowed(c)) return known;
        All now = load(c.getApplicationContext());
        return now == null ? known : now;
    }

    private static All load(Context c) {
        unknown = c.getString(R.string.unknown_artist);
        List<Song> songs = new ArrayList<>();
        String[] what = {Audio.Media._ID, Audio.Media.TITLE, Audio.Media.ARTIST, Audio.Media.ALBUM, Audio.Media.ALBUM_ID, Audio.Media.ALBUM_ARTIST, Audio.Media.TRACK, Audio.Media.DURATION, Audio.Media.DATE_ADDED, Audio.Media.YEAR,
                Audio.Media.RELATIVE_PATH, Audio.Media.DISPLAY_NAME};
        try (Cursor q = c.getContentResolver().query(Audio.Media.EXTERNAL_CONTENT_URI, what, Audio.Media.IS_MUSIC + "!=0", null, null)) {
            if (q == null) return null;
            while (q.moveToNext()) {
                int track = q.getInt(6);
                String name = q.getString(11) == null ? "" : q.getString(11), title = q.getString(1);
                songs.add(new Song(q.getLong(0), ContentUris.withAppendedId(Audio.Media.EXTERNAL_CONTENT_URI, q.getLong(0)), title == null || title.isBlank() ? name : title, known(q.getString(2)), q.getString(3) == null ? "" : q.getString(3), q.getLong(4),
                        q.getString(5) == null ? "" : q.getString(5), track / 1000, track % 1000, q.getLong(7), q.getLong(8), q.getInt(9), q.getString(10) + name));
            }
        } catch (RuntimeException e) {
            android.util.Log.w("DumbifyMusic", "can't read the music", e);
            return null;
        }
        return sorted(songs);
    }

    static String known(String artist) { return artist == null || artist.isBlank() || artist.equals(MediaStore.UNKNOWN_STRING) ? unknown : artist; }

    private static All sorted(List<Song> songs) {
        Collator by = Collator.getInstance();
        by.setStrength(Collator.PRIMARY);
        songs.sort(Comparator.comparing((Song s) -> bare(s.title()), by).thenComparing(Song::id));
        Map<Long, Song> byId = new HashMap<>();
        Map<Long, List<Song>> discs = new LinkedHashMap<>();
        for (Song s : songs) { byId.put(s.id(), s); discs.computeIfAbsent(s.albumId(), k -> new ArrayList<>()).add(s); }
        List<Album> albums = new ArrayList<>();
        discs.forEach((id, on) -> {
            on.sort(Comparator.comparingInt(Song::disc).thenComparingInt(Song::track).thenComparing(Song::where));
            Song first = on.get(0);
            String artist = first.albumArtist();
            if (artist.isEmpty()) artist = on.stream().map(Song::artist).distinct().count() == 1 ? first.artist() : "";
            albums.add(new Album(id, first.album(), artist, on.stream().mapToInt(Song::year).max().orElse(0), List.copyOf(on)));
        });
        albums.sort(Comparator.comparing((Album a) -> bare(a.name()), by).thenComparing(Album::id));
        Map<String, List<Song>> people = new LinkedHashMap<>();
        for (Song s : songs) people.computeIfAbsent(s.artist(), k -> new ArrayList<>()).add(s);
        List<Artist> artists = new ArrayList<>();
        people.forEach((name, theirs) -> {
            Set<Long> on = new LinkedHashSet<>();
            for (Song s : theirs) on.add(s.albumId());
            List<Album> made = new ArrayList<>(albums.stream().filter(a -> on.contains(a.id())).toList());
            made.sort(Comparator.comparingInt(Album::year).reversed());
            artists.add(new Artist(name, List.copyOf(made), List.copyOf(theirs)));
        });
        artists.sort(Comparator.comparing((Artist a) -> bare(a.name()), by));
        return new All(true, List.copyOf(songs), List.copyOf(albums), List.copyOf(artists), Map.copyOf(byId));
    }

    static List<Song> songs(Sort how) {
        List<Song> s = new ArrayList<>(all.songs());
        Collator by = Collator.getInstance();
        by.setStrength(Collator.PRIMARY);
        switch (how) {
            case TITLE -> {}
            case ARTIST -> s.sort(Comparator.comparing((Song x) -> bare(x.artist()), by));       // stays in order of title within one
            case ADDED -> s.sort(Comparator.comparingLong(Song::added).reversed());
        }
        return s;
    }

    static Album album(long id) { for (Album a : all.albums()) if (a.id() == id) return a; return null; }
    static Artist artist(String name) { for (Artist a : all.artists()) if (a.name().equals(name)) return a; return null; }

    /** "The Kinks" are looked for under K. */
    static String bare(String name) {
        String s = name.strip();
        return s.length() > 4 && s.regionMatches(true, 0, "the ", 0, 4) ? s.substring(4) : s;
    }

    /** É goes with E. Numbers and signs go together at #. */
    static String letter(String name) {
        String s = Normalizer.normalize(bare(name), Normalizer.Form.NFD);
        return !s.isEmpty() && Character.isLetter(s.codePointAt(0)) ? new String(Character.toChars(s.codePointAt(0))).toUpperCase(Locale.getDefault()) : "#";
    }

    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT); }

    /** Every word has to be somewhere in it, accents or not. */
    static boolean fits(String like, String... in) {
        String hay = plain(String.join(" ", in));
        for (String w : plain(like).strip().split("\\s+")) if (!hay.contains(w)) return false;
        return true;
    }

    /** A file another app hands over. Not from the main thread. Null when it is no sound. */
    static Song from(Context c, Uri uri) {
        if (ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) && MediaStore.AUTHORITY.equals(uri.getAuthority()) && uri.getPath() != null && uri.getPath().contains("/audio/")) {
            try {
                Song s = now(c).byId().get(ContentUris.parseId(uri));
                if (s != null) return s;
            } catch (NumberFormatException | UnsupportedOperationException e) {
                android.util.Log.w("DumbifyMusic", "not one of ours: " + uri);
            }
        }
        unknown = c.getString(R.string.unknown_artist);
        try (MediaMetadataRetriever m = new MediaMetadataRetriever()) {
            m.setDataSource(c, uri);
            String title = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE), album = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM), length = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return new Song(0, uri, title == null || title.isBlank() ? name(c, uri) : title, known(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)), album == null ? "" : album, 0, "", 0, 0, length == null ? 0 : Long.parseLong(length), 0, 0, uri.toString());
        } catch (java.io.IOException | RuntimeException e) {
            android.util.Log.w("DumbifyMusic", "can't read " + uri, e);
            return null;
        }
    }

    private static String name(Context c, Uri uri) {
        try (Cursor q = c.getContentResolver().query(uri, new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) return q.getString(0);
        } catch (RuntimeException e) {
            android.util.Log.w("DumbifyMusic", "it has no name", e);
        }
        return uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment();
    }

    private Library() {}
}
