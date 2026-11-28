package com.gridline.app.score

/** What kind of exercise an attempt was. */
enum class TaskType { LINE, PARALLEL, CIRCLE, ELLIPSE, RAYS, BOX }

/** One raw motion-event sample: canvas px, event time, pen pressure. */
data class Pt(val x: Float, val y: Float, val tMs: Long, val p: Float)

data class Dot(val x: Float, val y: Float, val r: Float)

data class Seg(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

data class CircleG(val cx: Float, val cy: Float, val r: Float)

/** [angle] is in radians, direction of the [rx] axis. */
data class EllipseG(val cx: Float, val cy: Float, val rx: Float, val ry: Float, val angle: Float)

/**
 * Everything drawn on the lesson canvas besides the stroke, in canvas px.
 *  - dots: targets (LINE: the two ends, PARALLEL / RAYS: start dots)
 *  - ref: the reference line to copy (PARALLEL)
 *  - circle / ellipse: the shape to trace
 *  - vps: vanishing points (RAYS, BOX); may sit off-canvas
 *  - horizonY: eye level (RAYS, BOX)
 *  - given: edges already on the page (BOX)
 *  - solution: the correct drawing, used for the demo animation only
 *  - onePoint: BOX in 1-point perspective (verticals, horizontals, one VP)
 */
data class Guides(
    val dots: List<Dot> = emptyList(),
    val ref: Seg? = null,
    val circle: CircleG? = null,
    val ellipse: EllipseG? = null,
    val vps: List<Dot> = emptyList(),
    val horizonY: Float? = null,
    val given: List<Seg> = emptyList(),
    val solution: List<Seg> = emptyList(),
    val onePoint: Boolean = false,
)

/**
 * One try at one exercise. [points] holds every stroke back to back;
 * [breaks] are the indices where each stroke starts (always begins with 0).
 */
data class Attempt(
    val id: Long,
    val task: TaskType,
    val canvasW: Int,
    val canvasH: Int,
    val guides: Guides,
    val points: List<Pt>,
    val breaks: List<Int>,
    val appScore: Int,
    val startedAt: Long,
    val lessonId: String = "",
) {
    fun strokes(): List<List<Pt>> {
        if (points.isEmpty()) return emptyList()
        val b = if (breaks.isEmpty()) listOf(0) else breaks
        return b.indices.map { i ->
            val end = if (i + 1 < b.size) b[i + 1] else points.size
            points.subList(b[i].coerceIn(0, points.size), end.coerceIn(0, points.size))
        }.filter { it.isNotEmpty() }
    }
}
