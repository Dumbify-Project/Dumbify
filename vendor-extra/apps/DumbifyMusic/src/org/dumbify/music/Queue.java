package org.dumbify.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** What plays, in which order. Knows nothing about sound, so tests/queue.sh can try it on a computer. The same song may be in it twice. */
final class Queue<T> {
    enum Repeat { OFF, ALL, ONE }

    /** @param n tells two of the same apart */
    record Item<T>(long n, T what) {}

    private static long count;
    private final ArrayList<Item<T>> order = new ArrayList<>(), plain = new ArrayList<>();       // plain: how it was before shuffling. Only then
    private int at = -1;
    private boolean shuffled;
    private Repeat repeat = Repeat.OFF;

    private static <T> List<Item<T>> wrap(List<T> all) {
        List<Item<T>> out = new ArrayList<>();
        for (T t : all) out.add(new Item<>(++count, t));
        return out;
    }

    List<Item<T>> all() { return List.copyOf(order); }
    int at() { return at; }
    int size() { return order.size(); }
    boolean shuffled() { return shuffled; }
    Repeat repeat() { return repeat; }
    void repeat(Repeat r) { repeat = r; }
    T now() { return at < 0 ? null : order.get(at).what(); }
    void go(int to) { at = order.isEmpty() ? -1 : Math.max(0, Math.min(order.size() - 1, to)); }

    /** Something new to play. @param start where in it, or -1 for anywhere */
    void set(List<T> all, int start, boolean shuffle, Random dice) {
        order.clear();
        plain.clear();
        order.addAll(wrap(all));
        shuffled = false;
        at = -1;
        if (order.isEmpty()) return;
        at = start >= 0 && start < order.size() ? start : shuffle ? dice.nextInt(order.size()) : 0;
        if (shuffle) shuffle(true, dice);
    }

    /** What plays goes on. On: it comes first and everything else follows in any order. Off: everything is where it was. */
    void shuffle(boolean on, Random dice) {
        if (on == shuffled) return;
        shuffled = on;
        if (order.isEmpty()) return;
        Item<T> now = order.get(at);
        if (on) {
            plain.clear();
            plain.addAll(order);
            order.remove(at);
            Collections.shuffle(order, dice);
            order.add(0, now);
            at = 0;
        } else {
            order.clear();
            order.addAll(plain);
            plain.clear();
            at = order.indexOf(now);
        }
    }

    /** As it was saved: the order it had, and the order from before shuffling as places in that. */
    void restore(List<T> all, List<Integer> before, int start, Repeat r) {
        order.clear();
        plain.clear();
        order.addAll(wrap(all));
        repeat = r;
        shuffled = before != null && before.size() == order.size() && before.stream().distinct().count() == before.size() && before.stream().allMatch(i -> i >= 0 && i < order.size());
        if (shuffled) for (int i : before) plain.add(order.get(i));
        at = -1;
        go(start);
    }

    /** Null when nothing is shuffled. */
    List<Integer> before() {
        if (!shuffled) return null;
        java.util.Map<Item<T>, Integer> where = new java.util.HashMap<>();
        for (int i = 0; i < order.size(); i++) where.put(order.get(i), i);
        return plain.stream().map(where::get).toList();
    }

    /** What comes after this. @param itself the song ended, nobody pressed anything. -1 when that was all */
    int next(boolean itself) {
        if (at < 0) return -1;
        if (itself && repeat == Repeat.ONE) return at;
        if (at + 1 < order.size()) return at + 1;
        return repeat == Repeat.ALL || !itself && repeat == Repeat.ONE ? 0 : -1;
    }

    /** What came before, or -1. */
    int last() { return at > 0 ? at - 1 : at == 0 && repeat == Repeat.ALL ? order.size() - 1 : -1; }

    /** Right after what plays now. */
    void after(List<T> all) {
        List<Item<T>> in = wrap(all);
        if (shuffled) plain.addAll(at < 0 ? 0 : plain.indexOf(order.get(at)) + 1, in);
        order.addAll(at + 1, in);
        if (at < 0) go(0);
    }

    /** At the very end. */
    void add(List<T> all) {
        List<Item<T>> in = wrap(all);
        order.addAll(in);
        if (shuffled) plain.addAll(in);
        if (at < 0) go(0);
    }

    void move(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= order.size() || to >= order.size()) return;
        Item<T> now = order.get(at);
        order.add(to, order.remove(from));
        at = order.indexOf(now);
    }

    /** @return whether that was the one playing. What followed is then in its place */
    boolean take(int i) {
        if (i < 0 || i >= order.size()) return false;
        plain.remove(order.get(i));
        order.remove(i);
        boolean mine = i == at;
        if (i < at) at--;
        if (order.isEmpty()) { at = -1; shuffled = false; } else if (at >= order.size()) at = 0;
        return mine;
    }
}
