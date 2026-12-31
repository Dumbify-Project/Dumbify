package org.dumbify.notes;

/**
 * A note is plain text. A line that starts with one of three signs is something to tick, something ticked, or a dot in a list. So nothing
 * is ever stored that only this app could read. Knows nothing about Android: tests/lines.sh tries it on a computer.
 */
final class Lines {
    static final char OPEN = '☐', DONE = '☑', DOT = '•';

    static boolean mark(char c) { return c == OPEN || c == DONE || c == DOT; }

    static int start(CharSequence s, int at) { while (at > 0 && s.charAt(at - 1) != '\n') at--; return at; }
    static int end(CharSequence s, int at) { while (at < s.length() && s.charAt(at) != '\n') at++; return at; }

    /** The sign this line starts with, or 0. */
    static char of(CharSequence s, int at) { int a = start(s, at); return a < s.length() && mark(s.charAt(a)) ? s.charAt(a) : 0; }

    /** Text and where the cursor, or both ends of what is selected, ended up. */
    record Edit(String text, int from, int to) {}

    /** Makes every line that is touched into [kind], or back into plain ones when all of them already are. */
    static Edit turn(String s, int from, int to, char kind) {
        int a = start(s, from), b = end(s, to);
        String[] lines = s.substring(a, b).split("\n", -1);
        boolean all = true;
        for (String l : lines) if (!l.isBlank() || lines.length == 1) all &= !l.isEmpty() && (l.charAt(0) == kind || kind == OPEN && l.charAt(0) == DONE);
        StringBuilder out = new StringBuilder();
        int f = from, t = to, at = a;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            boolean has = !l.isEmpty() && mark(l.charAt(0)), skip = l.isBlank() && lines.length > 1;
            String bare = has ? l.substring(1) : l, now = all ? bare : skip ? l : has && kind == OPEN && l.charAt(0) == DONE ? l : kind + bare;
            int more = now.length() - l.length();
            if (at < from || at == from && more > 0) f += more;
            if (at < to || at == to && more > 0) t += more;
            out.append(i > 0 ? "\n" : "").append(now);
            at += l.length() + 1;
        }
        String text = s.substring(0, a) + out + s.substring(b);
        return new Edit(text, Math.max(a, Math.min(f, text.length())), Math.max(a, Math.min(t, text.length())));
    }

    static String flip(String s, int at) {
        int a = start(s, at);
        char c = of(s, at);
        return c == OPEN || c == DONE ? s.substring(0, a) + (c == OPEN ? DONE : OPEN) + s.substring(a + 1) : s;
    }

    /** What a new line at [at], just typed, should start with: the same as the one before. 0 for nothing, and DOT + 1 when that one was empty and the list ends. */
    static final char ENDS = DOT + 1;
    static char next(CharSequence s, int at) {
        int before = at - 1;                                        // the line break itself
        if (before < 0 || s.charAt(before) != '\n') return 0;
        char c = of(s, before);
        if (c == 0) return 0;
        if (start(s, before) + 1 == before) return ENDS;
        return c == DONE ? OPEN : c;
    }

    private static String bare(String l) { return (!l.isEmpty() && mark(l.charAt(0)) ? l.substring(1) : l).strip(); }

    /** The first line with anything in it. */
    static String title(String s) { for (String l : s.split("\n")) if (!bare(l).isEmpty()) return bare(l); return ""; }

    /** What follows the title, on one line. */
    static String more(String s) {
        StringBuilder out = new StringBuilder();
        boolean first = true;
        for (String l : s.split("\n")) {
            if (bare(l).isEmpty()) continue;
            if (first) { first = false; continue; }
            if (out.length() > 0) out.append("  ");
            if (l.charAt(0) == OPEN || l.charAt(0) == DONE || l.charAt(0) == DOT) out.append(l.charAt(0)).append(' ');
            out.append(bare(l));
            if (out.length() > 240) break;
        }
        return out.toString();
    }

    /** How many there are to tick, and how many are. */
    static int[] count(String s) {
        int all = 0, done = 0;
        for (String l : s.split("\n")) if (!l.isEmpty()) { if (l.charAt(0) == DONE) done++; if (l.charAt(0) == DONE || l.charAt(0) == OPEN) all++; }
        return new int[] {all, done};
    }

    /** As everyone else writes it, for a file or another app. */
    static String out(String s) {
        String[] lines = s.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            char c = lines[i].isEmpty() ? 0 : lines[i].charAt(0);
            if (mark(c)) lines[i] = (c == OPEN ? "- [ ] " : c == DONE ? "- [x] " : "- ") + lines[i].substring(1);
        }
        return String.join("\n", lines);
    }

    /** And back. */
    static String in(String s) {
        String[] lines = s.replace("\r\n", "\n").replace('\r', '\n').replace("\uFEFF", "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i], t = l.stripLeading();
            if (t.regionMatches(true, 0, "- [x] ", 0, 6) || t.regionMatches(true, 0, "* [x] ", 0, 6)) lines[i] = DONE + t.substring(6);
            else if (t.startsWith("- [ ] ") || t.startsWith("* [ ] ")) lines[i] = OPEN + t.substring(6);
            else if (t.startsWith("- ") || t.startsWith("* ")) lines[i] = DOT + t.substring(2);
        }
        return String.join("\n", lines);
    }

    /** A file name made of the title, that every computer accepts. */
    static String file(String s) {
        String t = title(s).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
        while (t.startsWith(".")) t = t.substring(1).strip();
        if (t.length() > 60) t = t.substring(0, Character.isHighSurrogate(t.charAt(59)) ? 59 : 60).strip();
        while (t.endsWith(".")) t = t.substring(0, t.length() - 1).strip();
        return t;
    }

    private Lines() {}
}
