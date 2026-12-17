package com.lihuan.bili.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * A few icons Material does not have (or whose shape looks nothing like Bilibili).
 * All of them use the same 24 viewport and 1.8 stroke language as the Outlined set.
 */
object BiliIcons {

    /** Coin: one circle with a letter B inside. */
    val Coin: ImageVector by lazy {
        ImageVector.Builder(
            name = "BiliCoin",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
                moveTo(12f, 3.2f)
                arcTo(8.8f, 8.8f, 0f, true, true, 12f, 20.8f)
                arcTo(8.8f, 8.8f, 0f, true, true, 12f, 3.2f)
            }
            path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
                moveTo(8.6f, 7.2f)
                lineTo(8.6f, 16.8f)
            }
            path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
                moveTo(8.6f, 7.2f)
                arcTo(2.6f, 2.6f, 0f, false, true, 12.6f, 11.9f)
                arcTo(2.9f, 2.9f, 0f, false, true, 8.6f, 16.8f)
            }
        }.build()
    }
}
