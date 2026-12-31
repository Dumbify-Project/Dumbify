package org.dumbify.reminders;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Everything there is to be reminded of, in one file. Times are kept as the clock on the wall says them: 9 in the morning is 9 in the
 * morning, wherever the phone is by then. All from the main thread, also when Android wakes the app only to remind.
 */
final class Book {
    /**
     * @param day null when it has none. @param time null for the whole day. @param began the day the repeating is counted from. @param list 0 for none
     * @param later put off until then, or 0. @param said the moment it was last announced for, so that nothing is said twice. @param shows its notification is still up
     * @param done when it was, or 0
     */
    record Item(long id, String title, String note, LocalDate day, LocalTime time, When.Repeat repeat, LocalDate began, long list, long later, String said, boolean shows, long done, long made) {
        /** Without a time, it is said at 9 in the morning. */
        LocalDateTime due() { return day == null ? null : day.atTime(time == null ? MORNING : time); }
        /** When it has to be announced, or 0 when it never has to, or was already. */
        long rings() {
            if (done != 0 || day == null) return 0;
            if (later != 0) return later;
            return due().toString().equals(said) ? 0 : due().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }
        boolean late(LocalDateTime now) { return done == 0 && day != null && (time == null ? day.isBefore(now.toLocalDate()) : due().isBefore(now)); }

        Item when(LocalDate d, LocalTime t, When.Repeat r) { return new Item(id, title, note, d, d == null ? null : t, d == null ? When.Repeat.NEVER : r, d, list, 0, "", false, done, made); }
        Item later(long at) { return new Item(id, title, note, day, time, repeat, began, list, at, said, false, done, made); }
        Item said(boolean up) { return new Item(id, title, note, day, time, repeat, began, list, 0, due() == null ? "" : due().toString(), up, done, made); }
        Item done(long at) { return new Item(id, title, note, day, time, repeat, began, list, 0, said, false, at, made); }
        Item in(long l) { return new Item(id, title, note, day, time, repeat, began, l, later, said, shows, done, made); }
        Item words(String t, String n) { return new Item(id, t, n, day, time, repeat, began, list, later, said, shows, done, made); }
    }
    record Group(long id, String name) {}

    static final LocalTime MORNING = LocalTime.of(9, 0);
    private static final String TAG = "DumbifyReminders";
    private static List<Item> items;
    private static List<Group> groups;
    private static final Set<Runnable> watching = new LinkedHashSet<>();

    private static AtomicFile file(Context c) { return new AtomicFile(new File(c.getFilesDir(), "reminders.json")); }

    static Item fresh(String title) { return new Item(id(), title, "", null, null, When.Repeat.NEVER, null, 0, 0, "", false, 0, System.currentTimeMillis()); }

    private static long id() { long id = System.currentTimeMillis(); while (taken(id)) id++; return id; }
    private static boolean taken(long id) { if (items != null) for (Item i : items) if (i.id() == id) return true; if (groups != null) for (Group g : groups) if (g.id() == id) return true; return false; }

    private static void read(Context c) {
        if (items != null) return;
        items = new ArrayList<>();
        groups = new ArrayList<>();
        AtomicFile f = file(c);
        if (!f.getBaseFile().exists()) return;
        try {
            JSONObject all = new JSONObject(new String(f.readFully(), StandardCharsets.UTF_8));
            JSONArray g = all.getJSONArray("lists"), r = all.getJSONArray("reminders");
            List<Group> gs = new ArrayList<>();
            List<Item> is = new ArrayList<>();
            for (int i = 0; i < g.length(); i++) gs.add(new Group(g.getJSONObject(i).getLong("id"), g.getJSONObject(i).getString("name")));
            for (int i = 0; i < r.length(); i++) {
                JSONObject o = r.getJSONObject(i);
                LocalDate day = o.has("day") ? LocalDate.parse(o.getString("day")) : null;
                When.Repeat re = o.has("repeat") ? new When.Repeat(When.Kind.valueOf(o.getString("repeat")), o.optInt("every", 1), o.optInt("days")) : When.Repeat.NEVER;
                is.add(new Item(o.getLong("id"), o.getString("title"), o.optString("note"), day, o.has("time") ? LocalTime.parse(o.getString("time")) : null, re, o.has("began") ? LocalDate.parse(o.getString("began")) : day,
                        o.optLong("list"), o.optLong("later"), o.optString("said"), o.optBoolean("shows"), o.optLong("done"), o.optLong("made")));
            }
            groups = gs;
            items = is;
        } catch (IOException | JSONException | RuntimeException e) {
            android.util.Log.e(TAG, "can't be read. It is put aside, never written over", e);
            if (!f.getBaseFile().renameTo(new File(c.getFilesDir(), "broken-" + System.currentTimeMillis() + ".json"))) android.util.Log.e(TAG, "nor put aside");
        }
    }

