package dev.dariondong.sstvpoem.core

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/**
 * Audio input/output device enumeration.
 *
 * The returned lists never include a "system default" entry; the UI prepends
 * that itself (device id 0). Device ids are only valid while the device is
 * connected, so callers must treat an id that is no longer in the list as
 * "use the system default".
 */
object AudioDevices {

    private val BUILTIN_TYPES = setOf(
        AudioDeviceInfo.TYPE_BUILTIN_MIC,
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
    )

    private val INPUT_TYPES = setOf(
        AudioDeviceInfo.TYPE_BUILTIN_MIC,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_AUX_LINE,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
    )

    private val OUTPUT_TYPES = setOf(
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_AUX_LINE,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        AudioDeviceInfo.TYPE_HDMI_EARC,
    )

    /** Recording devices, never including the system default. Empty if unavailable. */
    @SuppressLint("NewApi")
    fun inputs(context: Context): List<AudioDeviceOption> = list(context, input = true)

    /** Playback devices, never including the system default. Empty if unavailable. */
    @SuppressLint("NewApi")
    fun outputs(context: Context): List<AudioDeviceOption> = list(context, input = false)

    @SuppressLint("NewApi")
    private fun list(context: Context, input: Boolean): List<AudioDeviceOption> {
        val manager = audioManager(context) ?: return emptyList()
        val devices: Array<AudioDeviceInfo> = try {
            manager.getDevices(if (input) AudioManager.GET_DEVICES_INPUTS else AudioManager.GET_DEVICES_OUTPUTS)
        } catch (t: Throwable) {
            return emptyList()
        }
        val allowed = if (input) INPUT_TYPES else OUTPUT_TYPES
        val seen = HashSet<Int>()
        val entries = ArrayList<Pair<Boolean, AudioDeviceOption>>()
        for (device in devices) {
            if (device.type !in allowed) continue
            if (!seen.add(device.id)) continue
            val typeLabel = typeLabel(device.type, input)
            val product = runCatching { device.productName?.toString()?.trim() }.getOrNull().orEmpty()
            val name = product.ifEmpty { typeLabel }
            entries.add((device.type in BUILTIN_TYPES) to AudioDeviceOption(device.id, name, typeLabel))
        }
        return entries
            .sortedWith(compareBy<Pair<Boolean, AudioDeviceOption>> { !it.first }.thenBy { it.second.name.lowercase() })
            .map { it.second }
    }

    private fun typeLabel(type: Int, input: Boolean): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "内置麦克风"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "扬声器"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "听筒"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳机"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> if (input) "有线麦克风" else "有线耳机"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "蓝牙"
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        AudioDeviceInfo.TYPE_AUX_LINE -> "线路"
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI"
        else -> if (input) "输入" else "输出"
    }

    private fun audioManager(context: Context): AudioManager? =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /**
     * Resolves a preferred input id from settings. Returns null when the id is 0
     * or no longer available, in which case capture uses the system default.
     */
    @SuppressLint("NewApi")
    internal fun inputDevice(context: Context, id: Int): AudioDeviceInfo? {
        if (id == 0) return null
        val manager = audioManager(context) ?: return null
        return try {
            manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.id == id && it.type in INPUT_TYPES }
        } catch (t: Throwable) {
            null
        }
    }

    /** Resolves a preferred output id; null means system default. */
    @SuppressLint("NewApi")
    internal fun outputDevice(context: Context, id: Int): AudioDeviceInfo? {
        if (id == 0) return null
        val manager = audioManager(context) ?: return null
        return try {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.id == id && it.type in OUTPUT_TYPES }
        } catch (t: Throwable) {
            null
        }
    }
}
