package org.dumbify.contacts;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Reads contact files, the old kind (2.1) and the newer ones (3.0 and 4.0), one person at a time, so that a file with thousands of
 * photos fits in memory. Knows nothing about Android: scripts/build/emulator/tests/TryCards.java runs it on any computer.
 */
final class Vcard {
    /** A number, address or date, and what it is for: mobile, home, work or other. */
    record Item(String value, String kind) {}

    String name = "", given = "", family = "", middle = "", prefix = "", suffix = "", company = "", notes = "", birthday = "";
    final List<Item> numbers = new ArrayList<>(), emails = new ArrayList<>(), addresses = new ArrayList<>();
    byte[] photo;

    private boolean anything() { return !name.isEmpty() || !numbers.isEmpty() || !emails.isEmpty() || !company.isEmpty(); }

    /** @param in opened as ISO-8859-1, so that every byte survives until its own line says how it is written */
    static void read(BufferedReader in, Consumer<Vcard> each) throws IOException {
        Vcard now = null;
        String line = in.readLine(), next;
        for (; line != null; line = next) {
            next = in.readLine();
            StringBuilder whole = new StringBuilder(line);
            boolean quoted = head(line).toUpperCase(Locale.ROOT).contains("QUOTED-PRINTABLE");
            while (next != null) {
                if (quoted && !whole.isEmpty() && whole.charAt(whole.length() - 1) == '=') { whole.setLength(whole.length() - 1); whole.append(next); }
                else if (!next.isEmpty() && (next.charAt(0) == ' ' || next.charAt(0) == '\t')) whole.append(next, 1, next.length());        // folded
                else break;
                next = in.readLine();
            }
            String l = whole.toString();
            if (l.startsWith("\u00EF\u00BB\u00BF")) l = l.substring(3);
            String plain = l.trim().toUpperCase(Locale.ROOT);
            if (plain.equals("BEGIN:VCARD")) now = new Vcard();
            else if (plain.equals("END:VCARD")) {
                if (now != null) { now.finish(); if (now.anything()) each.accept(now); }
                now = null;
            } else if (now != null) now.take(l);
        }
    }

