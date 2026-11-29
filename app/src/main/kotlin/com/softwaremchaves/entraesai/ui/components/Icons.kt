package com.softwaremchaves.entraesai.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Ícones de traço do protótipo (viewBox 24×24). A cor vem do `tint` do Icon. */
private fun strokeIcon(name: String, strokeWidth: Float, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach {
            addPath(
                pathData = addPathNodes(it),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

object AppIcons {
    val Month = strokeIcon("mes", 1.8f, "M5.5 5h13a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M3.5 10h17M8 3v4M16 3v4")
    val Add = strokeIcon("lancar", 1.8f, "M12 5v14M5 12h14")
    val Projection = strokeIcon("projecao", 1.8f, "M5 20v-6M12 20V6M19 20v-10")
    val Plan = strokeIcon("plano", 1.8f, "M5 7h14M5 12h14M5 17h9")
    val Check = strokeIcon("check", 3f, "M5 12.5l4.5 4.5L19 7.5")
    val Chevron = strokeIcon("chev", 2f, "M6 9l6 6 6-6")
    /** Traço: conta dispensada no mês. */
    val Skip = strokeIcon("skip", 3f, "M7 12h10")
}
