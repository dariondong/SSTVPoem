package dev.dariondong.sstvpoem.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Metadata for one saved, re-openable edit document. */
data class EditProjectMeta(
    val id: String,
    val name: String,
    val createdAtEpochMs: Long,
    val sourceLabel: String,
    val width: Int,
    val height: Int,
    val layerCount: Int,
)

/** A saved edit: the untouched base image plus the editable annotation layers. */
data class EditProject(
    val meta: EditProjectMeta,
    val base: Bitmap,
    val layers: List<EditLayer>,
)

/**
 * Persistent encoder edit documents. The base image is stored as PNG and the
 * layers as JSON, so "之前编辑" can be reopened later with text and shapes still
 * editable instead of only keeping a flattened bitmap. Documents live in the
 * app's private files directory and are pruned to the newest [MAX_PROJECTS].
 */
object EditProjectStore {
    private const val ROOT = "edit_projects"
    private const val MAX_PROJECTS = 12
    private const val META_FILE = "meta.json"
    private const val LAYERS_FILE = "layers.json"
    private const val BASE_FILE = "base.png"

    fun list(context: Context): List<EditProjectMeta> {
        val root = rootDir(context)
        val metas = root.listFiles { file -> file.isDirectory }
            ?.mapNotNull { runCatching { readMeta(File(it, META_FILE)) }.getOrNull() }
            ?: emptyList()
        return metas.sortedByDescending { it.createdAtEpochMs }
    }

    fun load(context: Context, id: String): EditProject? {
        val dir = File(rootDir(context), id)
        if (!dir.isDirectory) return null
        val meta = runCatching { readMeta(File(dir, META_FILE)) }.getOrNull() ?: return null
        val base = runCatching { BitmapFactory.decodeFile(File(dir, BASE_FILE).absolutePath) }.getOrNull() ?: return null
        val layers = runCatching { decodeLayers(File(dir, LAYERS_FILE).readText()) }.getOrDefault(emptyList())
        return EditProject(meta = meta, base = base, layers = layers)
    }

    /**
     * Saves the base and layers. Passing an existing [id] updates that document
     * (keeping its name); otherwise a new `编辑 N` document is created. Returns
     * the metadata that was written.
     */
    fun save(
        context: Context,
        base: Bitmap,
        layers: List<EditLayer>,
        sourceLabel: String,
        id: String? = null,
    ): EditProjectMeta? {
        return runCatching {
            val root = rootDir(context)
            if (!root.exists()) root.mkdirs()
            val existing = id?.let { runCatching { readMeta(File(File(root, it), META_FILE)) }.getOrNull() }
            val now = System.currentTimeMillis()
            val projectId = id?.takeIf { it.isNotBlank() } ?: "edit_$now"
            val dir = File(root, projectId)
            if (!dir.exists()) dir.mkdirs()
            val name = existing?.name ?: nextName(root)
            val meta = EditProjectMeta(
                id = projectId,
                name = name,
                createdAtEpochMs = now,
                sourceLabel = sourceLabel.take(40),
                width = base.width,
                height = base.height,
                layerCount = layers.size,
            )
            val baseFile = File(dir, BASE_FILE)
            baseFile.outputStream().use { out -> base.compress(Bitmap.CompressFormat.PNG, 100, out) }
            File(dir, LAYERS_FILE).writeText(encodeLayers(layers))
            File(dir, META_FILE).writeText(
                JSONObject()
                    .put("id", meta.id)
                    .put("name", meta.name)
                    .put("createdAt", meta.createdAtEpochMs)
                    .put("sourceLabel", meta.sourceLabel)
                    .put("width", meta.width)
                    .put("height", meta.height)
                    .put("layerCount", meta.layerCount)
                    .toString(),
            )
            prune(root)
            meta
        }.getOrNull()
    }

    fun delete(context: Context, id: String) {
        if (id.isBlank()) return
        runCatching { File(rootDir(context), id).deleteRecursively() }
    }

    private fun rootDir(context: Context): File = File(context.applicationContext.filesDir, ROOT)

    private fun prune(root: File) {
        val dirs = root.listFiles { file -> file.isDirectory } ?: return
        val sorted = dirs.sortedByDescending { dir ->
            runCatching { readMeta(File(dir, META_FILE)).createdAtEpochMs }.getOrDefault(0L)
        }
        sorted.drop(MAX_PROJECTS).forEach { runCatching { it.deleteRecursively() } }
    }

    private fun nextName(root: File): String {
        val names = (root.listFiles { file -> file.isDirectory } ?: emptyArray())
            .mapNotNull { runCatching { readMeta(File(it, META_FILE)).name }.getOrNull() }
            .toSet()
        var index = 1
        while ("编辑 $index" in names) index++
        return "编辑 $index"
    }

