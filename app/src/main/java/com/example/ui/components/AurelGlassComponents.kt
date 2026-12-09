package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.ButlerCoreState
import com.example.ui.theme.AmberForecast
import com.example.ui.theme.ChampagneBright
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.GlassBorderIce
import com.example.ui.theme.GlassBorderLight
import com.example.ui.theme.GlassSpecularTop
import com.example.ui.theme.ImperialGold
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceGlass
import com.example.ui.theme.WarmAmberGold

@Composable
fun AurelObsidianBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "jarvisVoidAmbient")
    val drift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(16000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bgDrift"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Subtle volumetric golden warmth centered behind the orb region on pure #050505 black
            val coreGlowCenter = Offset(
                size.width * (0.48f + drift * 0.04f),
                size.height * (0.34f + drift * 0.03f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ImperialGold.copy(alpha = 0.075f),
                        WarmAmberGold.copy(alpha = 0.03f),
                        Color.Transparent
                    ),
                    center = coreGlowCenter,
                    radius = size.maxDimension * 0.50f
                ),
                radius = size.maxDimension * 0.50f,
                center = coreGlowCenter
            )

            val lowerEmber = Offset(
                size.width * (0.78f - drift * 0.10f),
                size.height * 0.88f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ChampagneGold.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = lowerEmber,
                    radius = size.maxDimension * 0.36f
                ),
                radius = size.maxDimension * 0.36f,
                center = lowerEmber
            )
        }
        content()
    }
}

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderBrush = if (highlighted) {
        Brush.verticalGradient(listOf(GlassSpecularTop, GlassBorderIce, GlassBorderIce.copy(alpha = 0.35f)))
    } else {
        Brush.verticalGradient(listOf(GlassBorderLight, Color(0x18F3DDA2), Color(0x09FFFFFF)))
    }
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    Surface(
        modifier = modifier
            .shadow(
                elevation = if (highlighted) 14.dp else 6.dp,
                shape = RoundedCornerShape(24.dp),
                ambientColor = ImperialGold.copy(alpha = 0.14f),
                spotColor = WarmAmberGold.copy(alpha = 0.14f)
            )
            .clip(RoundedCornerShape(24.dp))
            .then(clickMod),
        shape = RoundedCornerShape(24.dp),
        color = (if (highlighted) SurfaceElevated else SurfaceGlass).copy(alpha = 0.84f),
        border = BorderStroke(1.dp, borderBrush),
        tonalElevation = if (highlighted) 3.dp else 1.dp
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun AurelDynamicIsland(
    coreState: ButlerCoreState,
    isOnline: Boolean,
    activeAiProvider: String,
    markAgentActivity: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isExpanded = coreState != ButlerCoreState.IDLE || !markAgentActivity.isNullOrBlank()
    val pillColor by animateColorAsState(
        targetValue = when {
            !markAgentActivity.isNullOrBlank() -> WarmAmberGold
            coreState == ButlerCoreState.EXECUTING -> ChampagneBright
            coreState == ButlerCoreState.ALARM_ACTIVE -> AmberForecast
            coreState == ButlerCoreState.LISTENING -> ChampagneGold
            coreState == ButlerCoreState.THINKING -> ImperialGold
            coreState == ButlerCoreState.SPEAKING -> ChampagneBright
            isOnline -> EmeraldVerified
            else -> AmberForecast
        },
        label = "islandDot"
    )
    val horizontalPad by animateDpAsState(
        targetValue = if (isExpanded) 18.dp else 14.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "islandPad"
    )

    Surface(
        modifier = modifier
            .animateContentSize(animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f))
            .shadow(
                elevation = 14.dp,
                shape = CircleShape,
                ambientColor = pillColor.copy(alpha = 0.24f),
                spotColor = pillColor.copy(alpha = 0.24f)
            )
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("aurel_dynamic_island"),
        shape = CircleShape,
        color = ObsidianBlack.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, pillColor.copy(alpha = 0.48f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = horizontalPad, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(pillColor)
            )
            AnimatedContent(
                targetState = Triple(coreState, markAgentActivity, activeAiProvider),
                label = "islandContent"
            ) { (state, markMsg, provider) ->
                val text = when {
                    !markMsg.isNullOrBlank() -> "MARK AI • $markMsg"
                    state == ButlerCoreState.IDLE -> "AUREL • $provider"
                    else -> "${state.labelIt.uppercase()} • $provider"
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun ButlerStatePill(
    coreState: ButlerCoreState,
    isOnline: Boolean,
    modifier: Modifier = Modifier
) {
    AurelDynamicIsland(
        coreState = coreState,
        isOnline = isOnline,
        activeAiProvider = if (isOnline) "Online" else "Offline",
        markAgentActivity = null,
        onClick = {},
        modifier = modifier
    )
}

@Composable
fun AurelCoreOrb(
    coreState: ButlerCoreState,
    audioLevel: Float,
    orbSize: Dp = 256.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    JarvisParticleOrb(
        coreState = coreState,
        audioLevel = audioLevel,
        orbSize = orbSize,
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
fun SparklineCanvas(
    values: List<Double>,
    lineColor: Color = ChampagneGold,
    modifier: Modifier = Modifier
) {
    if (values.size < 2) return
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
    ) {
        val min = values.minOrNull() ?: 0.0
        val max = values.maxOrNull() ?: 1.0
        val span = (max - min).takeIf { it > 1e-6 } ?: 1.0

        val stepX = size.width / (values.size - 1).coerceAtLeast(1)
        val linePath = Path()
        val fillPath = Path()

        values.forEachIndexed { index, v ->
            val x = index * stepX
            val normalizedY = ((v - min) / span).toFloat()
            val y = size.height - (normalizedY * (size.height * 0.78f)) - (size.height * 0.11f)
            if (index == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (index == values.lastIndex) {
                fillPath.lineTo(x, size.height)
                fillPath.close()
            }
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent)
            )
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun SectionBadge(
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}
