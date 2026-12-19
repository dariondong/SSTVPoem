package dev.dariondong.sstvpoem.core

/**
 * One SSTV mode. [id] matches the Rust core's mode ids and `sstv::Mode::ALL`
 * order (1..=20); id 0 is the Auto/VIS pseudo-mode. [visCode] is the 7-bit VIS
 * code (0 for Auto). Names are the ham-standard display names used by both the
 * catalog and the native `status` JSON ("Martin M1", "Scottie S1", ...).
 * [seconds] is the real encoder airtime at 48 kHz including the VIS/leader
 * header (e.g. Robot 36: 38 s, not just the 36 s image), so TX progress and
 * WAV estimates agree with the audio; exact values also come from encoderInfo.
 */
data class SstvMode(
    val id: Int,
    val name: String,
    val visCode: Int,
    val width: Int,
    val height: Int,
    val seconds: Int,
    val family: String,
    val blurb: String,
    val featured: Boolean,
)

/**
 * The UI's source of truth for SSTV modes.
 *
 * Id 0 ("Auto") is exposed through [auto]; [all] contains the 20 real modes in
 * catalog order. [featured] is the short list of modes worth surfacing first.
 */
object ModeCatalog {

    val auto: SstvMode = SstvMode(
        id = 0,
        name = "Auto",
        visCode = 0,
        width = 0,
        height = 0,
        seconds = 0,
        family = "auto",
        blurb = "守听后自动识别 VIS 校准头，不需要预先知道对方使用的模式。",
        featured = false,
    )

    /**
     * Receive-only digital mode: ASRTU-1 (AO-123) 9k6 BPSK / CCSDS + SSDV.
     * It is not part of `sstv` and is never encodable; the receive mode sheet
     * lists it in the DIGITAL section, the encode mode sheet does not.
     */
    val ssdv: SstvMode = SstvMode(
        id = 21,
        name = "SSDV",
        visCode = 0,
        width = 320,
        height = 240,
        seconds = 0,
        family = "Digital",
        blurb = "阿斯图友谊号数字图像：9k6 BPSK / CCSDS，48 kHz 音频、12 kHz IF；仅接收。",
        featured = false,
    )

