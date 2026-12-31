package org.dumbify.system;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;

import org.dumbify.look.Accent;
import org.dumbify.look.More;
import org.dumbify.look.Over;
import org.dumbify.look.Parts;

import java.util.List;

/** Every control of the kit on one page, to try and to photograph: am start -n org.dumbify.system/.MainActivity --es page controls. Nothing in the phone links to it. */
final class TryPage {
    static void fill(Activity a, LinearLayout page) {
        LinearLayout p = Parts.glass(a);
        int m = Parts.dp(a, 16);
        p.setPadding(m, m, m, m);
        page.addView(p, gap(a, 14));
        p.addView(new Parts.Line(a, "Line", .4f, v -> {}));
        p.addView(new Parts.Line(a, "Range", new float[] {.25f, .7f}, (x, y) -> {}));
        More.Progress some = new More.Progress(a), none = new More.Progress(a);
        some.show(.6f);
        none.show(-1);
        p.addView(some, gap(a, 10));
        p.addView(none, gap(a, 6));
        LinearLayout row = new LinearLayout(a);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        More.Gauge g = new More.Gauge(a);
        g.show(.6f, "60%");
        for (View v : new View[] {new More.Spinner(a), g, new More.Stepper(a, "Stepper", 3, 0, 9, String::valueOf, v -> {})}) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
            l.rightMargin = m;
            row.addView(v, l);
        }
        p.addView(row, gap(a, 10));
        page.addView(new More.Dots(a, 5, 1, v -> {}), small(a));
        page.addView(new More.Buds(a, "More", new More.Buds.Bud(org.dumbify.look.R.drawable.glyph_camera, "Camera", () -> {}), new More.Buds.Bud(org.dumbify.look.R.drawable.glyph_photo, "Photo", () -> {}),
                new More.Buds.Bud(org.dumbify.look.R.drawable.glyph_document, "File", () -> {})), small(a));
        page.addView(More.group(a, Parts.button(a, org.dumbify.look.R.drawable.glyph_copy, "Copy", () -> {}), Parts.button(a, org.dumbify.look.R.drawable.glyph_share, "Share", () -> {}), Parts.button(a, org.dumbify.look.R.drawable.glyph_trash, "Trash", () -> {})), small(a));
        View[] b = new View[5];
        List<Over.Item> items = List.of(new Over.Item(org.dumbify.look.R.drawable.glyph_edit, "Rename", () -> {}), new Over.Item(org.dumbify.look.R.drawable.glyph_copy, "Copy", () -> {}), new Over.Item(org.dumbify.look.R.drawable.glyph_trash, "Move to Trash", null, true, () -> {}));
        b[0] = Parts.pill(a, "Menu", Parts.QUIET, () -> Over.menu(b[0], items));
        b[1] = Parts.pill(a, "Held", Parts.QUIET, () -> Over.context(b[1], items));
        b[2] = Parts.pill(a, "Popover", Parts.QUIET, () -> { LinearLayout in = Parts.glass(a); in.setBackground(null); in.setPadding(m, m, m, m); in.addView(Parts.text(a, "A few words about the thing this points to.", 16, Parts.WHITE, 500)); Over.popover(b[2], in); });
        b[3] = Parts.pill(a, "Sheet", Parts.QUIET, () -> { LinearLayout in = new LinearLayout(a); in.setOrientation(LinearLayout.VERTICAL); in.setPadding(m, 0, m, m); in.addView(Parts.text(a, "A sheet", 24, Parts.WHITE, 600)); for (int i = 0; i < 3; i++) in.addView(new Parts.Line(a, "Line", .3f * i, v -> {})); Over.sheet(a, in); });
        b[4] = Parts.pill(a, "Alert", Accent.main(), () -> Over.alert(a, null, "Move to Trash?", "It stays there for 30 days.", List.of(new Over.Answer("Keep", false, null), new Over.Answer("Move", true, () -> {}))));
        for (View v : b) page.addView(v, gap(a, 10));
    }

    private static LinearLayout.LayoutParams gap(Activity a, int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = Parts.dp(a, top); return p; }
    private static LinearLayout.LayoutParams small(Activity a) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.topMargin = Parts.dp(a, 12); p.gravity = android.view.Gravity.CENTER_HORIZONTAL; return p; }
}
