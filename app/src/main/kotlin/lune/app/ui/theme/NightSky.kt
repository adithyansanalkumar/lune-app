@file:OptIn(ExperimentalTextApi::class)

package lune.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lune.app.R
import kotlin.random.Random

object Night {
    val Background = Color(0xFF0F0B22)
    val GlowViolet = Color(0xFF3D2A7A)
    val GlowPlum = Color(0xFF5B2F74)
    val Lavender = Color(0xFFB8A3F5)
    val Lilac = Color(0xFFC9B8FF)
    val Text = Color(0xFFECE6FF)
    val Muted = Color(0xFFA996E8)
    val OrbFill = Lavender.copy(alpha = 0.08f)
    val OrbBorder = Lavender.copy(alpha = 0.28f)
    val Warning = Color(0xFFF2B8D8)
}

private fun sora(weight: Int) = Font(
    R.font.sora, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private fun inter(weight: Int) = Font(
    R.font.inter, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Sora = FontFamily(sora(400), sora(600), sora(700))
val Inter = FontFamily(inter(400), inter(500), inter(600))

object LuneType {
    val Headline = TextStyle(fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = Night.Text)
    val Title = TextStyle(fontFamily = Sora, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, color = Night.Text)
    val Big = TextStyle(fontFamily = Sora, fontWeight = FontWeight.Bold, fontSize = 52.sp, color = Night.Text)
    val Body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 16.sp, color = Night.Text)
    val BodyStrong = Body.copy(fontWeight = FontWeight.SemiBold)
    val Small = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Night.Text.copy(alpha = 0.7f))
    val Label = TextStyle(
        fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 1.6.sp, color = Night.Muted,
    )
}

@Composable
fun NightSkyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Night.Lavender,
            onPrimary = Night.Background,
            secondary = Night.Lilac,
            background = Night.Background,
            surface = Night.Background,
            onBackground = Night.Text,
            onSurface = Night.Text,
        ),
        content = content,
    )
}

private data class Star(val x: Float, val y: Float, val r: Float, val alpha: Float)

/** Deep night background: two soft glows plus a fixed scatter of stars. */
@Composable
fun StarfieldBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val stars = remember {
        val rnd = Random(7)
        List(60) { Star(rnd.nextFloat(), rnd.nextFloat(), 0.6f + rnd.nextFloat() * 1.2f, 0.35f + rnd.nextFloat() * 0.6f) }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(Night.Background)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(Night.GlowViolet, Color.Transparent),
                        center = Offset(size.width / 2, 0f), radius = size.width * 0.9f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(Night.GlowPlum.copy(alpha = 0.8f), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.85f), radius = size.width * 0.6f,
                    ),
                )
                stars.forEach { s ->
                    drawCircle(Night.Text.copy(alpha = s.alpha), radius = s.r * density, center = Offset(s.x * size.width, s.y * size.height))
                }
            },
        content = content,
    )
}

/** Softly glowing translucent card used for places, info rows and buttons. */
@Composable
fun OrbCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    dashed: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .shadow(18.dp, shape, ambientColor = Night.Lavender, spotColor = Night.Lavender)
            .clip(shape)
            .background(Night.Background)
            .background(Night.OrbFill)
            .border(BorderStroke(1.dp, if (dashed) Night.OrbBorder.copy(alpha = 0.5f) else Night.OrbBorder), shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(16.dp),
        content = content,
    )
}

/** Glowing planet with a letter, used as a place icon. */
@Composable
fun PlanetIcon(letter: String, size: Dp = 40.dp) {
    Box(
        Modifier
            .size(size)
            .shadow(14.dp, CircleShape, ambientColor = Night.Lavender, spotColor = Night.Lavender)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFFE7DCFF), Color(0xFF9A7FF0), Color(0xFF5A3FB8)),
                    center = Offset.Unspecified,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter.take(1).uppercase(), style = LuneType.BodyStrong.copy(color = Color(0xFF1A1033)))
    }
}
