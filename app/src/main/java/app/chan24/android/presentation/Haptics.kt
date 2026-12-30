package app.chan24.android.presentation

import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import app.chan24.android.data.SecurePrefs

/** Android-native tactile feedback for key actions. Off switch: settings "Тактильный отклик" (default on). */
object Haptics {
    const val KEY = "hapticFeedback"

    private fun enabled(context: Context): Boolean =
        SecurePrefs.open(context, "app-settings").getBoolean(KEY, true)

    /** Light tick: selections, toggles, long-press menus. */
    fun tick(view: View) {
        if (!enabled(view.context)) return
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** Success: post sent, bookmark added, refresh triggered. */
    fun confirm(view: View) {
        if (!enabled(view.context)) return
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK
        )
    }
}
