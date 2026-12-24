package de.bjrke.factorio.optimizer.js.component

import kotlin.math.hypot

/** Screen-pixel spacing; sparse markers keep long routes readable without excessive arrows. */
private const val ARROW_SPACING = 96.0
private const val ARROW_LENGTH = 6.0
private const val ARROW_HALF_WIDTH = 3.0
private const val CURVE_LENGTH_STEPS = 16

private data class FlowSegment(
    val start: FlowPoint,
    val control: FlowPoint?,
    val end: FlowPoint,
)

/** The rounded-polyline SVG data shared by the casing, colored core, and arrow sampler. */
internal fun flowPathData(points: List<FlowPoint>, control: FlowPoint? = null): String {
    val segments = flowSegments(points, control)
    if (segments.isEmpty()) return ""
    return buildString {
        append("M ${points[0].x} ${points[0].y}")
        for (segment in segments) {
            val segmentControl = segment.control
            if (segmentControl == null) {
                append(" L ${segment.end.x} ${segment.end.y}")
            } else {
                append(
                    " Q ${segmentControl.x} ${segmentControl.y} " +
                        "${segment.end.x} ${segment.end.y}",
                )
            }
        }
    }
}

/**
 * Places arrows along the rendered path and at its endpoint. The endpoint clearance grows with the
 * arrow, keeping the larger heads on bold curves from overlapping.
 */
internal fun flowArrowData(
    points: List<FlowPoint>,
    control: FlowPoint?,
    widthScale: Double,
): List<String> {
    val segments = flowSegments(points, control)
    val lengths = segments.map(::segmentLength)
    val totalLength = lengths.sum()
    if (totalLength == 0.0) return emptyList()
    val distances = buildList {
        var distance = ARROW_SPACING
        while (distance < totalLength - ARROW_LENGTH * widthScale) {
            add(distance)
            distance += ARROW_SPACING
        }
        add(totalLength)
    }
    return distances.mapNotNull { distance -> arrowAt(segments, lengths, distance, widthScale) }
}

private fun flowSegments(points: List<FlowPoint>, control: FlowPoint?): List<FlowSegment> {
    if (points.size < 2) return emptyList()
    if (control != null) {
        return listOf(FlowSegment(points[0], control, points[1]))
    }
    if (points.size == 2) return listOf(FlowSegment(points[0], null, points[1]))
    return buildList {
        var start = points[0]
        for (index in 1 until points.lastIndex) {
            if (index == 1) {
                val end = points[index].midpoint(points[index - 1])
                add(FlowSegment(start, null, end))
                start = end
            }
            val end = points[index + 1].midpoint(points[index])
            add(FlowSegment(start, points[index], end))
            start = end
        }
        add(FlowSegment(start, null, points.last()))
    }
}

private fun segmentLength(segment: FlowSegment): Double {
    if (segment.control == null) {
        return hypot(segment.end.x - segment.start.x, segment.end.y - segment.start.y)
    }
    var previous = segment.start
    var length = 0.0
    for (step in 1..CURVE_LENGTH_STEPS) {
        val point = pointAt(segment, step.toDouble() / CURVE_LENGTH_STEPS)
        length += hypot(point.x - previous.x, point.y - previous.y)
        previous = point
    }
    return length
}

private fun pointAt(segment: FlowSegment, t: Double): FlowPoint {
    val control = segment.control
    if (control == null) {
        return FlowPoint(
            segment.start.x + (segment.end.x - segment.start.x) * t,
            segment.start.y + (segment.end.y - segment.start.y) * t,
        )
    }
    val remaining = 1.0 - t
    return FlowPoint(
        remaining * remaining * segment.start.x +
            2.0 * remaining * t * control.x +
            t * t * segment.end.x,
        remaining * remaining * segment.start.y +
            2.0 * remaining * t * control.y +
            t * t * segment.end.y,
    )
}

private fun directionAt(segment: FlowSegment, t: Double): FlowPoint {
    val control = segment.control
    if (control == null) {
        return FlowPoint(segment.end.x - segment.start.x, segment.end.y - segment.start.y)
    }
    val remaining = 1.0 - t
    return FlowPoint(
        2.0 * (remaining * (control.x - segment.start.x) + t * (segment.end.x - control.x)),
        2.0 * (remaining * (control.y - segment.start.y) + t * (segment.end.y - control.y)),
    )
}

private fun arrowAt(
    segments: List<FlowSegment>,
    lengths: List<Double>,
    distance: Double,
    widthScale: Double,
): String? {
    val last = lengths.indexOfLast { it > 0.0 }
    if (last < 0) return null
    var remaining = distance
    for (index in 0..last) {
        val length = lengths[index]
        if (length == 0.0) continue
        if (remaining <= length || index == last) {
            val t = (remaining / length).coerceIn(0.0, 1.0)
            val segment = segments[index]
            return triangleData(pointAt(segment, t), directionAt(segment, t), widthScale)
        }
        remaining -= length
    }
    return null
}

private fun triangleData(tip: FlowPoint, direction: FlowPoint, widthScale: Double): String? {
    val length = hypot(direction.x, direction.y)
    if (length == 0.0) return null
    val ux = direction.x / length
    val uy = direction.y / length
    val arrowLength = ARROW_LENGTH * widthScale
    val halfWidth = ARROW_HALF_WIDTH * widthScale
    val baseX = tip.x - ux * arrowLength
    val baseY = tip.y - uy * arrowLength
    val leftX = baseX - uy * halfWidth
    val leftY = baseY + ux * halfWidth
    val rightX = baseX + uy * halfWidth
    val rightY = baseY - ux * halfWidth
    return "M ${tip.x} ${tip.y} L $leftX $leftY L $rightX $rightY Z"
}

private fun FlowPoint.midpoint(other: FlowPoint) =
    FlowPoint((x + other.x) / 2.0, (y + other.y) / 2.0)
