package dev.dariondong.sstvpoem.core

/**
 * JNI bridge to the Rust core (`libsstvpoem_core.so`).
 *
 * All native functions are declared `@JvmStatic`, so the Rust side sees the
 * standard static JNI signatures `(JNIEnv, JClass, ...)`. Symbols are
 * `Java_dev_dariondong_sstvpoem_core_SstvNative_<method>`.
 *
 * Every function is internally synchronized on the native side; callers may use
 * them from background threads. Handle lifecycle:
 *  - receiver: [createReceiver] -> [setMode] / [feed] / [status] / [image] -> [destroyReceiver]
 *  - encoder:  [createEncoder] -> [encoderInfo] / [encoderRead] -> [destroyEncoder]
 *
 * A failed library load is captured (rather than thrown during class init), so
 * the app can show a normal error instead of crashing; native calls then throw
 * [UnsatisfiedLinkError], which the controllers convert into error state.
 */
object SstvNative {

    private val loadFailure: Throwable? = try {
        System.loadLibrary("sstvpoem_core")
        null
    } catch (t: Throwable) {
        t
    }

    /** True when `libsstvpoem_core.so` loaded for this ABI. */
    val available: Boolean get() = loadFailure == null

    /** Human-readable load failure for diagnostics, or null when loaded. */
    val loadError: String?
        get() = loadFailure?.let { "${it.javaClass.simpleName}: ${it.message ?: "loadLibrary failed"}" }

    // ------------------------------------------------------------------ Receiver

    /** Creates a streaming receiver for mono i16 PCM at [sampleRate]. 0 on failure. */
    @JvmStatic
    external fun createReceiver(sampleRate: Int, modeId: Int): Long

    @JvmStatic
    external fun destroyReceiver(handle: Long)

    /** Restarts decode in [modeId] (0 = Auto/VIS), drops queued audio and clears the image. */
    @JvmStatic
    external fun setMode(handle: Long, modeId: Int)

    /** Feeds [count] mono i16 samples from [samples]; ~20 ms chunks. */
    @JvmStatic
    external fun feed(handle: Long, samples: ShortArray, count: Int)

    /** Receiver status JSON (never null). See docs/ARCHITECTURE.md for fields. */
    @JvmStatic
    external fun status(handle: Long): String

    /**
     * End-of-stream hook. For SSDV (mode 21) it flushes the soundmodem and
     * finalises the current image as a partial result when no EOI packet
     * arrived; analog SSTV ignores it.
     */
    @JvmStatic
    external fun finish(handle: Long)

    /**
     * Copies the current image into [out] (ARGB, row-major, width*height).
     * Returns the imageSeq, -1 when no image exists, -2 when [out] is too small.
     */
    @JvmStatic
    external fun image(handle: Long, out: IntArray): Long

    // ------------------------------------------------------------------- Encoder

    /**
     * Creates an encoder for [argb] (width*height, row-major, alpha ignored).
     * Width/height must match the mode's dimensions. 0 on failure.
     */
    @JvmStatic
    external fun createEncoder(modeId: Int, width: Int, height: Int, argb: IntArray, sampleRate: Int): Long

    /** Encoder metadata JSON: modeId, width, height, totalSamples, durationMs. */
    @JvmStatic
    external fun encoderInfo(handle: Long): String

    /**
     * Reads up to [maxSamples] mono i16 samples into [out].
     * Returns samples written, 0 when done, negative on error.
     */
    @JvmStatic
    external fun encoderRead(handle: Long, out: ShortArray, maxSamples: Int): Int

    @JvmStatic
    external fun destroyEncoder(handle: Long)

    // ------------------------------------------------------------ SSDV encoder

    /**
     * Encode a baseline JPEG into standard 256-byte SSDV packets (normal mode,
     * with Reed-Solomon parity). Returns the packet stream, or null on failure.
     * [callsign] is truncated to six characters and sanitized by the C encoder.
     */
    @JvmStatic
    external fun encodeSsdvJpeg(
        jpeg: ByteArray,
        callsign: String,
        imageId: Int,
        quality: Int,
    ): ByteArray?

    /** Decode a standard 256-byte SSDV packet stream into its JPEG, or null. */
    @JvmStatic
    external fun decodeSsdvPackets(packets: ByteArray): ByteArray?
}