    val all: List<SstvMode> = listOf(
        SstvMode(
            id = 1, name = "Scottie S1", visCode = 60, width = 320, height = 256,
            seconds = 111, family = "Scottie",
            blurb = "Scottie 家族的基准模式，111 秒，短波上最常见。",
            featured = true,
        ),
        SstvMode(
            id = 2, name = "Scottie S2", visCode = 56, width = 320, height = 256,
            seconds = 73, family = "Scottie",
            blurb = "Scottie S1 的加速版，73 秒，弱信号下仍可辨。",
            featured = true,
        ),
        SstvMode(
            id = 3, name = "Scottie DX", visCode = 76, width = 320, height = 256,
            seconds = 271, family = "Scottie",
            blurb = "慢速远距离模式，271 秒，用时间换信噪比。",
            featured = false,
        ),
        SstvMode(
            id = 4, name = "Martin M1", visCode = 44, width = 320, height = 256,
            seconds = 116, family = "Martin",
            blurb = "Martin 家族的标准模式，116 秒，色彩利落。",
            featured = true,
        ),
        SstvMode(
            id = 5, name = "Martin M2", visCode = 40, width = 320, height = 256,
            seconds = 60, family = "Martin",
            blurb = "Martin M1 的快速版，60 秒，适合节奏紧凑的联络。",
            featured = true,
        ),
        SstvMode(
            id = 6, name = "Robot 36", visCode = 8, width = 320, height = 240,
            seconds = 38, family = "Robot",
            blurb = "约 38 秒的快速彩色模式，抗衰落；ISS 与 VHF 上常见。",
            featured = true,
        ),
        SstvMode(
            id = 7, name = "Robot 72", visCode = 12, width = 320, height = 240,
            seconds = 74, family = "Robot",
            blurb = "Robot 36 的慢速版本，约 74 秒，细节更稳。",
            featured = true,
        ),
        SstvMode(
            id = 8, name = "Wrasse SC2-180", visCode = 55, width = 320, height = 256,
            seconds = 184, family = "Wrasse",
            blurb = "Wrasse 的 SC2-180 模式，184 秒，慢扫描彩色。",
            featured = false,
        ),
        SstvMode(
            id = 9, name = "Pasokon P3", visCode = 113, width = 640, height = 496,
            seconds = 205, family = "Pasokon",
            blurb = "高分辨率 Pasokon P3，640×496，205 秒。",
            featured = false,
        ),
        SstvMode(
            id = 10, name = "Pasokon P5", visCode = 114, width = 640, height = 496,
            seconds = 306, family = "Pasokon",
            blurb = "高分辨率 Pasokon P5，640×496，306 秒。",
            featured = false,
        ),
        SstvMode(
            id = 11, name = "Pasokon P7", visCode = 115, width = 640, height = 496,
            seconds = 408, family = "Pasokon",
            blurb = "最慢的高分辨率 Pasokon P7，640×496，408 秒。",
            featured = false,
        ),
        SstvMode(
            id = 12, name = "PD-50", visCode = 93, width = 320, height = 256,
            seconds = 51, family = "PD",
            blurb = "PD 家族最快的模式，51 秒，320×256。",
            featured = true,
        ),
        SstvMode(
            id = 13, name = "PD-90", visCode = 99, width = 320, height = 256,
            seconds = 92, family = "PD",
            blurb = "PD-90，92 秒，速度与细节的折中。",
            featured = true,
        ),
        SstvMode(
            id = 14, name = "PD-120", visCode = 95, width = 640, height = 496,
            seconds = 128, family = "PD",
            blurb = "高分辨率 PD-120，640×496，128 秒。",
            featured = true,
        ),
        SstvMode(
            id = 15, name = "PD-160", visCode = 98, width = 512, height = 400,
            seconds = 163, family = "PD",
            blurb = "PD-160，512×400，163 秒。",
            featured = true,
        ),
        SstvMode(
            id = 16, name = "PD-180", visCode = 96, width = 640, height = 496,
            seconds = 189, family = "PD",
            blurb = "高分辨率 PD-180，640×496，189 秒。",
            featured = true,
        ),
        SstvMode(
            id = 17, name = "PD-240", visCode = 97, width = 640, height = 496,
            seconds = 250, family = "PD",
            blurb = "高分辨率 PD-240，640×496，250 秒。",
            featured = true,
        ),
        SstvMode(
            id = 18, name = "PD-290", visCode = 94, width = 800, height = 616,
            seconds = 290, family = "PD",
            blurb = "最高分辨率的 PD-290，800×616，290 秒。",
            featured = false,
        ),
        SstvMode(
            id = 19, name = "Martin M3", visCode = 36, width = 320, height = 128,
            seconds = 59, family = "Martin",
            blurb = "Martin M1 的半高版本，320×128，57 秒图像；扩展模式。",
            featured = true,
        ),
        SstvMode(
            id = 20, name = "Martin M4", visCode = 32, width = 320, height = 128,
            seconds = 31, family = "Martin",
            blurb = "Martin M2 的半高版本，320×128，29 秒图像；扩展模式。",
            featured = true,
        ),
    )

    private val byIdMap: Map<Int, SstvMode> = (listOf(auto) + all + listOf(ssdv)).associateBy { it.id }

    /** Commonly used modes offered first in the mode sheets. */
    val featured: List<SstvMode> = all.filter { it.featured }

    /** All receivers, including Auto and the receive-only SSDV mode. */
    val every: List<SstvMode> = listOf(auto) + all + listOf(ssdv)

    /** Returns the mode for [id] (0 = Auto), or null if the id is unknown. */
    fun byId(id: Int): SstvMode? = byIdMap[id]

    /**
     * Display name for [id]: "Auto" for 0, the catalog name for 1..21, and a
     * neutral "Mode N" fallback for anything else. Never throws.
     */
    fun name(id: Int): String = byIdMap[id]?.name ?: "Mode $id"

    /** True when [id] is one of the 20 encodable analog modes (Auto/SSDV cannot be encoded). */
    fun isEncodable(id: Int): Boolean = id in 1..20

    /** True for the receive-only digital SSDV mode. */
    fun isDigital(id: Int): Boolean = id == ssdv.id

    /** Catalog duration in milliseconds, or 0 for Auto/unknown. */
    fun durationMs(id: Int): Long = (byIdMap[id]?.seconds ?: 0).toLong() * 1000L
}
