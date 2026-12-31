package org.dumbify.camera;

/** The camera while the phone is locked. Shows no more than what was taken since it was opened. */
public final class LockedActivity extends MainActivity {
    @Override protected boolean locked() { return true; }
}
