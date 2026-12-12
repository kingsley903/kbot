package com.kbot.app.data

import android.content.Context

/**
 * Non-secret automation switches shared between the UI and the
 * NotificationListenerService (separate calls, same process prefs file).
 * Provider credentials stay in ProviderConfigStore, never here.
 */
class AutomationState(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kbot_automation", Context.MODE_PRIVATE)

    var paused: Boolean
        get() = prefs.getBoolean(KEY_PAUSED, false)
        set(value) = prefs.edit().putBoolean(KEY_PAUSED, value).apply()

    /** Automatic sending stays OFF until the owner explicitly enables it in Settings. */
    var autoReplyEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_REPLY, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_REPLY, value).apply()

    private companion object {
        const val KEY_PAUSED = "paused"
        const val KEY_AUTO_REPLY = "auto_reply_enabled"
    }
}
