package fr.sos82.isycloudbuddy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import fr.sos82.isycloudbuddy.domain.Device

/**
 * Illustrations d'appareils redessinées en vectoriel (Canvas Compose),
 * inspirées des équipements réels de l'installation — boîtier batterie
 * sombre à bandeau lumineux vert, micro-onduleur vert aileté, compteur
 * DIN blanc et vert, borne murale, panneau — sans reprendre les photos
 * du fabricant. Dessin original SOS82, fond transparent.
 */

enum class DeviceArtKind { BATTERY, MICRO_INVERTER, SMART_METER, EVSE, PV_PANEL, GENERIC }

fun deviceArtKind(device: Device): DeviceArtKind = when {
    device.isBattery -> DeviceArtKind.BATTERY
    device.isEvse -> DeviceArtKind.EVSE
    device.isMeter -> DeviceArtKind.SMART_METER
    device.typeCode.equals("vm", true) || device.pvStrings.isNotEmpty() ->
        DeviceArtKind.MICRO_INVERTER
    else -> DeviceArtKind.GENERIC
}

private val BodyDark = Color(0xFF1B232E)
private val BodyDarkTop = Color(0xFF2A3542)
private val BodyEdge = Color(0xFF3D4C5E)
private val GlowGreen = Color(0xFF3DFF7A)
private val DeepGreen = Color(0xFF16A34A)
private val BrightGreen = Color(0xFF22C55E)
private val MeterWhite = Color(0xFFE8EDF2)
private val MeterShade = Color(0xFFC3CEDA)
private val DisplayDark = Color(0xFF0A1410)
private val Violet = Color(0xFFA78BFA)
private val PanelBlue = Color(0xFF1D4E89)
private val PanelCell = Color(0xFF2563EB)

