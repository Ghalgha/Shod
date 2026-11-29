package com.shod.client.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Size
import com.shod.client.R

class WeatheredPlateShape(
    private val raisedCenter: Boolean = false,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            if (raisedCenter) {
                moveTo(w * 0.055f, h * 0.22f)
                lineTo(w * 0.055f, h * 0.13f)
                lineTo(w * 0.12f, h * 0.075f)
                lineTo(w * 0.30f, h * 0.075f)
                lineTo(w * 0.37f, h * 0.015f)
                lineTo(w * 0.63f, h * 0.015f)
                lineTo(w * 0.70f, h * 0.075f)
                lineTo(w * 0.88f, h * 0.075f)
                lineTo(w * 0.945f, h * 0.13f)
                lineTo(w * 0.945f, h * 0.22f)
            } else {
                moveTo(w * 0.055f, h * 0.045f)
                lineTo(w * 0.94f, h * 0.045f)
                lineTo(w * 0.985f, h * 0.14f)
                lineTo(w * 0.985f, h * 0.84f)
                lineTo(w * 0.94f, h * 0.955f)
                lineTo(w * 0.065f, h * 0.955f)
                lineTo(w * 0.015f, h * 0.84f)
                lineTo(w * 0.015f, h * 0.16f)
            }
            if (raisedCenter) {
                lineTo(w * 0.945f, h * 0.86f)
                lineTo(w * 0.91f, h * 0.94f)
                lineTo(w * 0.09f, h * 0.94f)
                lineTo(w * 0.055f, h * 0.86f)
            }
            close()
        }
        return Outline.Generic(path)
    }
}

@Composable
fun WeatheredMetalBackdrop(modifier: Modifier = Modifier) {
    Box(modifier = modifier) {
        Image(
            painter = painterResource(R.drawable.shod_weathered_steel),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Image(
            painter = painterResource(R.drawable.shod_ruins),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .alpha(0.54f),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF05090B).copy(alpha = 0.30f),
                        0.38f to Color(0xFF080D0F).copy(alpha = 0.52f),
                        1f to Color(0xFF030607).copy(alpha = 0.82f),
                    ),
                ),
        )
    }
}

@Composable
fun WeatheredMetalPlate(
    modifier: Modifier = Modifier,
    shape: Shape = WeatheredPlateShape(),
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 15.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val elevation by animateDpAsState(
        targetValue = if (pressed) 1.dp else 9.dp,
        animationSpec = tween(130),
        label = "metal-plate-depth",
    )
    val pressOffset by animateDpAsState(
        targetValue = if (pressed) 1.5.dp else 0.dp,
        animationSpec = tween(130),
        label = "metal-plate-press",
    )
    Box(
        modifier = modifier
            .offset(y = pressOffset)
            .shadow(elevation, shape, clip = false)
            .clip(shape)
            .border(1.dp, Color(0xFF9EADAD).copy(alpha = if (pressed) 0.26f else 0.58f), shape)
            .then(
                if (onClick == null) Modifier
                else Modifier.clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
            ),
    ) {
        Image(
            painter = painterResource(R.drawable.shod_weathered_steel),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF11191B).copy(alpha = 0.36f),
                            Color(0xFF0A1113).copy(alpha = 0.66f),
                            Color(0xFF05090B).copy(alpha = 0.72f),
                        ),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            content = content,
        )
    }
}
