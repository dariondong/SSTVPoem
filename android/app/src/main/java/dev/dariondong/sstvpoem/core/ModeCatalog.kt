package dev.dariondong.sstvpoem.core

/**
 * One SSTV mode. [id] matches the Rust core's mode ids and `sstv::Mode::ALL`
 * order (1..=18); id 0 is the Auto/VIS pseudo-mode. [visCode] is the 7-bit VIS
 * code (0 for Auto). Names are the ham-standard display names used by both the
 * catalog and the native `status` JSON ("Martin M1", "Scottie S1", ...).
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
 * Id 0 ("Auto") is exposed through [auto]; [all] contains the 18 real modes in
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

    val all: List<SstvMode> = listOf(
        SstvMode(
            id = 1, name = "Scottie S1", visCode = 60, width = 320, height = 256,
            seconds = 110, family = "Scottie",
            blurb = "Scottie 家族的基准模式，110 秒，短波上最常见。",
            featured = true,
        ),
        SstvMode(
            id = 2, name = "Scottie S2", visCode = 56, width = 320, height = 256,
            seconds = 71, family = "Scottie",
            blurb = "Scottie S1 的加速版，71 秒，弱信号下仍可辨。",
            featured = true,
        ),
        SstvMode(
            id = 3, name = "Scottie DX", visCode = 76, width = 320, height = 256,
            seconds = 269, family = "Scottie",
            blurb = "慢速远距离模式，269 秒，用时间换信噪比。",
            featured = false,
        ),
        SstvMode(
            id = 4, name = "Martin M1", visCode = 44, width = 320, height = 256,
            seconds = 114, family = "Martin",
            blurb = "Martin 家族的标准模式，114 秒，色彩利落。",
            featured = true,
        ),
        SstvMode(
            id = 5, name = "Martin M2", visCode = 40, width = 320, height = 256,
            seconds = 58, family = "Martin",
            blurb = "Martin M1 的快速版，58 秒，适合节奏紧凑的联络。",
            featured = true,
        ),
        SstvMode(
            id = 6, name = "Robot 36", visCode = 8, width = 320, height = 240,
            seconds = 36, family = "Robot",
            blurb = "36 秒的彩色模式，每个色差行后紧跟亮度行，抗衰落。",
            featured = true,
        ),
        SstvMode(
            id = 7, name = "Robot 72", visCode = 12, width = 320, height = 240,
            seconds = 72, family = "Robot",
            blurb = "Robot 36 的慢速版本，72 秒，细节更稳。",
            featured = true,
        ),
        SstvMode(
            id = 8, name = "Wrasse SC2-180", visCode = 55, width = 320, height = 256,
            seconds = 182, family = "Wrasse",
            blurb = "Wrasse 的 SC2-180 模式，182 秒，慢扫描彩色。",
            featured = false,
        ),
        SstvMode(
            id = 9, name = "Pasokon P3", visCode = 113, width = 640, height = 496,
            seconds = 203, family = "Pasokon",
            blurb = "高分辨率 Pasokon P3，640×496，203 秒。",
            featured = false,
        ),
        SstvMode(
            id = 10, name = "Pasokon P5", visCode = 114, width = 640, height = 496,
            seconds = 305, family = "Pasokon",
            blurb = "高分辨率 Pasokon P5，640×496，305 秒。",
            featured = false,
        ),
        SstvMode(
            id = 11, name = "Pasokon P7", visCode = 115, width = 640, height = 496,
            seconds = 406, family = "Pasokon",
            blurb = "最慢的高分辨率 Pasokon P7，640×496，406 秒。",
            featured = false,
        ),
        SstvMode(
            id = 12, name = "PD-50", visCode = 93, width = 320, height = 256,
            seconds = 50, family = "PD",
            blurb = "PD 家族最快的模式，50 秒，320×256。",
            featured = true,
        ),
        SstvMode(
            id = 13, name = "PD-90", visCode = 99, width = 320, height = 256,
            seconds = 90, family = "PD",
            blurb = "PD-90，90 秒，速度与细节的折中。",
            featured = true,
        ),
        SstvMode(
            id = 14, name = "PD-120", visCode = 95, width = 640, height = 496,
            seconds = 126, family = "PD",
            blurb = "高分辨率 PD-120，640×496，126 秒。",
            featured = true,
        ),
        SstvMode(
            id = 15, name = "PD-160", visCode = 98, width = 512, height = 400,
            seconds = 161, family = "PD",
            blurb = "PD-160，512×400，161 秒。",
            featured = true,
        ),
        SstvMode(
            id = 16, name = "PD-180", visCode = 96, width = 640, height = 496,
            seconds = 187, family = "PD",
            blurb = "高分辨率 PD-180，640×496，187 秒。",
            featured = true,
        ),
        SstvMode(
            id = 17, name = "PD-240", visCode = 97, width = 640, height = 496,
            seconds = 248, family = "PD",
            blurb = "高分辨率 PD-240，640×496，248 秒。",
            featured = true,
        ),
        SstvMode(
            id = 18, name = "PD-290", visCode = 94, width = 800, height = 616,
            seconds = 289, family = "PD",
            blurb = "最高分辨率的 PD-290，800×616，289 秒。",
            featured = false,
        ),
    )

    private val byIdMap: Map<Int, SstvMode> = (listOf(auto) + all).associateBy { it.id }

    /** Commonly used modes offered first in the mode sheets. */
    val featured: List<SstvMode> = all.filter { it.featured }

    /** All modes including Auto. */
    val every: List<SstvMode> = listOf(auto) + all

    /** Returns the mode for [id] (0 = Auto), or null if the id is unknown. */
    fun byId(id: Int): SstvMode? = byIdMap[id]

    /**
     * Display name for [id]: "Auto" for 0, the catalog name for 1..18, and a
     * neutral "Mode N" fallback for anything else. Never throws.
     */
    fun name(id: Int): String = byIdMap[id]?.name ?: "Mode $id"

    /** True when [id] is one of the 18 encodable modes (Auto cannot be encoded). */
    fun isEncodable(id: Int): Boolean = id in 1..18

    /** Catalog duration in milliseconds, or 0 for Auto/unknown. */
    fun durationMs(id: Int): Long = (byIdMap[id]?.seconds ?: 0).toLong() * 1000L
}
