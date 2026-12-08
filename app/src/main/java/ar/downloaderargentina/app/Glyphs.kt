package ar.downloaderargentina.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import kotlin.math.cos
import kotlin.math.sin

// kind: 0 = globo (navegador), 1 = descarga, 2 = carpeta, 3 = estrella
@Composable
fun Glyph(kind: Int, glyphSize: Dp) {
    Canvas(Modifier.size(glyphSize)) {
        val u = this.size.minDimension / 24f
        val w = 1.9f * u
        val st = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            0 -> {
                drawCircle(Celeste, radius = 10f * u, center = center, style = st)
                drawLine(Celeste, Offset(2f * u, 12f * u), Offset(22f * u, 12f * u), strokeWidth = w, cap = StrokeCap.Round)
                drawOval(Celeste, topLeft = Offset(7.5f * u, 2f * u), size = Size(9f * u, 20f * u), style = st)
            }
            1 -> {
                drawLine(Celeste, Offset(12f * u, 3f * u), Offset(12f * u, 15f * u), strokeWidth = w, cap = StrokeCap.Round)
                drawLine(Celeste, Offset(7f * u, 11f * u), Offset(12f * u, 16f * u), strokeWidth = w, cap = StrokeCap.Round)
                drawLine(Celeste, Offset(12f * u, 16f * u), Offset(17f * u, 11f * u), strokeWidth = w, cap = StrokeCap.Round)
                drawLine(Celeste, Offset(4f * u, 20f * u), Offset(20f * u, 20f * u), strokeWidth = w, cap = StrokeCap.Round)
            }
            2 -> {
                drawRoundRect(Celeste, topLeft = Offset(3f * u, 6f * u), size = Size(18f * u, 13f * u), cornerRadius = CornerRadius(2f * u), style = st)
                drawLine(Celeste, Offset(3f * u, 9f * u), Offset(10f * u, 9f * u), strokeWidth = w, cap = StrokeCap.Round)
            }
            else -> {
                val path = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 9.5f * u else 4.2f * u
                    val a = -Math.PI / 2 + i * Math.PI / 5
                    val x = center.x + (r * cos(a)).toFloat()
                    val y = center.y + (r * sin(a)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path, Celeste, style = st)
            }
        }
    }
}
