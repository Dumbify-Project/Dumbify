package org.dumbify.contacts;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The reader of contact files, on this computer: tests/cards.sh */
public final class TryCards {
    private static int bad;

    private static void is(String what, Object got, Object wanted) {
        if (!String.valueOf(got).equals(String.valueOf(wanted))) { bad++; System.out.println("PROBLEM  " + what + ": got " + got + ", wanted " + wanted); }
    }

    private static List<Vcard> read(String s) throws Exception {
        List<Vcard> all = new ArrayList<>();
        Vcard.read(new BufferedReader(new InputStreamReader(new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)), StandardCharsets.ISO_8859_1)), all::add);
        return all;
    }

    public static void main(String[] a) throws Exception {
        // As iCloud and iPhones write them
        Vcard v = read("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Núñez;Zoë;Marie;;\r\nFN:Zoë Marie Núñez\r\nORG:Bakery\\, Sons;Ovens\r\nitem1.TEL;type=pref:+1 (555) 010-1234\r\nitem1.X-ABLabel:_$!<Mobile>!$_\r\n"
                + "TEL;type=HOME;type=VOICE:555-0102\r\nTEL;type=IPHONE;type=CELL;type=VOICE;type=pref:555-0103\r\nEMAIL;type=INTERNET;type=WORK:zoe@example.com\r\nitem2.ADR;type=HOME;type=pref:;;12 High St\\nFlat 2;Springfield;IL;62701;United States\r\n"
                + "BDAY;X-APPLE-OMIT-YEAR=1604:1604-05-01\r\nNOTE:Line one\\nline two \\; and a very long line that has been fold\r\n ed over\r\nPHOTO;ENCODING=b;TYPE=JPEG:AAEC\r\n AwQF\r\nEND:VCARD\r\n").get(0);
        is("name", v.name + "|" + v.given + "|" + v.family + "|" + v.middle, "Zoë Marie Núñez|Zoë|Núñez|Marie");
        is("numbers", v.numbers, "[Item[value=+1 (555) 010-1234, kind=other], Item[value=555-0102, kind=home], Item[value=555-0103, kind=mobile]]");
        is("email", v.emails, "[Item[value=zoe@example.com, kind=work]]");
        is("address", v.addresses.get(0).value(), "12 High St\nFlat 2\nSpringfield IL 62701\nUnited States");
        is("company", v.company, "Bakery, Sons, Ovens");
        is("birthday without a year", v.birthday, "--05-01");
        is("folded note", v.notes, "Line one\nline two ; and a very long line that has been folded over");
        is("photo", v.photo.length, 6);
        // As old phones do
        List<Vcard> old = read("BEGIN:VCARD\nVERSION:2.1\nN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:M=C3=BCller;J=C3=BCrgen;;;\nTEL;CELL:0170123\nTEL;HOME;VOICE:030456\nNOTE;ENCODING=QUOTED-PRINTABLE:one=0D=0Atwo th=\nree\nEND:VCARD\n\nBEGIN:VCARD\nVERSION:2.1\nTEL;CELL:999\nEND:VCARD\nBEGIN:VCARD\nEND:VCARD\n");
        is("how many", old.size(), 2);                                          // the empty one isn't anybody
        is("quoted name", old.get(0).name, "Jürgen Müller");
        is("old kinds", old.get(0).numbers, "[Item[value=0170123, kind=mobile], Item[value=030456, kind=home]]");
        is("quoted note", old.get(0).notes, "one\ntwo three");
        is("only a number", old.get(1).name + old.get(1).numbers.get(0).value(), "999");
        // The newest kind
        Vcard n = read("\uFEFFBEGIN:VCARD\nVERSION:4.0\nFN:Ann O:Neil\nTEL;VALUE=uri;TYPE=\"voice,work\":tel:+44-20-7946-0000\nBDAY:19850412\nPHOTO:data:image/png;base64,AAEC\nEND:VCARD").get(0);
        is("newest", n.name + "|" + n.numbers + "|" + n.birthday + "|" + n.photo.length, "Ann O:Neil|[Item[value=+44-20-7946-0000, kind=work]]|1985-04-12|3");
        is("rubbish", read("hello\nBEGIN:VCARD\nno colon here\nPHOTO;VALUE=uri:http://example.com/a.jpg\nBDAY:soon\nFN:Bo\nEND:VCARD").get(0).name, "Bo");
        System.out.println(bad == 0 ? "ok       contact files are read right" : bad + " wrong");
        System.exit(bad == 0 ? 0 : 1);
    }
}