    private static String head(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == '"') inQuotes = !inQuotes;
            if (line.charAt(i) == ':' && !inQuotes) return line.substring(0, i);
        }
        return "";
    }

    private void take(String line) {
        String head = head(line);
        if (head.isEmpty()) return;
        String raw = line.substring(head.length() + 1), big = head.toUpperCase(Locale.ROOT);
        String what = big.split(";", 2)[0];
        what = what.substring(what.lastIndexOf('.') + 1);                      // "item1.TEL"
        if (what.equals("PHOTO")) { photo(big, raw); return; }
        Charset set = StandardCharsets.UTF_8;
        for (String p : big.split(";")) if (p.startsWith("CHARSET=")) try { set = Charset.forName(p.substring(8)); } catch (IllegalArgumentException e) { set = StandardCharsets.UTF_8; }
        String v = big.contains("QUOTED-PRINTABLE") ? unquote(raw, set) : new String(raw.getBytes(StandardCharsets.ISO_8859_1), set);
        switch (what) {
            case "FN" -> name = clean(v);
            case "N" -> {
                List<String> p = parts(v);
                family = p.get(0); given = at(p, 1); middle = at(p, 2); prefix = at(p, 3); suffix = at(p, 4);
            }
            case "TEL" -> add(numbers, clean(v).replaceFirst("(?i)^tel:", ""), big);
            case "EMAIL" -> add(emails, clean(v), big);
            case "ADR" -> {
                List<String> p = parts(v);                                     // box, extra, street, town, region, code, country
                List<String> lines = new ArrayList<>();
                for (int i : new int[] {0, 1, 2}) if (!at(p, i).isEmpty()) lines.add(at(p, i));
                String town = String.join(" ", at(p, 3), at(p, 4), at(p, 5)).trim().replaceAll(" +", " ");
                if (!town.isEmpty()) lines.add(town);
                if (!at(p, 6).isEmpty()) lines.add(at(p, 6));
                add(addresses, String.join("\n", lines), big);
            }
            case "ORG" -> company = String.join(", ", parts(v).stream().filter(s -> !s.isEmpty()).toList());
            case "NOTE" -> notes = notes.isEmpty() ? clean(v) : notes + "\n" + clean(v);
            case "BDAY" -> birthday = date(clean(v), big);
            default -> {}
        }
    }

    private void finish() {
        if (name.isEmpty()) name = String.join(" ", prefix, given, middle, family, suffix).trim().replaceAll(" +", " ");
    }

    private static void add(List<Item> to, String v, String head) {
        if (v.isEmpty()) return;
        for (Item i : to) if (i.value.equals(v)) return;
        to.add(new Item(v, has(head, "CELL") || has(head, "MOBILE") || has(head, "IPHONE") ? "mobile" : has(head, "HOME") ? "home" : has(head, "WORK") ? "work" : to.isEmpty() && has(head, "VOICE") ? "mobile" : "other"));
    }

    /** As its own word: in "TYPE=HOME,VOICE" or, in the old kind, just ";HOME;". */
    private static boolean has(String head, String word) { return head.matches(".*[;,=\"]" + word + "([;,\"].*)?"); }

    /** 1990-05-01, or --05-01 when the year isn't known. Apple writes 1604 for that. Anything else is left out. */
    private static String date(String v, String head) {
        String d = v.replaceFirst("T.*", "").replace("-", "");
        boolean noYear = v.startsWith("--") && d.length() == 4;
        if (noYear && d.matches("\\d{4}")) return "--" + d.substring(0, 2) + "-" + d.substring(2);
        if (!d.matches("\\d{8}")) return "";
        String rest = d.substring(4, 6) + "-" + d.substring(6);
        return d.startsWith("1604") || head.contains("X-APPLE-OMIT-YEAR=" + d.substring(0, 4)) ? "--" + rest : d.substring(0, 4) + "-" + rest;
    }

    private void photo(String head, String raw) {
        String data = raw.startsWith("data:") ? raw.substring(raw.indexOf(',') + 1) : head.contains("BASE64") || head.contains("ENCODING=B") ? raw : "";
        if (data.isEmpty()) return;                                             // a link to somewhere: not fetched
        try {
            photo = Base64.getMimeDecoder().decode(data);
        } catch (IllegalArgumentException e) {
            photo = null;
        }
    }

    private static String at(List<String> p, int i) { return i < p.size() ? p.get(i) : ""; }

    /** Cuts at semicolons, but not at \; */
    private static List<String> parts(String v) {
        List<String> all = new ArrayList<>();
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            if (v.charAt(i) == '\\' && i + 1 < v.length()) s.append(v, i, ++i + 1);
            else if (v.charAt(i) == ';') { all.add(clean(s.toString())); s.setLength(0); }
            else s.append(v.charAt(i));
        }
        all.add(clean(s.toString()));
        return all;
    }

    private static String clean(String v) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            if (v.charAt(i) != '\\' || i + 1 == v.length()) { s.append(v.charAt(i)); continue; }
            char n = v.charAt(++i);
            if (n == 'n' || n == 'N') s.append('\n');
            else if (n == ',' || n == ';' || n == '\\' || n == ':') s.append(n);
            else s.append('\\').append(n);
        }
        return s.toString().replace("\r", "").trim();
    }

    private static String unquote(String v, Charset set) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < v.length(); i++) {
            if (v.charAt(i) == '=' && i + 2 < v.length() + 0 && Character.digit(v.charAt(i + 1), 16) >= 0 && Character.digit(v.charAt(i + 2), 16) >= 0) {
                out.write(Integer.parseInt(v.substring(i + 1, i + 3), 16));
                i += 2;
            } else out.write(v.charAt(i));
        }
        return out.toString(set);
    }
}
