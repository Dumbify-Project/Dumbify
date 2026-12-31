package org.dumbify.launcher

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * What only Dumbify OS can do for the launcher: flip radios, and keep the owner's glass setting where every app can read it.
 * On another phone there is no such thing, every request says no, and the launcher does it the ordinary way.
 */
object Os {
    private val DOOR = Uri.parse("content://org.dumbify.system.door")
    private val main = Handler(Looper.getMainLooper())

    /** Not on the main thread. */
    fun ask(context: Context, what: String, value: String): Boolean =
        runCatching { context.contentResolver.call(DOOR, what, value, Bundle.EMPTY)?.getBoolean("done") == true }.getOrDefault(false)

    /** Every app's glass follows, a moment after the slider rests. */
    fun glass(context: Context, value: Float) {
        main.removeCallbacksAndMessages(DOOR)
        main.postDelayed({ Thread { ask(context, "glass", value.toString()) }.start() }, DOOR, 200)
    }
}
