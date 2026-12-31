package com.theveloper.pixelplay.presentation.components.newlook.icons

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.res.vectorResource

/** The outline of one part of an icon. It can be put into a path as it is, moved, or bent. */
internal class IconPart(val verbs: IntArray, val points: FloatArray) {

    fun addTo(path: Path, dx: Float = 0f, dy: Float = 0f) = bendInto(path, { x, _ -> x + dx }, { _, y -> y + dy })

    /** Every point goes where [toX] and [toY] say. */
    inline fun bendInto(path: Path, toX: (Float, Float) -> Float, toY: (Float, Float) -> Float) {
        var at = 0
        for (verb in verbs) {
            val x = points.getOrElse(at) { 0f }
            val y = points.getOrElse(at + 1) { 0f }
            when (verb) {
                MOVE -> path.moveTo(toX(x, y), toY(x, y))
                LINE -> path.lineTo(toX(x, y), toY(x, y))
                BEND -> {
                    val endX = points[at + 2]
                    val endY = points[at + 3]
                    path.quadraticTo(toX(x, y), toY(x, y), toX(endX, endY), toY(endX, endY))
                }
                else -> path.close()
            }
            at += pointsOf(verb) * 2
        }
    }

    companion object {
        const val MOVE = 0
        const val LINE = 1
        const val BEND = 2
        const val CLOSE = 3

        fun pointsOf(verb: Int): Int = when (verb) {
            BEND -> 2
            CLOSE -> 0
            else -> 1
        }
    }
}

/**
 * One of the app's own icons, taken apart. What moves is cut out of the same drawable that is shown at
 * rest, so nothing jumps when a movement starts or ends, and an icon that is drawn anew moves too.
 *
 * All icons that move are Material Symbols on a field of [FIELD] x [FIELD].
 *
 * @param mirrored it is turned around in right-to-left languages.
 */
internal class IconGlyph(val parts: List<IconPart>, val mirrored: Boolean) {

    fun addTo(path: Path) = parts.forEach { it.addTo(path) }

    companion object {
        const val FIELD = 960f

        private val made = HashMap<Int, IconGlyph>()

        /** Read once per icon, the first time it moves: well under a millisecond. */
        @Synchronized
        fun of(resources: Resources, @DrawableRes icon: Int): IconGlyph = made.getOrPut(icon) {
            val vector = ImageVector.vectorResource(null, resources, icon)
            require(vector.viewportWidth == FIELD && vector.viewportHeight == FIELD) { "not a Material Symbol: ${vector.name}" }
            IconGlyph(pathsOf(vector.root).flatMap { partsOf(it.pathData) }, vector.autoMirror)
        }

        private fun pathsOf(group: VectorGroup): List<VectorPath> = group.flatMap {
            when (it) {
                is VectorPath -> listOf(it)
                is VectorGroup -> pathsOf(it)
            }
        }

        private fun partsOf(nodes: List<PathNode>): List<IconPart> {
            val parts = ArrayList<IconPart>()
            var verbs = ArrayList<Int>()
            var points = ArrayList<Float>()
            fun add(verb: Int, vararg at: Float) {
                verbs.add(verb)
                at.forEach(points::add)
            }
            for (node in nodes) {
                if (node is PathNode.MoveTo && verbs.isNotEmpty()) {
                    parts += IconPart(verbs.toIntArray(), points.toFloatArray())
                    verbs = ArrayList()
                    points = ArrayList()
                }
                when (node) {
                    is PathNode.MoveTo -> add(IconPart.MOVE, node.x, node.y)
                    is PathNode.LineTo -> add(IconPart.LINE, node.x, node.y)
                    is PathNode.HorizontalTo -> add(IconPart.LINE, node.x, points.last())
                    is PathNode.VerticalTo -> add(IconPart.LINE, points[points.size - 2], node.y)
                    is PathNode.QuadTo -> add(IconPart.BEND, node.x1, node.y1, node.x2, node.y2)
                    is PathNode.Close -> add(IconPart.CLOSE)
                    // Material Symbols are written with these only. IconMovesTest reads every icon.
                    else -> error("cannot take $node apart")
                }
            }
            if (verbs.isNotEmpty()) parts += IconPart(verbs.toIntArray(), points.toFloatArray())
            return parts
        }
    }
}