    private fun readMeta(file: File): EditProjectMeta {
        val obj = JSONObject(file.readText())
        return EditProjectMeta(
            id = obj.getString("id"),
            name = obj.optString("name").ifBlank { "编辑" },
            createdAtEpochMs = obj.optLong("createdAt", 0L),
            sourceLabel = obj.optString("sourceLabel"),
            width = obj.optInt("width", 0),
            height = obj.optInt("height", 0),
            layerCount = obj.optInt("layerCount", 0),
        )
    }

    private fun encodeLayers(layers: List<EditLayer>): String {
        val array = JSONArray()
        for (layer in layers) {
            val obj = JSONObject()
                .put("id", layer.id)
                .put("name", layer.name)
                .put("color", layer.color.name)
            when (layer) {
                is TextLayer -> obj
                    .put("type", "text")
                    .put("text", layer.text)
                    .put("size", layer.size.toDouble())
                    .put("x", layer.x.toDouble())
                    .put("y", layer.y.toDouble())
                    .put("plate", layer.plate)
                    .put("rotation", layer.rotation.toDouble())
                is ArrowLayer -> obj
                    .put("type", "arrow")
                    .put("stroke", layer.stroke.toDouble())
                    .put("x1", layer.x1.toDouble()).put("y1", layer.y1.toDouble())
                    .put("x2", layer.x2.toDouble()).put("y2", layer.y2.toDouble())
                is RectLayer -> obj
                    .put("type", "rect")
                    .put("stroke", layer.stroke.toDouble())
                    .put("x1", layer.x1.toDouble()).put("y1", layer.y1.toDouble())
                    .put("x2", layer.x2.toDouble()).put("y2", layer.y2.toDouble())
                is StrokeLayer -> {
                    val points = JSONArray()
                    for (point in layer.points) {
                        points.put(JSONArray().put(point.x.toDouble()).put(point.y.toDouble()))
                    }
                    obj.put("type", "stroke")
                        .put("stroke", layer.stroke.toDouble())
                        .put("points", points)
                }
            }
            array.put(obj)
        }
        return array.toString()
    }

    private fun decodeLayers(raw: String): List<EditLayer> {
        val array = JSONArray(raw)
        val out = ArrayList<EditLayer>()
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val id = obj.optLong("id", System.currentTimeMillis() + index)
            val name = obj.optString("name").ifBlank { "图层" }
            val color = CaptionColor.entries.firstOrNull { it.name == obj.optString("color") } ?: CaptionColor.INK
            val type = obj.optString("type")
            val layer: EditLayer? = when (type) {
                "text" -> TextLayer(
                    id = id,
                    name = name,
                    text = obj.optString("text"),
                    color = color,
                    size = obj.optDouble("size", 0.085).toFloat().coerceIn(0.03f, 0.30f),
                    x = obj.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                    y = obj.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
                    plate = obj.optBoolean("plate", true),
                    rotation = obj.optDouble("rotation", 0.0).toFloat(),
                )
                "arrow" -> ArrowLayer(
                    id, name, color,
                    obj.optDouble("stroke", 0.012).toFloat().coerceIn(0.004f, 0.04f),
                    obj.optDouble("x1", 0.2).toFloat().coerceIn(0f, 1f),
                    obj.optDouble("y1", 0.2).toFloat().coerceIn(0f, 1f),
                    obj.optDouble("x2", 0.8).toFloat().coerceIn(0f, 1f),
                    obj.optDouble("y2", 0.2).toFloat().coerceIn(0f, 1f),
                )
                "rect" -> RectLayer(
                    id, name, color,
                    obj.optDouble("stroke", 0.012).toFloat().coerceIn(0.004f, 0.04f),
                    obj.optDouble("x1", 0.2).toFloat().coerceIn(0f, 1f),
                    obj.optDouble("y1", 0.2).toFloat().coerceIn(0f, 1f),
                    obj.optDouble("x2", 0.8).toFloat().coerceIn(0f, 1f),
                    obj.optDouble("y2", 0.8).toFloat().coerceIn(0f, 1f),
                )
                "stroke" -> {
                    val points = ArrayList<Offset>()
                    val rawPoints = obj.optJSONArray("points") ?: JSONArray()
                    for (i in 0 until rawPoints.length()) {
                        val pair = rawPoints.optJSONArray(i) ?: continue
                        points.add(Offset(pair.optDouble(0, 0.5).toFloat(), pair.optDouble(1, 0.5).toFloat()))
                    }
                    if (points.isEmpty()) null else StrokeLayer(
                        id, name, color,
                        obj.optDouble("stroke", 0.012).toFloat().coerceIn(0.004f, 0.04f),
                        points,
                    )
                }
                else -> null
            }
            if (layer != null) out.add(layer)
        }
        return out
    }
}

/** e.g. `12-15 22:40` for the saved-edit list. */
fun editProjectStamp(epochMs: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))
