package com.yolibro.app.ui.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yolibro.app.ui.theme.Background

/**
 * The page's top-right corner, folded over like a dog-eared page when [folded] (this
 * page is bookmarked); otherwise only a faint hint of a fold. A tap calls [onToggle].
 */
@Composable
internal fun DogEar(folded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    // 0 = flat (a hint), 1 = folded.
    val fold by animateFloatAsState(if (folded) 1f else 0f, tween(220), label = "fold")
    Box(
        modifier
            .size(56.dp)
            .semantics {
                role = Role.Button
                contentDescription = if (folded) "Remove bookmark" else "Bookmark this page"
            }
            .clickable(onClick = onToggle),
    ) {
        Canvas(Modifier.size(56.dp)) {
            val w = size.width
            // The folded triangle's leg: small when flat, larger when folded.
            val s = w * (0.32f + 0.28f * fold)
            val corner = Path().apply {
                moveTo(w - s, 0f)
                lineTo(w, 0f)
                lineTo(w, s)
                close()
            }
            val flap = Path().apply {
                moveTo(w - s, 0f)
                lineTo(w - s, s)
                lineTo(w, s)
                close()
            }
            // What's under the fold: the app's background, a shade darker than the page.
            drawPath(corner, Color.Black.copy(alpha = 0.35f + 0.4f * fold))
            // Shadow, then the flap: the back of the page, warm paper when folded.
            drawPath(flap, Color.Black.copy(alpha = 0.25f * fold), style = Stroke(width = 6f))
            drawPath(flap, lerp(Background.copy(alpha = 0f), PAPER, 0.25f + 0.75f * fold))
            drawLine(
                color = PAPER.copy(alpha = 0.35f + 0.5f * fold),
                start = Offset(w - s, 0f),
                end = Offset(w, s),
                strokeWidth = 2f,
            )
        }
    }
}

/** The back of the page: the launcher icon's cream. */
private val PAPER = Color(0xFFF5EBDD)

private fun lerp(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t,
)
