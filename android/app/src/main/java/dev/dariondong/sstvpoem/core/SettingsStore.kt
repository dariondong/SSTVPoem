package dev.dariondong.sstvpoem.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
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
    private const val KEY_ENCODE_MODE = "encodeModeId"
    private const val KEY_ENCODE_USE_FIT = "encodeUseFit"
    private const val KEY_ENCODE_PRESETS = "encodePresets"
    private const val KEY_DECODE_MODE = "decodeModeId"
    private const val MAX_ENCODE_PRESETS = 20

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
                encodeModeId = encodeModeOrDefault(p.getInt(KEY_ENCODE_MODE, 6)),
                encodeUseFit = p.getBoolean(KEY_ENCODE_USE_FIT, true),
                encodePresets = decodePresets(p.getString(KEY_ENCODE_PRESETS, "[]").orEmpty(), app),
                decodeModeId = decodeModeOrDefault(p.getInt(KEY_DECODE_MODE, 0)),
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

    fun setEncodeModeId(context: Context, modeId: Int) {
        update(context) { it.copy(encodeModeId = encodeModeOrDefault(modeId)) }
    }

    /** Mode used by recording/replay/clip/fast decode: 0 = Auto/VIS. */
    fun setDecodeModeId(context: Context, modeId: Int) {
        update(context) { it.copy(decodeModeId = decodeModeOrDefault(modeId)) }
    }

    fun setEncodeUseFit(context: Context, useFit: Boolean) {
        update(context) { it.copy(encodeUseFit = useFit) }
    }

    /** Persists the saved encoder presets (deduplicated by name, max 20). */
    fun setEncodePresets(context: Context, presets: List<EncodePreset>) {
        val app = context.applicationContext
        val cleaned = sanitizePresets(presets, app)
        update(app) { it.copy(encodePresets = cleaned) }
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
            .putInt(KEY_ENCODE_MODE, next.encodeModeId)
            .putBoolean(KEY_ENCODE_USE_FIT, next.encodeUseFit)
            .putString(KEY_ENCODE_PRESETS, encodePresetsJson(next.encodePresets))
            .putInt(KEY_DECODE_MODE, next.decodeModeId)
            .apply()
        _settings.value = next
    }

    private fun encodeModeOrDefault(modeId: Int): Int = if (modeId in 1..18) modeId else 6

    private fun decodeModeOrDefault(modeId: Int): Int = if (modeId in 0..18) modeId else 0

    private fun sanitizePresets(presets: List<EncodePreset>, app: android.content.Context): List<EncodePreset> {
        val out = ArrayList<EncodePreset>()
        val names = HashSet<String>()
        for (preset in presets) {
            val name = preset.name.trim().take(24)
            if (name.isEmpty()) continue
            val key = name.lowercase()
            if (!names.add(key)) continue
            out.add(
                preset.copy(
                    name = name,
                    modeId = encodeModeOrDefault(preset.modeId),
                    outputDeviceId = sanitizeTxId(app, preset.outputDeviceId),
                ),
            )
            if (out.size >= MAX_ENCODE_PRESETS) break
        }
        return out
    }

    private fun decodePresets(raw: String, app: android.content.Context): List<EncodePreset> {
        val out = ArrayList<EncodePreset>()
        runCatching {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                val id = obj.optString("id").ifBlank { "preset_${System.currentTimeMillis()}_$index" }
                val name = obj.optString("name").trim().take(24)
                if (name.isEmpty()) continue
                val mode = encodeModeOrDefault(obj.optInt("modeId", 6))
                val useFit = obj.optBoolean("useFit", true)
                val device = sanitizeTxId(app, obj.optInt("outputDeviceId", 0))
                out.add(EncodePreset(id = id, name = name, modeId = mode, useFit = useFit, outputDeviceId = device))
            }
        }
        return sanitizePresets(out, app)
    }

    private fun encodePresetsJson(presets: List<EncodePreset>): String {
        return runCatching {
            val array = JSONArray()
            for (preset in presets) {
                array.put(
                    JSONObject()
                        .put("id", preset.id)
                        .put("name", preset.name)
                        .put("modeId", preset.modeId)
                        .put("useFit", preset.useFit)
                        .put("outputDeviceId", preset.outputDeviceId),
                )
            }
            array.toString()
        }.getOrDefault("[]")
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
