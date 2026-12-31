package org.dumbify.calculator;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * What has been typed, and what it comes to. Counts in decimals, so 0.1 + 0.2 is 0.3. Multiplies before it adds, as at school.
 * Nothing here knows about Android: scripts/build/emulator/tests/TrySums.java runs it on any computer.
 */
final class Sum {
    static final class TooBig extends ArithmeticException { TooBig() { super("too big"); } }

    private static final MathContext EXACT = new MathContext(34, RoundingMode.HALF_EVEN), SHOWN = new MathContext(15, RoundingMode.HALF_UP);
    private static final int LONGEST = 80, DIGITS = 15;
    private String typed = "";
    /** The last answer, in full. While what is typed starts with it, this is used, so a third times three is one. */
    private String carried = "";
    private BigDecimal carry;

    private String text;                                // being read, and how far
    private int at;

    String typed() { return typed; }
    boolean empty() { return typed.isEmpty(); }
    /** Only an answer is showing, nothing typed after it. */
    boolean answered() { return carry != null && typed.equals(carried); }

    private static boolean op(char c) { return "+−×÷".indexOf(c) >= 0; }
    private char last() { return typed.isEmpty() ? ' ' : typed.charAt(typed.length() - 1); }

    /** 0 to 9, point, + − × ÷ or %. What makes no sense is left out rather than complained about. */
    void press(char c) {
        if (typed.length() >= LONGEST) return;
        if (Character.isDigit(c) || c == '.') {
            if (answered()) clear();
            if (last() == '%') typed += '×';
            int from = typed.length();
            while (from > 0 && !op(typed.charAt(from - 1))) from--;
            String number = typed.substring(from);
            if (c == '.') { if (!number.contains(".")) typed += number.isEmpty() ? "0." : "."; return; }
            if (number.replace(".", "").length() >= DIGITS) return;
            if (number.equals("0")) typed = typed.substring(0, from);
            typed += c;
            return;
        }
        if (last() == '.') typed = typed.substring(0, typed.length() - 1);
        if (c == '%') { if (Character.isDigit(last())) typed += c; return; }
        if (c == '−' && (typed.isEmpty() || last() == '×' || last() == '÷')) { typed += c; return; }     // a number below zero
        while (op(last())) typed = typed.substring(0, typed.length() - 1);
        if (!typed.isEmpty()) typed += c;
    }

    void back() {
        if (answered()) clear();
        else if (!typed.isEmpty()) typed = typed.substring(0, typed.length() - 1);
        if (carry != null && !typed.startsWith(carried)) carry = null;
    }

    void clear() {
        typed = carried = "";
        carry = null;
    }

    /** The answer takes the place of the sum. */
    void equals() {
        BigDecimal v = value();
        if (v == null) return;
        carry = v;
        typed = carried = plain(v);
    }

    /** Null when there is nothing to work out yet. An unfinished end, as in "5 +", is left out. */
    BigDecimal value() {
        text = typed;
        while (!text.isEmpty() && op(text.charAt(text.length() - 1))) text = text.substring(0, text.length() - 1);
        if (text.isEmpty()) return null;
        at = 0;
        BigDecimal sum = product(null, 1);
        while (at < text.length()) sum = product(sum, text.charAt(at++) == '−' ? -1 : 1);
        if (sum.signum() != 0 && Math.abs((long) sum.precision() - sum.scale()) > 100) throw new TooBig();
        return sum;
    }

    /** Is there a sum here, or only a number? */
    boolean worthShowing() {
        for (int i = 1; i < typed.length() - 1; i++) if (op(typed.charAt(i)) && !answered()) return !typed.equals(carried);
        return last() == '%';
    }

    /** Numbers multiplied and divided. A lone "10%" added to something is ten percent of that something. */
    private BigDecimal product(BigDecimal before, int sign) {
        int from = at;
        BigDecimal v = number();
        boolean percent = text.charAt(at - 1) == '%' && (at == text.length() || text.charAt(at) == '+' || text.charAt(at) == '−') && from < at;
        if (percent && before != null) v = before.multiply(v, EXACT);
        while (at < text.length() && (text.charAt(at) == '×' || text.charAt(at) == '÷')) {
            boolean times = text.charAt(at++) == '×';
            BigDecimal n = number();
            if (!times && n.signum() == 0) throw new ArithmeticException("divided by zero");
            v = times ? v.multiply(n, EXACT) : v.divide(n, EXACT);
        }
        return before == null ? v : sign < 0 ? before.subtract(v, EXACT) : before.add(v, EXACT);
    }

    private BigDecimal number() {
        BigDecimal v;
        boolean below = false;
        if (at == 0 && carry != null && text.startsWith(carried) && (text.length() == carried.length() || op(text.charAt(carried.length())) || text.charAt(carried.length()) == '%')) {
            at = carried.length();
            v = carry;
        } else {
            if (text.charAt(at) == '−') { below = true; at++; }
            int from = at;
            while (at < text.length() && (Character.isDigit(text.charAt(at)) || text.charAt(at) == '.')) at++;
            String n = text.substring(from, at);
            v = n.isEmpty() ? BigDecimal.ZERO : new BigDecimal(n.endsWith(".") ? n.substring(0, n.length() - 1) : n);
        }
        while (at < text.length() && text.charAt(at) == '%') { at++; v = v.movePointLeft(2); }
        return below ? v.negate() : v;
    }

    /** As it is typed: no grouping, a real minus sign, at most 15 digits. Very large and very small numbers as powers of ten. */
    static String plain(BigDecimal v) {
        BigDecimal r = v.round(SHOWN).stripTrailingZeros();
        int power = r.precision() - r.scale() - 1;
        String s;
        if (r.signum() == 0) s = "0";
        else if (power > 14 || power < -9) s = r.scaleByPowerOfTen(-power).round(new MathContext(9)).stripTrailingZeros().toPlainString() + "E" + power;
        else s = r.toPlainString();
        return s.replace('-', '−');
    }

    /** For reading: thousands apart, a little air around the signs. */
    static String shown(String typed, Locale locale) {
        DecimalFormatSymbols s = DecimalFormatSymbols.getInstance(locale);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < typed.length(); ) {
            char c = typed.charAt(i);
            if (Character.isDigit(c)) {
                int from = i;
                while (i < typed.length() && Character.isDigit(typed.charAt(i))) i++;
                boolean fraction = from > 0 && typed.charAt(from - 1) == '.';
                for (int k = from; k < i; k++) {
                    if (k > from && !fraction && (i - k) % 3 == 0) out.append(s.getGroupingSeparator());
                    out.append((char) (s.getZeroDigit() + typed.charAt(k) - '0'));
                }
                continue;
            }
            boolean sign = c == '−' && (i == 0 || op(typed.charAt(i - 1)) || typed.charAt(i - 1) == 'E');
            if (c == '.') out.append(s.getDecimalSeparator());
            else if (c == 'E') out.append(" × 10^");
            else if (op(c) && !sign) out.append(' ').append(c).append(' ');
            else out.append(c);
            i++;
        }
        return out.toString();
    }

    /** To carry on after the screen has turned. */
    String[] save() { return new String[] {typed, carried, carry == null ? null : carry.toString()}; }

    void restore(String[] s) {
        typed = s[0];
        carried = s[1];
        carry = s[2] == null ? null : new BigDecimal(s[2]);
    }
}
