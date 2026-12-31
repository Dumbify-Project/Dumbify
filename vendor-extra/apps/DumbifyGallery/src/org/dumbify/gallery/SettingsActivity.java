package org.dumbify.gallery;

import static org.dumbify.look.Parts.text;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.dumbify.look.Accent;
import org.dumbify.look.GlassActivity;
import org.dumbify.look.Parts;

import java.io.IOException;
import java.security.GeneralSecurityException;

/** The gallery's own settings: so far, the vault. */
public final class SettingsActivity extends GlassActivity {
    private Boolean made;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, org.dumbify.look.R.anim.page_over, org.dumbify.look.R.anim.page_back);
    }

    @Override protected void onStart() {
        super.onStart();
        if (made == null || made != Vault.made(this)) fill();           // a PIN may have been set meanwhile
    }

    private void fill() {
        made = Vault.made(this);
        page.removeAllViews();
        title(R.string.settings);
        section(R.string.vault);
        LinearLayout a = panel();
        if (!made) row(a, R.drawable.glyph_vault, R.string.pin_set, getString(R.string.pin_set_text), arrow()).setOnClickListener(v -> go(false));
        else {
            row(a, R.drawable.glyph_vault, R.string.vault_open, null, arrow()).setOnClickListener(v -> go(false));
            line(a);
            row(a, R.drawable.glyph_key, R.string.pin_change, null, arrow()).setOnClickListener(v -> go(true));
            line(a);
            flip(a, R.drawable.glyph_eye, R.string.vault_shown, Vault.shown(this), getString(R.string.vault_shown_on), getString(R.string.vault_shown_off), on -> Vault.shown(this, on));
            LinearLayout b = panel();
            row(b, R.drawable.glyph_trash_forever, R.string.vault_erase, getString(R.string.vault_erase_text), arrow()).setOnClickListener(v -> really());
        }
        page.addView(text(this, getString(R.string.vault_text), 14, Parts.SOFT, 450), box(20, 20, 20));
        rise();
    }

    private void go(boolean change) {
        startActivity(new Intent(this, VaultActivity.class).putExtra(VaultActivity.CHANGE, change));
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, org.dumbify.look.R.anim.page_in, org.dumbify.look.R.anim.page_under);
    }

    private void really() {
        TextView t = text(this, getString(R.string.vault_erase_sure), 17, Parts.WHITE, 550);
        t.setGravity(Gravity.CENTER);
        Parts.unfold((ViewGroup) foot.getParent());
        pin(t, MainActivity.beside(this, Parts.pill(this, R.drawable.glyph_close, getString(R.string.cancel), Parts.QUIET, this::closed),
                Parts.pill(this, R.drawable.glyph_trash_forever, getString(R.string.erase), Accent.main(), () -> {
                    try { Vault.erase(this); } catch (GeneralSecurityException | IOException e) { android.util.Log.e("DumbifyGallery", "not erased", e); }
                    closed();
                    fill();
                })));
    }

    private void closed() {
        unpin();
    }
}