    /** Written before anything goes on: whoever says "done" to a notification may be the last thing that runs for hours. */
    private static void write(Context c) {
        AtomicFile f = file(c);
        FileOutputStream to = null;
        try {
            JSONArray g = new JSONArray(), r = new JSONArray();
            for (Group x : groups) g.put(new JSONObject().put("id", x.id()).put("name", x.name()));
            for (Item i : items) {
                JSONObject o = new JSONObject().put("id", i.id()).put("title", i.title()).put("note", i.note()).put("list", i.list()).put("later", i.later()).put("said", i.said()).put("shows", i.shows()).put("done", i.done()).put("made", i.made());
                if (i.day() != null) o.put("day", i.day().toString());
                if (i.time() != null) o.put("time", i.time().toString());
                if (i.began() != null) o.put("began", i.began().toString());
                if (i.repeat().kind() != When.Kind.NEVER) o.put("repeat", i.repeat().kind().name()).put("every", i.repeat().every()).put("days", i.repeat().days());
                r.put(o);
            }
            to = f.startWrite();
            to.write(new JSONObject().put("lists", g).put("reminders", r).toString().getBytes(StandardCharsets.UTF_8));
            f.finishWrite(to);
        } catch (IOException | JSONException e) {
            if (to != null) f.failWrite(to);
            android.util.Log.e(TAG, "not saved", e);
            android.widget.Toast.makeText(c, R.string.not_saved, android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private static void changed(Context c, boolean look) {
        write(c);
        if (look) Remind.look(c, false);
        for (Runnable r : new ArrayList<>(watching)) r.run();
    }

    static void watch(Runnable told) { watching.add(told); }
    static void unwatch(Runnable told) { watching.remove(told); }

    static List<Item> all(Context c) { read(c); return List.copyOf(items); }
    static List<Group> groups(Context c) { read(c); return List.copyOf(groups); }
    static Item find(Context c, long id) { read(c); for (Item i : items) if (i.id() == id) return i; return null; }
    static Group group(Context c, long id) { read(c); for (Group g : groups) if (g.id() == id) return g; return null; }

    /** Those with a day first, in order. The rest as they were made. */
    static final Comparator<Item> ORDER = Comparator.comparing((Item i) -> i.day() == null ? LocalDateTime.MAX : i.time() == null ? i.day().atStartOfDay() : i.due()).thenComparingLong(Item::made);

    static List<Item> open(Context c) { List<Item> o = new ArrayList<>(all(c)); o.removeIf(i -> i.done() != 0); o.sort(ORDER); return o; }
    static List<Item> done(Context c) { List<Item> o = new ArrayList<>(all(c)); o.removeIf(i -> i.done() == 0); o.sort((x, y) -> Long.compare(y.done(), x.done())); return o; }

    static void put(Context c, Item i) { quietly(c, i); changed(c, true); }

    private static void quietly(Context c, Item i) {
        read(c);
        for (int k = 0; k < items.size(); k++) if (items.get(k).id() == i.id()) { items.set(k, i); return; }
        items.add(i);
    }

    /** What the reminding itself has to remember. */
    static void told(Context c, List<Item> now) { for (Item i : now) quietly(c, i); if (!now.isEmpty()) changed(c, false); }

    /** One that repeats goes on to its next day, and what was done stays in the list of those. */
    static void done(Context c, long id) {
        Item i = find(c, id);
        if (i == null || i.done() != 0) return;
        LocalDate today = LocalDate.now(), next = i.day() == null ? null : i.repeat().next(i.began(), i.day().isAfter(today) ? i.day() : today);
        // Done early in the day, before its time: today's is over. One that was late by days doesn't come back for each of them.
        if (next == null) quietly(c, i.done(System.currentTimeMillis()));
        else {
            Item was = i.done(System.currentTimeMillis());
            quietly(c, new Item(id(), was.title(), was.note(), was.day(), was.time(), When.Repeat.NEVER, was.day(), was.list(), 0, was.said(), false, was.done(), was.made()));
            quietly(c, new Item(i.id(), i.title(), i.note(), next, i.time(), i.repeat(), i.began(), i.list(), 0, "", false, 0, i.made()));
        }
        changed(c, true);
    }

    static void undone(Context c, long id) { Item i = find(c, id); if (i != null && i.done() != 0) put(c, i.done(0).said(false)); }

    static void delete(Context c, Set<Long> ids) { read(c); items.removeIf(i -> ids.contains(i.id())); changed(c, true); }

    static long group(Context c, String name) { read(c); long id = id(); groups.add(new Group(id, name)); changed(c, false); return id; }
    static void rename(Context c, long id, String name) { read(c); groups.replaceAll(g -> g.id() == id ? new Group(id, name) : g); changed(c, false); }

    /** The list and what is still open in it. */
    static void drop(Context c, long id) { read(c); groups.removeIf(g -> g.id() == id); items.removeIf(i -> i.list() == id && i.done() == 0); items.replaceAll(i -> i.list() == id ? i.in(0) : i); changed(c, true); }

    private Book() {}
}
