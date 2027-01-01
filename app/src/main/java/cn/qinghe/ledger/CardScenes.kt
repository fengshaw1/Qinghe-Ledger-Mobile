package cn.qinghe.ledger

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale

internal data class CardScene(val key: String, val name: String)

internal val cardScenes = listOf(
    CardScene("landscape", "山水"),
    CardScene("coast", "海岸"),
    CardScene("starry", "星河"),
    CardScene("forest", "森林"),
    CardScene("dunes", "沙丘"),
    CardScene("minimal", "极简")
)

internal fun cardSceneName(key: String): String =
    cardScenes.firstOrNull { it.key == key }?.name ?: cardScenes.first().name

internal fun DrawScope.drawCardScene(scene: String, accent: Color, background: Color) {
    scale(size.width / 360f, size.height / 160f, Offset.Zero) {
        when (scene) {
            "coast" -> drawCoast(accent, background)
            "starry" -> drawStarry(accent, background)
            "forest" -> drawForest(accent, background)
            "dunes" -> drawDunes(accent, background)
            "minimal" -> drawMinimal(accent)
            else -> drawLandscape(accent, background)
        }
    }
}

private fun DrawScope.ridge(color: Color, vararg points: Float) {
    val path = Path().apply {
        moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) {
            val x = points[i]
            val y = points[i + 1]
            val span = (x - points[i - 2]) / 3f
            cubicTo(points[i - 2] + span, points[i - 1], x - span, y, x, y)
        }
        lineTo(365f, 166f)
        lineTo(points[0], 166f)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.cloudLine(x: Float, y: Float, width: Float, alpha: Float) {
    drawLine(
        Color.White.copy(alpha),
        Offset(x, y),
        Offset(x + width, y),
        2f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawLandscape(accent: Color, background: Color) {
    fun grove(x: Float, y: Float, opacity: Float) {
        val shade = accent.copy(opacity)
        drawPath(Path().apply {
            moveTo(x - 74, 166f)
            cubicTo(x - 28, y + 29, x - 21, y + 6, x, y)
            lineTo(365f, y - (365 - x) * .3f)
            lineTo(365f, 166f)
            close()
        }, shade)
        repeat(11) { i ->
            val pos = x + (360 - x) * i / 10
            val h = (12 + i * 1.6f) * (1 + i * 7 % 5 * .14f)
            val bottom = y - (pos - x) * .3f + 2
            drawPath(Path().apply {
                moveTo(pos, bottom - h)
                for (n in 1..3) {
                    val level = bottom - h * (3 - n) * .26f
                    lineTo(pos - h * .08f * n, level)
                    lineTo(pos - h * .033f * n, level - h * .05f)
                }
                for (n in 3 downTo 1) {
                    val level = bottom - h * (3 - n) * .26f
                    lineTo(pos + h * .08f * n, level)
                    lineTo(pos + h * .033f * (n - 1), level - h * .26f)
                }
                close()
            }, shade)
        }
    }

    drawCircle(Color(0xffffc46b), 19f, Offset(280f, 40f))
    cloudLine(304f, 25f, 34f, .8f)
    cloudLine(231f, 38f, 34f, .8f)
    ridge(accent.copy(.12f), 120f, 94f, 200f, 64f, 236f, 50f, 286f, 75f, 338f, 37f, 364f, 40f)
    ridge(accent.copy(.14f), 130f, 94f, 204f, 74f, 254f, 64f, 282f, 76f, 358f, 55f)
    ridge(accent.copy(.14f), 140f, 97f, 191f, 74f, 257f, 83f, 356f, 63f)
    drawRect(background.copy(.62f), Offset(0f, 92f), Size(360f, 68f))
    repeat(7) { i ->
        val x = 233f + i * 29 % 64
        drawLine(Color.White.copy(.6f), Offset(x, 96f + i * 5), Offset(x + 32, 96f + i * 5), 1.5f)
    }
    grove(312f, 97f, .31f)
    grove(276f, 140f, .48f)
    grove(316f, 150f, .70f)
    drawPath(Path().apply { moveTo(260f, 109f); lineTo(271f, 91f); lineTo(271f, 109f); close() }, Color.White)
    drawPath(Path().apply { moveTo(274f, 109f); lineTo(274f, 96f); lineTo(281f, 109f); close() }, Color(0xffffba5b))
    drawLine(accent, Offset(257f, 112f), Offset(282f, 112f), 3f)
}

private fun DrawScope.drawCoast(accent: Color, background: Color) {
    drawCircle(Color(0xffffc46b).copy(.12f), 33f, Offset(287f, 43f))
    drawCircle(Color(0xffffc46b), 18f, Offset(287f, 43f))
    cloudLine(228f, 28f, 40f, .72f)
    cloudLine(306f, 29f, 28f, .55f)
    cloudLine(320f, 41f, 33f, .68f)

    ridge(accent.copy(.13f), 182f, 105f, 233f, 91f, 279f, 101f, 327f, 83f, 365f, 91f)
    ridge(accent.copy(.19f), 222f, 111f, 269f, 100f, 307f, 106f, 365f, 94f)
    drawRect(background.copy(.48f), Offset(0f, 104f), Size(360f, 56f))
    drawRect(accent.copy(.06f), Offset(0f, 112f), Size(360f, 48f))

    repeat(8) { i ->
        val y = 112f + i * 6f
        val x = 211f + (i * 37 % 91)
        val width = 32f + i * 5 % 25
        drawLine(
            Color.White.copy(.50f - i * .025f),
            Offset(x, y),
            Offset(x + width, y),
            1.35f,
            cap = StrokeCap.Round
        )
    }
    drawLine(accent.copy(.24f), Offset(231f, 127f), Offset(270f, 127f), 1.2f, cap = StrokeCap.Round)
    drawLine(accent.copy(.20f), Offset(292f, 139f), Offset(344f, 139f), 1.2f, cap = StrokeCap.Round)

    drawPath(Path().apply { moveTo(277f, 113f); lineTo(277f, 94f); lineTo(264f, 113f); close() }, Color.White)
    drawPath(Path().apply { moveTo(280f, 113f); lineTo(280f, 100f); lineTo(290f, 113f); close() }, Color(0xffffba5b))
    drawLine(accent.copy(.72f), Offset(259f, 116f), Offset(293f, 116f), 3f, cap = StrokeCap.Round)
}

private fun DrawScope.drawStarry(accent: Color, background: Color) {
    drawRect(
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.34f to Color(0xff102b3b).copy(.18f),
            1f to Color(0xff071d2b).copy(.64f),
            startX = 0f,
            endX = 360f
        ),
        Offset.Zero,
        Size(360f, 160f)
    )

    val stars = listOf(
        214f to 29f, 237f to 53f, 258f to 22f, 278f to 68f, 306f to 25f,
        329f to 48f, 345f to 31f, 317f to 70f, 251f to 77f, 341f to 78f
    )
    stars.forEachIndexed { i, (x, y) ->
        drawCircle(
            Color(0xfffff1c9).copy(.58f + (i % 3) * .13f),
            if (i % 4 == 0) 1.9f else 1.15f,
            Offset(x, y)
        )
    }
    drawLine(Color.White.copy(.75f), Offset(306f, 25f), Offset(306f, 35f), 1f, cap = StrokeCap.Round)
    drawLine(Color.White.copy(.75f), Offset(301f, 30f), Offset(311f, 30f), 1f, cap = StrokeCap.Round)

    drawCircle(Color(0xffffe6ac).copy(.13f), 29f, Offset(290f, 42f))
    drawCircle(Color(0xffffe7b0), 17f, Offset(290f, 42f))
    drawCircle(Color(0xffd2af72).copy(.26f), 3.2f, Offset(284f, 38f))
    drawCircle(Color(0xffd2af72).copy(.20f), 2.1f, Offset(296f, 47f))

    ridge(Color(0xff0b2635).copy(.42f), 178f, 126f, 228f, 102f, 272f, 111f, 320f, 94f, 366f, 102f)
    ridge(accent.copy(.34f), 190f, 139f, 242f, 116f, 294f, 125f, 365f, 105f)
    repeat(5) { i ->
        val y = 133f + i * 5f
        drawLine(
            Color.White.copy(.26f - i * .03f),
            Offset(226f + i * 8f, y),
            Offset(314f + i * 7f, y),
            1.2f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawForest(accent: Color, background: Color) {
    fun pine(x: Float, bottom: Float, height: Float, color: Color) {
        drawLine(color, Offset(x, bottom), Offset(x, bottom - height * .18f), 1.8f, cap = StrokeCap.Round)
        drawPath(Path().apply {
            moveTo(x, bottom - height)
            lineTo(x - height * .17f, bottom - height * .57f)
            lineTo(x - height * .07f, bottom - height * .57f)
            lineTo(x - height * .24f, bottom - height * .27f)
            lineTo(x - height * .10f, bottom - height * .27f)
            lineTo(x - height * .29f, bottom)
            lineTo(x + height * .29f, bottom)
            lineTo(x + height * .10f, bottom - height * .27f)
            lineTo(x + height * .24f, bottom - height * .27f)
            lineTo(x + height * .07f, bottom - height * .57f)
            lineTo(x + height * .17f, bottom - height * .57f)
            close()
        }, color)
    }

    drawCircle(Color(0xffffd27a).copy(.12f), 31f, Offset(296f, 37f))
    drawCircle(Color(0xffffd27a), 18f, Offset(296f, 37f))
    cloudLine(213f, 51f, 48f, .46f)
    cloudLine(250f, 67f, 55f, .38f)
    cloudLine(304f, 57f, 36f, .42f)

    ridge(accent.copy(.10f), 176f, 103f, 221f, 82f, 260f, 94f, 306f, 71f, 365f, 88f)
    ridge(accent.copy(.15f), 180f, 120f, 231f, 96f, 277f, 108f, 331f, 88f, 366f, 96f)
    drawRect(background.copy(.34f), Offset(0f, 86f), Size(360f, 74f))

    listOf(
        Triple(224f, 163f, 59f), Triple(249f, 164f, 77f), Triple(271f, 163f, 67f),
        Triple(299f, 165f, 91f), Triple(326f, 164f, 72f), Triple(348f, 164f, 83f)
    ).forEachIndexed { i, (x, bottom, height) ->
        pine(x, bottom, height, accent.copy(.24f + i * .055f))
    }
    listOf(Triple(239f, 166f, 51f), Triple(286f, 166f, 64f), Triple(337f, 166f, 57f)).forEach { (x, bottom, height) ->
        pine(x, bottom, height, accent.copy(.62f))
    }
    repeat(4) { i ->
        val y = 108f + i * 9f
        drawLine(
            Color.White.copy(.30f - i * .05f),
            Offset(204f + i * 10f, y),
            Offset(334f + i * 5f, y),
            1.2f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawDunes(accent: Color, background: Color) {
    drawRect(
        Brush.horizontalGradient(
            0f to Color.Transparent,
            0.48f to Color(0xffffc46b).copy(.07f),
            1f to Color(0xffffc46b).copy(.17f),
            startX = 0f,
            endX = 360f
        ),
        Offset.Zero,
        Size(360f, 160f)
    )
    drawCircle(Color(0xffffc46b).copy(.13f), 34f, Offset(289f, 40f))
    drawCircle(Color(0xffffc46b), 18.5f, Offset(289f, 40f))

    fun bird(x: Float, y: Float, size: Float, alpha: Float) {
        drawPath(Path().apply {
            moveTo(x - size, y + size * .18f)
            quadraticTo(x - size * .42f, y - size * .42f, x, y)
            quadraticTo(x + size * .42f, y - size * .42f, x + size, y + size * .18f)
        }, accent.copy(alpha), style = Stroke(1.5f, cap = StrokeCap.Round))
    }
    bird(230f, 42f, 7f, .34f)
    bird(247f, 34f, 5.5f, .28f)
    bird(335f, 48f, 4.5f, .30f)

    ridge(Color(0xffe3ad62).copy(.18f), 172f, 105f, 220f, 81f, 271f, 99f, 316f, 82f, 366f, 94f)
    ridge(Color(0xffd99b52).copy(.25f), 184f, 128f, 239f, 97f, 288f, 113f, 340f, 97f, 366f, 104f)
    ridge(accent.copy(.35f), 202f, 154f, 250f, 121f, 300f, 138f, 346f, 115f, 368f, 121f)

    drawPath(Path().apply {
        moveTo(208f, 145f)
        cubicTo(244f, 118f, 276f, 139f, 311f, 146f)
        cubicTo(333f, 150f, 349f, 146f, 360f, 140f)
    }, Color.White.copy(.24f), style = Stroke(1.8f, cap = StrokeCap.Round))
    drawLine(Color.White.copy(.20f), Offset(228f, 113f), Offset(292f, 103f), 1.3f, cap = StrokeCap.Round)
    drawLine(Color.White.copy(.18f), Offset(288f, 127f), Offset(346f, 117f), 1.3f, cap = StrokeCap.Round)
}

private fun DrawScope.drawMinimal(accent: Color) {
    drawRect(
        Brush.linearGradient(
            colors = listOf(Color.Transparent, accent.copy(.10f)),
            start = Offset(108f, 0f),
            end = Offset(360f, 160f)
        ),
        Offset.Zero,
        Size(360f, 160f)
    )
    drawCircle(accent.copy(.08f), 82f, Offset(344f, 30f))
    drawCircle(accent.copy(.10f), 58f, Offset(303f, 91f))
    drawCircle(Color.White.copy(.48f), 27f, Offset(265f, 44f))
    drawArc(
        color = accent.copy(.30f),
        startAngle = 205f,
        sweepAngle = 255f,
        useCenter = false,
        topLeft = Offset(222f, 20f),
        size = Size(143f, 143f),
        style = Stroke(width = 2.2f, cap = StrokeCap.Round)
    )
    drawArc(
        color = Color.White.copy(.58f),
        startAngle = 205f,
        sweepAngle = 175f,
        useCenter = false,
        topLeft = Offset(242f, 40f),
        size = Size(103f, 103f),
        style = Stroke(width = 1.6f, cap = StrokeCap.Round)
    )
    drawLine(accent.copy(.24f), Offset(216f, 126f), Offset(331f, 78f), 2f, cap = StrokeCap.Round)
    listOf(
        Triple(228f, 91f, 3.2f), Triple(312f, 129f, 4.2f), Triple(340f, 78f, 2.6f)
    ).forEach { (x, y, r) -> drawCircle(accent.copy(.30f), r, Offset(x, y)) }
}
