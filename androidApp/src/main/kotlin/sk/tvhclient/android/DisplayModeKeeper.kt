package sk.tvhclient.android

import android.app.Activity
import android.content.Context
import android.os.Build

/**
 * Keep the player's display mode in the menu (TV only, opt-in: "Keep this rate in the menus").
 *
 * Without it, every exit from the player returns the display to the system's mode (often 60 Hz)
 * and the next channel switches it back (50 Hz): two HDMI resyncs (a black screen each) per
 * channel watched. With it, the menu window asks for the mode the player chose last, so after the
 * first switch the display stays in that mode, like in Kodi (a single window).
 *
 * The player opens and closes without a transition animation then: Android ignores a window's
 * display mode wish while the window animates (RefreshRatePolicy.getPreferredModeId), so during the
 * animation the display would fall back to the system mode anyway (the M778 finding).
 */
internal object DisplayModeKeeper {
    private const val PREFS = "app_prefs"
    private const val KEY = "display_keep_in_menu"

    /** The display mode the player asked for last (0 = none in this process). */
    @Volatile private var playerModeId = 0

    fun setting(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun set(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }

    /** It applies: switched on, on a TV, with the display rate not left alone. */
    fun enabled(ctx: Context): Boolean =
        isTvUiMode(ctx) && setting(ctx) && DisplayRatePref.get(ctx) != DisplayRatePref.OFF

    /** The player asked the display for the mode [modeId] (AFR or a fixed rate). */
    fun playerMode(modeId: Int) { if (modeId != 0) playerModeId = modeId }

    /** The kept mode if it applies and the display still has it (another TV, another resolution), else 0. */
    private fun keptMode(activity: Activity): Int {
        val want = if (enabled(activity)) playerModeId else 0
        if (want == 0) return 0
        val disp = if (Build.VERSION.SDK_INT >= 30) activity.display
            else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
        return if (disp != null && disp.supportedModes.any { it.modeId == want }) want else 0
    }

    private fun setWindowMode(activity: Activity, modeId: Int) {
        val lp = activity.window.attributes
        if (lp.preferredDisplayModeId != modeId) {
            lp.preferredDisplayModeId = modeId
            activity.window.attributes = lp
        }
    }

    /** The menu window asks for the player's last mode (or for none when the option is off). */
    fun applyToMenu(activity: Activity) {
        runCatching { setWindowMode(activity, keptMode(activity)) }
    }

    /**
     * The player window, when no fixed rate was asked for (automatic mode): it starts in the kept
     * mode until AFR has measured the channel. Without it, the window would ask for nothing at
     * first and the display would go back to the system's mode until AFR switches it again.
     */
    fun applyToPlayer(activity: Activity) {
        runCatching {
            if (activity.window.attributes.preferredDisplayModeId != 0) return
            val kept = keptMode(activity)
            if (kept != 0) setWindowMode(activity, kept)
        }
    }

    /** In the player's onCreate: no animation for opening it (and, from Android 14, for closing it). */
    fun noAnimationOnOpen(activity: Activity) {
        if (!enabled(activity)) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
                activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION") activity.overridePendingTransition(0, 0)
            }
        }
    }

    /** Right after the player's finish(): no closing animation (before Android 14). */
    fun noAnimationOnClose(activity: Activity) {
        if (!enabled(activity) || Build.VERSION.SDK_INT >= 34) return
        runCatching { @Suppress("DEPRECATION") activity.overridePendingTransition(0, 0) }
    }
}
