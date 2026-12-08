package ar.downloaderargentina.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp

@Composable
fun SunLogo(logoSize: Dp) {
    Canvas(Modifier.size(logoSize)) {
        val s = this.size.minDimension / 200f
        val c = center
        for (i in 0 until 24) {
            rotate(degrees = i * 15f, pivot = c) {
                drawLine(
                    Gold,
                    Offset(c.x + 69f * s, c.y),
                    Offset(c.x + 91f * s, c.y),
                    strokeWidth = 10f * s
                )
            }
        }
        drawCircle(Gold, radius = 58f * s, center = c)
        val w = 9f * s
        fun p(x: Float, y: Float) = Offset(c.x + (x - 100f) * s, c.y + (y - 100f) * s)
        drawLine(Ink, p(100f, 72f), p(100f, 108f), strokeWidth = w, cap = StrokeCap.Round)
        drawLine(Ink, p(84f, 94f), p(100f, 110f), strokeWidth = w, cap = StrokeCap.Round)
        drawLine(Ink, p(100f, 110f), p(116f, 94f), strokeWidth = w, cap = StrokeCap.Round)
        drawLine(Ink, p(82f, 128f), p(118f, 128f), strokeWidth = w, cap = StrokeCap.Round)
    }
}
