package com.example.streamphone

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun SkySwitch(dark: Boolean, onChange: (Boolean) -> Unit) {
    val night by animateFloatAsState(if (dark) 1f else 0f, tween(720), label = "Sky")
    Canvas(
        Modifier.padding(end = 8.dp)
            .semantics { contentDescription = "Dark mode" }
            .toggleable(dark, role = Role.Switch, onValueChange = onChange)
            .size(92.dp, 48.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        scale(size.width / 84f, size.height / 36f, Offset.Zero) {
            val track = Path().apply {
                addRoundRect(RoundRect(Rect(0f, 0f, 84f, 36f), CornerRadius(18f)))
            }
            val x = 18f + 48f * night
            val center = Offset(x, 18f)
            clipPath(track) {
                drawRect(lerp(Color(0xFF4AA9EB), Color(0xFF152036), night), size = Size(84f, 36f))
                repeat(3) { drawCircle(Color.White.copy(alpha = .09f), 39f - it * 9f, center) }
                fun cloud(cx: Float, cy: Float, r: Float, front: Boolean) {
                    val color = if (front) Color(0xFFDDF3FF) else Color(0xFFA8DDFF)
                    drawCircle(color.copy(alpha = 1f - night), r, Offset(cx, cy + night * 29f))
                }
                cloud(32f, 34f, 11f, false)
                cloud(47f, 30f, 9f, false)
                cloud(64f, 26f, 12f, false)
                cloud(83f, 15f, 13f, false)
                cloud(40f, 39f, 10f, true)
                cloud(56f, 37f, 11f, true)
                cloud(69f, 32f, 10f, true)
                cloud(85f, 25f, 14f, true)
                val white = Color.White.copy(alpha = night)
                fun star(cx: Float, y: Float, r: Float) {
                    val cy = y - 20f * (1f - night)
                    val shape = Path().apply {
                        moveTo(cx, cy - r)
                        lineTo(cx + r * .3f, cy - r * .3f)
                        lineTo(cx + r, cy)
                        lineTo(cx + r * .3f, cy + r * .3f)
                        lineTo(cx, cy + r)
                        lineTo(cx - r * .3f, cy + r * .3f)
                        lineTo(cx - r, cy)
                        lineTo(cx - r * .3f, cy - r * .3f)
                        close()
                    }
                    drawPath(shape, white)
                }
                star(14f, 10f, 2.4f)
                star(36f, 25f, 2.1f)
                star(46f, 9f, 1.8f)
                drawCircle(white, .9f, Offset(10f, 22f))
                drawCircle(white, .8f, Offset(25f, 16f))
                drawCircle(white, .7f, Offset(28f, 7f))
                drawCircle(white, .8f, Offset(19f, 28f))
                drawRect(Brush.verticalGradient(listOf(Color(0x57000000), Color.Transparent), endY = 7f), size = Size(84f, 36f))
                drawCircle(Color(0x35000000), 15f, Offset(x, 20f))
                drawCircle(lerp(Color(0xFFF49B13), Color(0xFF8D9BB2), night), 14.5f, center)
                drawCircle(lerp(Color(0xFFFFD538), Color(0xFFD8E1ED), night), 14f, Offset(x, 17.3f))
                val crater = Color(0xFF99AAC0).copy(alpha = night * .9f)
                drawCircle(crater, 4f, Offset(x - 5f, 17f))
                drawCircle(crater, 2.2f, Offset(x + 2f, 10f))
                drawCircle(crater, 3f, Offset(x + 6f, 23f))
                drawPath(track, Color(0x6093A8C8), style = Stroke(2f))
            }
        }
    }
}
