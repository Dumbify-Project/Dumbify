package org.dumbify.music;

import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

/** What Music plays in which order, on this computer: tests/queue.sh */
public final class TryQueue {
    private static int bad;

    private static void is(String what, Object got, Object wanted) {
        if (String.valueOf(got).equals(String.valueOf(wanted))) System.out.println("ok       " + what);
        else { bad++; System.out.println("PROBLEM  " + what + ": got '" + got + "', wanted '" + wanted + "'"); }
    }

    private static String all(Queue<String> q) { return q.all().stream().map(Queue.Item::what).collect(Collectors.joining()) + q.at(); }
    private static Queue<String> abcde(int at) { Queue<String> q = new Queue<>(); q.set(List.of("a", "b", "c", "d", "e"), at, false, new Random(1)); return q; }

    public static void main(String[] args) {
        Queue<String> q = abcde(2);
        is("starts where it was tapped", all(q), "abcde2");
        is("then the next one", q.next(true), 3);
        q.go(4);
        is("at the end it stops", q.next(true), -1);
        q.repeat(Queue.Repeat.ALL);
        is("repeating, it begins again", q.next(true), 0);
        q.go(0);
        is("and back from the first is the last", q.last(), 4);
        q.repeat(Queue.Repeat.ONE);
        is("repeating one stays with it", q.next(true), 0);
        is("but Next still goes on", q.next(false), 1);

        boolean kept = true, whole = true, back = true;
        for (int s = 0; s < 200; s++) {
            Random dice = new Random(s);
            q = abcde(s % 5);
            String now = q.now();
            q.shuffle(true, dice);
            kept &= q.now().equals(now) && q.at() == 0;
            whole &= q.all().stream().map(Queue.Item::what).sorted().collect(Collectors.joining()).equals("abcde");
            q.go(dice.nextInt(5));
            now = q.now();
            q.shuffle(false, dice);
            back &= all(q).equals("abcde" + "abcde".indexOf(now));
        }
        is("shuffling keeps what plays, first", kept, true);
        is("and loses nothing", whole, true);
        is("and undoes itself, wherever it got to", back, true);

        q = abcde(1);
        q.after(List.of("x", "y"));
        is("play next comes right after", all(q), "abxycde1");
        q.add(List.of("z"));
        is("add comes last", all(q), "abxycdez1");
        q = abcde(1);
        q.shuffle(true, new Random(3));
        q.after(List.of("x"));
        is("also when shuffled", q.all().get(1).what(), "x");
        q.shuffle(false, new Random(3));
        is("and in its place after", all(q), "abxcde1");

        q = abcde(2);
        q.move(0, 4);
        is("moving others keeps what plays", all(q) + q.now(), "bcdea1c");
        q.move(1, 3);
        is("and it can be moved itself", all(q) + q.now(), "bdeca3c");
        is("taking out one before", q.take(0) + all(q), "falsedeca2");
        is("taking out what plays", q.take(2) + all(q) + q.now(), "truedea2a");
        q.take(2);
        is("or that when it was last", all(q), "de0");
        q.take(0); q.take(0);
        is("until nothing is left", all(q) + q.now() + q.next(false), "-1null-1");
        q.add(List.of("n"));
        is("and then something again", all(q), "n0");

        q = new Queue<>();
        q.set(List.of("a", "a", "b"), 1, false, new Random(1));
        q.shuffle(true, new Random(5));
        q.shuffle(false, new Random(5));
        is("the same song twice stays the right one", all(q), "aab1");

        q = abcde(3);
        q.shuffle(true, new Random(9));
        q.go(2);
        Queue<String> r = new Queue<>();
        r.restore(q.all().stream().map(Queue.Item::what).toList(), q.before(), q.at(), Queue.Repeat.ALL);
        is("saved and read again it is the same", all(r) + r.repeat(), all(q) + "ALL");
        q.shuffle(false, new Random(1));
        r.shuffle(false, new Random(1));
        is("with the order from before", all(r), all(q));
        r.restore(List.of("a", "b"), List.of(0, 7), 9, Queue.Repeat.OFF);
        is("nonsense from a file does no harm", all(r) + r.shuffled(), "ab1false");
        System.exit(bad == 0 ? 0 : 1);
    }
}
