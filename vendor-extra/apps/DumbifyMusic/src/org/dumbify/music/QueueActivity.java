package org.dumbify.music;

import static org.dumbify.look.Parts.text;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.dumbify.look.Parts;

import java.util.ArrayList;
import java.util.List;

/** What comes next, to put in another order. */
public final class QueueActivity extends Page {
    private final Rows rows = new Rows(this);
    private Sorter sorter;
    private TextView under;
    private boolean placed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title(R.string.queue, Parts.button(this, R.drawable.glyph_chevron_down, getString(R.string.close), this::finish));
        under = text(this, "", 15.5f, Parts.SOFT, 500);
        page.addView(under, box(8, 0, 8));
        page.addView(new View(this), new ViewGroup.LayoutParams(1, org.dumbify.look.Parts.dp(this, 10)));
        list(rows);
        ViewGroup all = (ViewGroup) whole;
        ViewGroup.LayoutParams l = list.getLayoutParams();
        all.removeView(list);
        sorter = rows.sorter = new Sorter(this, list, this::move);
        all.addView(sorter, 0, l);
        if (state == null) rise();
    }

    @Override public void finish() {
        super.finish();
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
    }

    private int move(int from, int to) {
        if (!(rows.rows.get(from) instanceof Rows.Track t)) return 0;
        rows.rows.add(to, rows.rows.remove(from));
        rows.notifyDataSetChanged();
        Player.move(this, t.item(), to);
        return 0;
    }

    @Override void fill() {}

    @Override void heard() {
        if (sorter.busy()) return;
        Player.State s = Player.state();
        List<Rows.Row> now = new ArrayList<>();
        for (Queue.Item<Song> i : s.queue()) now.add(new Rows.Track(i.what(), List.of(), 0, 0, i.n(), 0, 0));
        rows.set(now);
        rows.heard(list);
        String words = s.queue().isEmpty() ? getString(R.string.empty_queue) : size(s.queue().stream().map(Queue.Item::what).toList());
        if (under.length() == 0) under.setText(words); else Parts.say(under, words);
        if (!placed && s.index() > 3) list.setSelectionFromTop(s.index() + list.getHeaderViewsCount(), Parts.dp(this, 150));        // opens where the music is
        placed |= s.index() >= 0;
    }
}
