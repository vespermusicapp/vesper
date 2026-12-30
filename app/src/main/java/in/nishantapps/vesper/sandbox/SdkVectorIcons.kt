package `in`.nishantapps.vesper.sandbox

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import vesper.core.SvgIconParser
import vesper.sdk.ui.UiIconTint
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only validated, local vector data enters the native canvas. Paths are prepared once per pack. */
internal class PackVectorIcon private constructor(
    private val vector: SvgIconParser.Vector, private val paths: List<PreparedPath>
) {
    private data class PreparedPath(val shape: SvgIconParser.Shape, val path: Path, val transform: Matrix)

    companion object {
        private fun bounded(rect: RectF) = listOf(rect.left, rect.top, rect.right, rect.bottom)
            .all { it.isFinite() && abs(it) <= 65536f }

        fun prepare(vector: SvgIconParser.Vector): PackVectorIcon {
            val paths = vector.shapes.map { shape ->
                val path = Path(PathParser().parsePathString(shape.path).toPath().asAndroidPath())
                path.fillType = if (shape.rule == SvgIconParser.Rule.EVEN_ODD) Path.FillType.EVEN_ODD
                    else Path.FillType.WINDING
                val matrix = Matrix().apply {
                    val m = shape.matrix
                    setValues(floatArrayOf(m.a, m.c, m.e, m.b, m.d, m.f, 0f, 0f, 1f))
                }
                val bounds = RectF()
                path.computeBounds(bounds, true)
                require(bounded(bounds))
                matrix.mapRect(bounds)
                require(bounded(bounds))
                PreparedPath(shape, path, matrix)
            }
            return PackVectorIcon(vector, paths)
        }
    }

    fun draw(canvas: android.graphics.Canvas, width: Float, height: Float, tint: Color, mode: UiIconTint) {
        if (width <= 0f || height <= 0f) return
        val scale = minOf(width / vector.width, height / vector.height)
        val foreground = tint.toArgb()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun color(source: SvgIconParser.Paint, opacity: Float): Int? {
            if (source == SvgIconParser.Paint.None) return null
            val sourceColor = when (source) {
                SvgIconParser.Paint.None -> return null
                SvgIconParser.Paint.CurrentColor -> foreground
                is SvgIconParser.Paint.Solid -> source.argb
            }
            val force = mode == UiIconTint.FOREGROUND && source is SvgIconParser.Paint.Solid
            val rgb = if (force) foreground else sourceColor
            val alpha = ((sourceColor ushr 24) * opacity *
                (if (force) (foreground ushr 24) / 255f else 1f)).roundToInt().coerceIn(0, 255)
            return (rgb and 0x00ffffff) or (alpha shl 24)
        }
        val saved = canvas.save()
        try {
            canvas.clipRect(0f, 0f, width, height)
            canvas.translate((width - vector.width * scale) / 2f, (height - vector.height * scale) / 2f)
            canvas.scale(scale, scale)
            canvas.translate(-vector.minX, -vector.minY)
            for (prepared in paths) {
                val shape = prepared.shape
                val pathSave = canvas.save()
                try {
                    canvas.concat(prepared.transform)
                    color(shape.fill, shape.fillAlpha)?.let {
                        paint.style = Paint.Style.FILL
                        paint.color = it
                        canvas.drawPath(prepared.path, paint)
                    }
                    if (shape.strokeWidth > 0f) color(shape.stroke, shape.strokeAlpha)?.let {
                        paint.style = Paint.Style.STROKE
                        paint.color = it
                        paint.strokeWidth = shape.strokeWidth
                        paint.strokeMiter = shape.miterLimit
                        paint.strokeCap = when (shape.cap) {
                            SvgIconParser.Cap.BUTT -> Paint.Cap.BUTT
                            SvgIconParser.Cap.ROUND -> Paint.Cap.ROUND
                            SvgIconParser.Cap.SQUARE -> Paint.Cap.SQUARE
                        }
                        paint.strokeJoin = when (shape.join) {
                            SvgIconParser.Join.MITER -> Paint.Join.MITER
                            SvgIconParser.Join.ROUND -> Paint.Join.ROUND
                            SvgIconParser.Join.BEVEL -> Paint.Join.BEVEL
                        }
                        canvas.drawPath(prepared.path, paint)
                    }
                } finally { canvas.restoreToCount(pathSave) }
            }
        } finally { canvas.restoreToCount(saved) }
    }
}

@Composable
internal fun SdkVectorIcon(vector: PackVectorIcon, description: String?, modifier: Modifier,
    tint: Color, mode: UiIconTint) {
    val semanticsModifier = if (description == null) Modifier else Modifier.semantics {
        contentDescription = description
    }
    Canvas(modifier.defaultMinSize(24.dp, 24.dp).then(semanticsModifier)) {
        vector.draw(drawContext.canvas.nativeCanvas, size.width, size.height, tint, mode)
    }
}