@Composable
fun DeviceArt(
    kind: DeviceArtKind,
    modifier: Modifier = Modifier,
    socPercent: Double? = null,
    online: Boolean = true,
) {
    Canvas(modifier = modifier) {
        // Espace de dessin normalisé 120 × 90, mis à l'échelle du composant.
        val u = size.width / 120f
        val alpha = if (online) 1f else 0.45f
        fun x(v: Float) = v * u
        fun y(v: Float) = v * u
        fun rect(l: Float, t: Float, w: Float, h: Float, color: Color, r: Float = 0f) {
            drawRoundRect(
                color = color.copy(alpha = color.alpha * alpha),
                topLeft = Offset(x(l), y(t)),
                size = Size(x(w), y(h)),
                cornerRadius = CornerRadius(x(r), x(r)),
            )
        }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Color, w: Float) {
            drawLine(
                color = color.copy(alpha = color.alpha * alpha),
                start = Offset(x(x1), y(y1)),
                end = Offset(x(x2), y(y2)),
                strokeWidth = x(w),
                cap = StrokeCap.Round,
            )
        }
        fun poly(points: List<Pair<Float, Float>>, color: Color) {
            val path = Path().apply {
                moveTo(x(points[0].first), y(points[0].second))
                points.drop(1).forEach { lineTo(x(it.first), y(it.second)) }
                close()
            }
            drawPath(path, color.copy(alpha = color.alpha * alpha))
        }
        fun shadow(cx: Float, cy: Float, w: Float) {
            drawOval(
                color = Color.Black.copy(alpha = 0.35f * alpha),
                topLeft = Offset(x(cx - w / 2), y(cy - 3f)),
                size = Size(x(w), y(6f)),
            )
        }

        when (kind) {
            DeviceArtKind.BATTERY -> {
                shadow(60f, 82f, 84f)
                // Face supérieure et flanc droit (perspective légère).
                poly(
                    listOf(22f to 26f, 34f to 16f, 98f to 16f, 86f to 26f),
                    BodyDarkTop,
                )
                poly(
                    listOf(86f to 26f, 98f to 16f, 98f to 68f, 86f to 78f),
                    Color(0xFF141B24),
                )
                // Corps principal.
                rect(22f, 26f, 64f, 52f, BodyDark, r = 4f)
                drawRoundRect(
                    color = BodyEdge.copy(alpha = alpha),
                    topLeft = Offset(x(22f), y(26f)),
                    size = Size(x(64f), y(52f)),
                    cornerRadius = CornerRadius(x(4f), x(4f)),
                    style = Stroke(width = x(1.2f)),
                )
                // Bandeau lumineux vert : jauge de charge.
                rect(27f, 31f, 7f, 42f, Color(0xFF0E2A18), r = 3f)
                val soc = ((socPercent ?: 65.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
                val fillH = 42f * soc
                if (fillH > 1f) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(GlowGreen, DeepGreen),
                            startY = y(73f - fillH),
                            endY = y(73f),
                        ),
                        topLeft = Offset(x(27f), y(73f - fillH)),
                        size = Size(x(7f), y(fillH)),
                        cornerRadius = CornerRadius(x(3f), x(3f)),
                        alpha = alpha,
                    )
                    // Halo.
                    rect(25.5f, 73f - fillH, 10f, fillH, GlowGreen.copy(alpha = 0.18f), r = 4f)
                }
                // Écran et voyants.
                rect(42f, 33f, 26f, 11f, DisplayDark, r = 2f)
                for (i in 0..3) {
                    rect(45f + i * 5.5f, 36.5f, 3.6f, 4f, GlowGreen.copy(alpha = 0.85f), r = 0.8f)
                }
                drawCircle(
                    GlowGreen.copy(alpha = alpha),
                    radius = x(2.2f),
                    center = Offset(x(76f), y(38.5f)),
                )
                // Ouïes de ventilation.
                for (i in 0..3) {
                    line(42f, 52f + i * 5f, 78f, 52f + i * 5f, BodyEdge, 1.6f)
                }
                // Connecteurs du flanc.
                drawCircle(BodyEdge.copy(alpha = alpha), x(3f), Offset(x(92f), y(34f)))
                drawCircle(BodyEdge.copy(alpha = alpha), x(3f), Offset(x(92f), y(46f)))
                // Pieds.
                rect(28f, 78f, 10f, 3.5f, Color(0xFF0D1218), r = 1f)
                rect(70f, 78f, 10f, 3.5f, Color(0xFF0D1218), r = 1f)
            }

            DeviceArtKind.MICRO_INVERTER -> {
                shadow(60f, 80f, 76f)
                // Câbles latéraux.
                val cable = Path().apply {
                    moveTo(x(28f), y(52f))
                    cubicTo(x(14f), y(50f), x(10f), y(62f), x(4f), y(64f))
                }
                drawPath(
                    cable, Color(0xFF0D1218).copy(alpha = alpha),
                    style = Stroke(width = x(3f), cap = StrokeCap.Round),
                )
                val cable2 = Path().apply {
                    moveTo(x(92f), y(52f))
                    cubicTo(x(106f), y(50f), x(110f), y(62f), x(116f), y(64f))
                }
                drawPath(
                    cable2, Color(0xFF0D1218).copy(alpha = alpha),
                    style = Stroke(width = x(3f), cap = StrokeCap.Round),
                )
                // Poignée.
                drawRoundRect(
                    color = DeepGreen.copy(alpha = alpha),
                    topLeft = Offset(x(46f), y(14f)),
                    size = Size(x(28f), y(12f)),
                    cornerRadius = CornerRadius(x(5f), x(5f)),
                    style = Stroke(width = x(4f)),
                )
                // Corps vert aileté.
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(BrightGreen, DeepGreen),
                        startY = y(24f), endY = y(76f),
                    ),
                    topLeft = Offset(x(28f), y(24f)),
                    size = Size(x(64f), y(52f)),
                    cornerRadius = CornerRadius(x(6f), x(6f)),
                    alpha = alpha,
                )
                for (i in 0..7) {
                    val fx = 35f + i * 7.2f
                    line(fx, 30f, fx, 70f, Color(0xFF14532D).copy(alpha = 0.55f), 2.4f)
                    line(fx + 1.8f, 30f, fx + 1.8f, 70f, GlowGreen.copy(alpha = 0.35f), 1f)
                }
                // Plaque centrale et voyant.
                rect(47f, 42f, 26f, 16f, Color(0xFF0B2E1A), r = 3f)
                drawCircle(GlowGreen.copy(alpha = alpha), x(2.6f), Offset(x(60f), y(48f)))
                rect(52f, 53f, 16f, 2.2f, GlowGreen.copy(alpha = 0.7f), r = 1f)
            }

            DeviceArtKind.SMART_METER -> {
                shadow(60f, 84f, 52f)
                // Rail DIN.
                rect(24f, 44f, 72f, 5f, BodyEdge, r = 1f)
                // Corps blanc du module.
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(MeterWhite, MeterShade),
                        startX = x(42f), endX = x(78f),
                    ),
                    topLeft = Offset(x(42f), y(12f)),
                    size = Size(x(36f), y(66f)),
                    cornerRadius = CornerRadius(x(4f), x(4f)),
                    alpha = alpha,
                )
                // Capot supérieur et bornes.
                rect(42f, 12f, 36f, 10f, Color(0xFF9FB0C1), r = 4f)
                for (i in 0..2) {
                    drawCircle(
                        Color(0xFF5B6B7C).copy(alpha = alpha), x(3.2f),
                        Offset(x(50f + i * 10f), y(17f)),
                    )
                    line(48.5f + i * 10f, 17f, 51.5f + i * 10f, 17f, MeterWhite, 1.2f)
                }
                // Écran vert.
                rect(47f, 27f, 26f, 15f, DisplayDark, r = 2f)
                for (i in 0..3) {
                    rect(50f + i * 5.4f, 31f, 3.4f, 6f, GlowGreen.copy(alpha = 0.9f), r = 0.8f)
                }
                // Voyant et bouton.
                drawCircle(BrightGreen.copy(alpha = alpha), x(2.4f), Offset(x(51f), y(49f)))
                rect(58f, 46.5f, 12f, 5f, Color(0xFF9FB0C1), r = 2.5f)
                // Étiquette et bornes basses.
                rect(47f, 56f, 26f, 9f, Color.White.copy(alpha = 0.75f), r = 1.5f)
                line(50f, 59.5f, 70f, 59.5f, Color(0xFF7C8DA0), 1.4f)
                line(50f, 62.5f, 64f, 62.5f, Color(0xFF7C8DA0), 1.4f)
                for (i in 0..2) {
                    drawCircle(
                        Color(0xFF5B6B7C).copy(alpha = alpha), x(3f),
                        Offset(x(50f + i * 10f), y(72f)),
                    )
                }
            }

            DeviceArtKind.EVSE -> {
                shadow(56f, 82f, 70f)
                // Câble vers la prise.
                val cable = Path().apply {
                    moveTo(x(66f), y(58f))
                    cubicTo(x(88f), y(66f), x(92f), y(44f), x(104f), y(40f))
                }
                drawPath(
                    cable, Color(0xFF0D1218).copy(alpha = alpha),
                    style = Stroke(width = x(4f), cap = StrokeCap.Round),
                )
                // Prise.
                poly(
                    listOf(100f to 30f, 112f to 34f, 108f to 46f, 98f to 42f),
                    BodyDarkTop,
                )
                drawCircle(GlowGreen.copy(alpha = alpha), x(2.4f), Offset(x(104f), y(38f)))
                // Boîtier mural.
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(BodyDarkTop, BodyDark),
                        startY = y(14f), endY = y(78f),
                    ),
                    topLeft = Offset(x(30f), y(14f)),
                    size = Size(x(44f), y(64f)),
                    cornerRadius = CornerRadius(x(9f), x(9f)),
                    alpha = alpha,
                )
                drawRoundRect(
                    color = BodyEdge.copy(alpha = alpha),
                    topLeft = Offset(x(30f), y(14f)),
                    size = Size(x(44f), y(64f)),
                    cornerRadius = CornerRadius(x(9f), x(9f)),
                    style = Stroke(width = x(1.2f)),
                )
                // Anneau lumineux vert (voyant de charge).
                drawCircle(
                    GlowGreen.copy(alpha = 0.22f * alpha), x(13f), Offset(x(52f), y(36f)),
                )
                drawCircle(
                    GlowGreen.copy(alpha = alpha), x(10.5f), Offset(x(52f), y(36f)),
                    style = Stroke(width = x(3f)),
                )
                // Éclair central.
                poly(
                    listOf(
                        55f to 27f, 47f to 38f, 51.5f to 38f,
                        49f to 46f, 58f to 34.5f, 53.5f to 34.5f,
                    ),
                    Color.White,
                )
                // Molette de réglage en bas du boîtier.
                drawCircle(
                    Color(0xFF39434F).copy(alpha = alpha), x(8f), Offset(x(52f), y(62f)),
                )
                drawCircle(
                    BodyEdge.copy(alpha = alpha), x(8f), Offset(x(52f), y(62f)),
                    style = Stroke(width = x(1.4f)),
                )
                line(52f, 62f, 57f, 57.5f, GlowGreen, 2.2f)
                drawCircle(Color.White.copy(alpha = alpha), x(1.8f), Offset(x(52f), y(62f)))
                // Graduations autour de la molette.
                for (angle in listOf(-60f, -30f, 0f, 30f, 60f)) {
                    val rad = Math.toRadians((angle - 90f).toDouble())
                    val gx = 52f + 11.5f * kotlin.math.cos(rad).toFloat()
                    val gy = 62f + 11.5f * kotlin.math.sin(rad).toFloat()
                    drawCircle(BodyEdge.copy(alpha = alpha), x(1f), Offset(x(gx), y(gy)))
                }
            }

            DeviceArtKind.PV_PANEL -> {
                shadow(60f, 82f, 88f)
                // Pieds.
                line(38f, 66f, 32f, 80f, BodyEdge, 3f)
                line(84f, 66f, 90f, 80f, BodyEdge, 3f)
                // Panneau incliné (parallélogramme).
                poly(
                    listOf(16f to 58f, 34f to 20f, 104f to 20f, 86f to 58f),
                    PanelBlue,
                )
                // Cellules.
                for (row in 0..2) {
                    for (col in 0..4) {
                        val t = row / 3f
                        val topY = 23f + row * 11.5f
                        val shift = 15f * (1f - (topY - 20f) / 38f)
                        val cellX = 20f + shift * 0.55f + col * 13.4f
                        poly(
                            listOf(
                                cellX to topY + 9.5f,
                                cellX + 2.2f to topY,
                                cellX + 13f to topY,
                                cellX + 10.8f to topY + 9.5f,
                            ),
                            PanelCell.copy(alpha = 0.75f + 0.08f * ((row + col) % 3)),
                        )
                    }
                }
                // Cadre et reflet.
                val frame = Path().apply {
                    moveTo(x(16f), y(58f)); lineTo(x(34f), y(20f))
                    lineTo(x(104f), y(20f)); lineTo(x(86f), y(58f)); close()
                }
                drawPath(
                    frame, Color(0xFFB9C7D6).copy(alpha = alpha),
                    style = Stroke(width = x(2.2f)),
                )
                poly(
                    listOf(52f to 20f, 72f to 20f, 48f to 58f, 34f to 58f),
                    Color.White.copy(alpha = 0.10f),
                )
            }

            DeviceArtKind.GENERIC -> {
                shadow(60f, 80f, 72f)
                poly(listOf(30f to 30f, 40f to 20f, 94f to 20f, 84f to 30f), BodyDarkTop)
                poly(listOf(84f to 30f, 94f to 20f, 94f to 66f, 84f to 76f), Color(0xFF141B24))
                rect(30f, 30f, 54f, 46f, BodyDark, r = 5f)
                drawCircle(
                    Color(0xFF22D3EE).copy(alpha = alpha), x(11f), Offset(x(57f), y(50f)),
                    style = Stroke(width = x(3f)),
                )
                line(57f, 50f, 63f, 43f, Color(0xFF22D3EE), 2.6f)
                drawCircle(Color.White.copy(alpha = alpha), x(2.2f), Offset(x(57f), y(50f)))
                rect(44f, 67f, 26f, 2.6f, BodyEdge, r = 1.3f)
            }
        }
    }
}
