package org.dumbify.notes;

/** The lists inside a note, on this computer: tests/lines.sh */
public final class TryLines {
    private static int bad;

    private static void is(String what, Object got, Object wanted) {
        String g = String.valueOf(got).replace("\n", "/"), w = String.valueOf(wanted).replace("\n", "/");
        if (g.equals(w)) System.out.println("ok       " + what); else { bad++; System.out.println("PROBLEM  " + what + ": got '" + g + "', wanted '" + w + "'"); }
    }

    private static String turn(String s, int a, int b, char k) { Lines.Edit e = Lines.turn(s, a, b, k); return e.text() + " " + e.from() + "," + e.to(); }

    public static void main(String[] args) {
        is("a line becomes something to tick", turn("a\nmilk\nb", 4, 4, Lines.OPEN), "a\n☐milk\nb 5,5");
        is("and a plain one again", turn("a\n☐milk\nb", 5, 5, Lines.OPEN), "a\nmilk\nb 4,4");
        is("also when it was ticked", turn("☑milk", 5, 5, Lines.OPEN), "milk 4,4");
        is("with the cursor before the sign", turn("☐milk", 0, 0, Lines.OPEN), "milk 0,0");
        is("an empty line can start a list", turn("", 0, 0, Lines.OPEN), "☐ 1,1");
        is("several lines at once", turn("a\nb\n\nc", 0, 5, Lines.OPEN), "☐a\n☐b\n\n☐c 1,8");
        is("those that are ticked stay so", turn("☑a\nb", 0, 4, Lines.OPEN), "☑a\n☐b 0,5");
        is("and back all together", turn("☑a\n☐b", 0, 5, Lines.OPEN), "a\nb 0,3");
        is("from ticks to dots", turn("☐a\n☑b", 1, 4, Lines.DOT), "•a\n•b 1,4");
        is("ticking", Lines.flip("a\n☐b", 3), "a\n☑b");
        is("and not", Lines.flip("☑b", 0), "☐b");
        is("a plain line can't be ticked", Lines.flip("abc", 1), "abc");
        is("return goes on with the list", Lines.next("☐a\n", 3), Lines.OPEN);
        is("the new one isn't ticked", Lines.next("☑a\n", 3), Lines.OPEN);
        is("dots too", Lines.next("x\n•a\nb", 5), Lines.DOT);
        is("on an empty one it ends", Lines.next("☐a\n☐\n", 5), Lines.ENDS);
        is("a plain line starts nothing", (int) Lines.next("a\n", 2), 0);
        is("nor does the first", (int) Lines.next("\n", 1), 0);
        is("the title is the first line with words", Lines.title("\n  \n☐ Shop \nmilk"), "Shop");
        is("and the rest follows", Lines.more("Shop\n\n☐milk\n☑bread\nsoon"), "☐ milk  ☑ bread  soon");
        is("an empty note has neither", Lines.title(" \n") + Lines.more("☐"), "");
        int[] n = Lines.count("a\n☐b\n☑c\n☑d\n•e");
        is("two of three are done", n[1] + " of " + n[0], "2 of 3");
        String s = "\nShop\n☐milk\n☑bread\n•dot\n\n  as it is\n- [y] no";
        is("written the usual way", Lines.out(s), "\nShop\n- [ ] milk\n- [x] bread\n- dot\n\n  as it is\n- [y] no");
        is("and read again", Lines.in(Lines.out("Shop\n☐milk\n☑bread\n•dot\n\nend\n")), "Shop\n☐milk\n☑bread\n•dot\n\nend\n");
        is("from Windows and others", Lines.in("\uFEFFa\r\n* [X] b\r\n  - c"), "a\n☑b\n•c");
        is("a file name any computer takes", Lines.file("a/b: \"what?\" <1>..."), "a b what 1");
        is("not a hidden one", Lines.file("../etc"), "etc");
        is("nor an endless one", Lines.file("x".repeat(500)).length(), 60);
        is("nor half a smiley", Lines.file("x".repeat(59) + "😀😀").length(), 59);
        System.exit(bad == 0 ? 0 : 1);
    }
}
