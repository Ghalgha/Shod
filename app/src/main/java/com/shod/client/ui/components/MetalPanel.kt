package com.shod.client.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Draws a single continuous gunmetal chassis. The surface is intentionally
 * rendered in Compose rather than supplied as a flattened bitmap.
 */
fun Modifier.metalPanelBase(): Modifier = this
    .clip(RoundedCornerShape(18.dp))
    .drawBehind {
        val radius = CornerRadius(18.dp.toPx())
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF687176),
                    Color(0xFF343B3F),
                    Color(0xFF202629),
                    Color(0xFF454D51),
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
            cornerRadius = radius,
        )
        drawRoundRect(
            color = Color(0xFFB7C0C2).copy(alpha = 0.42f),
            topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
            size = Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
            cornerRadius = CornerRadius(17.dp.toPx()),
            style = Stroke(width = 1.dp.toPx()),
        )
        drawRoundRect(
            color = Color(0xFF080C0E).copy(alpha = 0.82f),
            topLeft = Offset(5.dp.toPx(), 5.dp.toPx()),
            size = Size(size.width - 10.dp.toPx(), size.height - 10.dp.toPx()),
            cornerRadius = CornerRadius(14.dp.toPx()),
            style = Stroke(width = 1.dp.toPx()),
        )

        // Fine brushed-metal grain, kept subtle so it reads as material,
        // not as a decorative pattern behind the controls.
        val grainColor = Color(0xFFD8DEDF).copy(alpha = 0.055f)
        for (i in 0..42) {
            val y = 12.dp.toPx() + (size.height - 24.dp.toPx()) * i / 43f
            val startX = 12.dp.toPx() + ((i * 37) % 29).dp.toPx()
            val length = (size.width * (0.18f + ((i * 13) % 31) / 100f)).coerceAtLeast(8.dp.toPx())
            drawLine(
                color = grainColor,
                start = Offset(startX, y),
                end = Offset((startX + length).coerceAtMost(size.width - 12.dp.toPx()), y - 0.35.dp.toPx()),
                strokeWidth = 0.45.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // Recessed fasteners in the four corners.
        val boltInset = 12.dp.toPx()
        val boltRadius = 2.5.dp.toPx()
        listOf(
            Offset(boltInset, boltInset),
            Offset(size.width - boltInset, boltInset),
            Offset(boltInset, size.height - boltInset),
            Offset(size.width - boltInset, size.height - boltInset),
        ).forEach { center ->
            drawCircle(Color(0xFF111719), boltRadius + 1.4.dp.toPx(), center + Offset(0f, 1.dp.toPx()))
            drawCircle(
                Brush.linearGradient(
                    listOf(Color(0xFFB9C1C3), Color(0xFF465055), Color(0xFF20272A)),
                    start = center,
                    end = center + Offset(boltRadius * 2, boltRadius * 2),
                ),
                boltRadius,
                center,
            )
            drawLine(
                Color(0xFF171D20),
                center + Offset(-1.1.dp.toPx(), 0f),
                center + Offset(1.1.dp.toPx(), 0f),
                0.8.dp.toPx(),
            )
        }
    }

/** A raised section machined from the same gunmetal as the main chassis. */
fun Modifier.metalProtrusion(): Modifier = this
    .clip(RoundedCornerShape(12.dp))
    .drawBehind {
        val radius = CornerRadius(12.dp.toPx())
        drawRoundRect(
            color = Color(0xFF101619).copy(alpha = 0.88f),
            topLeft = Offset(0f, 2.dp.toPx()),
            size = Size(size.width, size.height),
            cornerRadius = radius,
        )
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF899296),
                    Color(0xFF596267),
                    Color(0xFF3B4448),
                    Color(0xFF667075),
                ),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height),
            ),
            topLeft = Offset(0f, 0f),
            size = Size(size.width, size.height - 2.dp.toPx()),
            cornerRadius = radius,
        )
        drawRoundRect(
            color = Color(0xFFD7DEDF).copy(alpha = 0.55f),
            topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
            size = Size(size.width - 2.dp.toPx(), size.height - 4.dp.toPx()),
            cornerRadius = CornerRadius(11.dp.toPx()),
            style = Stroke(width = 0.8.dp.toPx()),
        )
        drawLine(
            color = Color(0xFF111719).copy(alpha = 0.9f),
            start = Offset(10.dp.toPx(), size.height - 2.4.dp.toPx()),
            end = Offset(size.width - 10.dp.toPx(), size.height - 2.4.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
        )
        for (i in 0..8) {
            val x = 10.dp.toPx() + (size.width - 20.dp.toPx()) * i / 9f
            drawLine(
                color = Color(0xFFE0E5E6).copy(alpha = 0.09f),
                start = Offset(x, 4.dp.toPx()),
                end = Offset(x + 3.dp.toPx(), 4.dp.toPx()),
                strokeWidth = 0.6.dp.toPx(),
            )
        }
    }
