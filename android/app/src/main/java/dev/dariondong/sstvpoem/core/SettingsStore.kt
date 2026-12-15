package dev.dariondong.sstvpoem.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App preferences backed by the `settings` SharedPreferences file.
 *
 * [init] is called from the Application; every setter is safe to call from any
 * thread and persists immediately with `apply()`. Device ids that are no longer
 * present are reset to 0 (system default) on load.
 */
object SettingsStore {

    private const val PREFS_NAME = "settings"
    private const val KEY_RX_INPUT = "rxInputDeviceId"
    private const val KEY_TX_OUTPUT = "txOutputDeviceId"
    private const val KEY_PREFER_UNPROCESSED = "preferUnprocessed"
    private const val KEY_AUTO_SAVE = "autoSave"
    private const val KEY_AUTO_RECORD = "autoRecord"
    private const val KEY_KEEP_SCREEN_ON = "keepScreenOn"
    private const val KEY_HAPTICS = "haptics"

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var initialized: Boolean = false

    fun init(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            if (initialized) return
            val p = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = p
            val stored = AppSettings(
                rxInputDeviceId = p.getInt(KEY_RX_INPUT, 0),
                txOutputDeviceId = p.getInt(KEY_TX_OUTPUT, 0),
                preferUnprocessed = p.getBoolean(KEY_PREFER_UNPROCESSED, true),
                autoSave = p.getBoolean(KEY_AUTO_SAVE, false),
                autoRecord = p.getBoolean(KEY_AUTO_RECORD, true),
                keepScreenOn = p.getBoolean(KEY_KEEP_SCREEN_ON, true),
                haptics = p.getBoolean(KEY_HAPTICS, true),
            )
            // Device ids can go stale after a reboot or unplugging. Fall back to
            // the system default rather than failing later in the audio path.
            val sanitized = stored.copy(
                rxInputDeviceId = sanitizeRxId(app, stored.rxInputDeviceId),
                txOutputDeviceId = sanitizeTxId(app, stored.txOutputDeviceId),
            )
            if (sanitized != stored) {
                p.edit()
                    .putInt(KEY_RX_INPUT, sanitized.rxInputDeviceId)
                    .putInt(KEY_TX_OUTPUT, sanitized.txOutputDeviceId)
                    .apply()
            }
            _settings.value = sanitized
            initialized = true
        }
    }

    fun setRxInputDevice(context: Context, id: Int) {
        val safe = sanitizeRxId(context.applicationContext, id)
        update(context) { it.copy(rxInputDeviceId = safe) }
    }

    fun setTxOutputDevice(context: Context, id: Int) {
        val safe = sanitizeTxId(context.applicationContext, id)
        update(context) { it.copy(txOutputDeviceId = safe) }
    }

    fun setPreferUnprocessed(context: Context, enabled: Boolean) {
        update(context) { it.copy(preferUnprocessed = enabled) }
    }

    fun setAutoSave(context: Context, enabled: Boolean) {
        update(context) { it.copy(autoSave = enabled) }
    }

    fun setAutoRecord(context: Context, enabled: Boolean) {
        update(context) { it.copy(autoRecord = enabled) }
    }

    fun setKeepScreenOn(context: Context, enabled: Boolean) {
        update(context) { it.copy(keepScreenOn = enabled) }
    }

    fun setHaptics(context: Context, enabled: Boolean) {
        update(context) { it.copy(haptics = enabled) }
    }

    private fun update(context: Context, transform: (AppSettings) -> AppSettings) {
        val p = prefs ?: context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .also { prefs = it }
        val next = transform(_settings.value)
        if (next == _settings.value) return
        p.edit()
            .putInt(KEY_RX_INPUT, next.rxInputDeviceId)
            .putInt(KEY_TX_OUTPUT, next.txOutputDeviceId)
            .putBoolean(KEY_PREFER_UNPROCESSED, next.preferUnprocessed)
            .putBoolean(KEY_AUTO_SAVE, next.autoSave)
            .putBoolean(KEY_AUTO_RECORD, next.autoRecord)
            .putBoolean(KEY_KEEP_SCREEN_ON, next.keepScreenOn)
            .putBoolean(KEY_HAPTICS, next.haptics)
            .apply()
        _settings.value = next
    }

    private fun sanitizeRxId(context: Context, id: Int): Int {
        if (id == 0) return 0
        return try {
            if (AudioDevices.inputs(context).any { it.id == id }) id else 0
        } catch (t: Throwable) {
            0
        }
    }

    private fun sanitizeTxId(context: Context, id: Int): Int {
        if (id == 0) return 0
        return try {
            if (AudioDevices.outputs(context).any { it.id == id }) id else 0
        } catch (t: Throwable) {
            0
        }
    }
}
