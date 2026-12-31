package org.dumbify.calculator;

import java.util.Locale;

/** The calculator's arithmetic, on this computer: tests/sums.sh */
public final class TrySums {
    private static int bad;

    /** Keys as they are on the screen. c clears, < deletes, = answers. */
    private static void is(String keys, String wanted) {
        Sum s = new Sum();
        String got;
        try {
            for (char k : keys.replace(" ", "").toCharArray()) {
                if (k == 'c') s.clear(); else if (k == '<') s.back(); else if (k == '=') s.equals(); else s.press(k == '-' ? '−' : k == '*' ? '×' : k == '/' ? '÷' : k);
            }
            got = s.value() == null ? "" : Sum.shown(Sum.plain(s.value()), Locale.US);
        } catch (Sum.TooBig e) { got = "too big"; } catch (ArithmeticException e) { got = "impossible"; }
        if (!got.equals(wanted)) { bad++; System.out.println("PROBLEM  " + keys + " gave " + got + ", wanted " + wanted); }
    }

    private static void typed(String keys, String wanted) {
        Sum s = new Sum();
        for (char k : keys.toCharArray()) if (k == '=') s.equals(); else if (k == '<') s.back(); else s.press(k == '-' ? '−' : k == '*' ? '×' : k == '/' ? '÷' : k);
        String got = Sum.shown(s.typed(), Locale.US);
        if (!got.equals(wanted)) { bad++; System.out.println("PROBLEM  typing " + keys + " showed " + got + ", wanted " + wanted); }
    }

    public static void main(String[] a) {
        is("0.1+0.2", "0.3");             is("2+3*4", "14");               is("2*3+4*5", "26");
        is("10-2-3", "5");                is("100/10/5", "2");             is("8/2*4", "16");
        is("1/3*3", "1");                 is("1/3=*3", "1");               is("2/3=", "0.666666666666667");
        is("200+10%", "220");             is("200-10%", "180");            is("200*10%", "20");
        is("50%", "0.5");                 is("200+10%+5", "225");          is("200+10%*3", "200.3");
        is("5+", "5");                    is("5+*3", "15");                is("5*-3", "−15");
        is("5*-+3", "8");                 is("-5+2", "−3");                is("5--3", "2");
        is("6/0", "impossible");          is("0/5", "0");                  is("6/0.0", "impossible");
        is("5+3=2", "2");                 is("5+3=+2", "10");              is("5+3=<", "");
        is("1..5+1", "2.5");              is(".5+.5", "1");                is("007+1", "8");
        is("999999999999999+1", "1 × 10^15");                              is("999999999999999", "999,999,999,999,999");
        is("1000000*1000000", "1,000,000,000,000");                        is("1/1000000000000=", "1 × 10^−12");
        is("50%2", "1");                  is("3-3", "0");                  is("-3*-3", "9");
        is("5-8=*2", "−6");               is("12<+3", "4");                is("", "");  is("-", "");
        is("9999999999999*9999999999999=*9999999999999=*9999999999999=*9999999999999=*9999999999999=*9999999999999=*9999999999999=*9999999999999=", "too big");
        typed("1234567*2", "1,234,567 × 2");  typed("1234.5678", "1,234.5678");  typed("5+-3", "5 − 3");  typed("5*-3", "5 × −3");
        typed("1.+2", "1 + 2");               typed("+5", "5");                  typed("5-8=", "−3");     typed("12345678901234567", "123,456,789,012,345");
        System.out.println(bad == 0 ? "ok       the sums are right" : bad + " wrong");
        System.exit(bad == 0 ? 0 : 1);
    }
}
