package com.aether.hifi.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Hairline icon set drawn in code so the app needs no icon-library dependency. Tint is applied by the caller. */
object AetherIcons {
    private fun stroked(name: String, build: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.6f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = build,
        ).build()

    val Home: ImageVector by lazy {
        stroked("Home") {
            moveTo(4f, 11f); lineTo(12f, 4f); lineTo(20f, 11f)
            moveTo(6f, 9.5f); verticalLineTo(20f); horizontalLineTo(18f); verticalLineTo(9.5f)
        }
    }
    val Library: ImageVector by lazy {
        stroked("Library") {
            moveTo(5f, 5f); verticalLineTo(19f)
            moveTo(10f, 5f); verticalLineTo(19f)
            moveTo(15.5f, 6.5f); lineTo(19.5f, 18.5f)
        }
    }
    val Player: ImageVector by lazy {
        stroked("Player") { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }
    }
    val Lab: ImageVector by lazy {
        stroked("Lab") {
            moveTo(4f, 20f); horizontalLineTo(20f)
            moveTo(6f, 17f); verticalLineTo(12f)
            moveTo(10f, 17f); verticalLineTo(6f)
            moveTo(14f, 17f); verticalLineTo(10f)
            moveTo(18f, 17f); verticalLineTo(8f)
        }
    }
    val Dac: ImageVector by lazy {
        stroked("Dac") {
            moveTo(7f, 9f); horizontalLineTo(17f); verticalLineTo(15f); horizontalLineTo(7f); close()
            moveTo(12f, 15f); verticalLineTo(20f)
            moveTo(9.5f, 4f); verticalLineTo(9f)
            moveTo(14.5f, 4f); verticalLineTo(9f)
        }
    }
    val Settings: ImageVector by lazy {
        stroked("Settings") {
            moveTo(4f, 7f); horizontalLineTo(20f)
            moveTo(4f, 12f); horizontalLineTo(20f)
            moveTo(4f, 17f); horizontalLineTo(20f)
            moveTo(9f, 4.5f); verticalLineTo(9.5f)
            moveTo(15f, 9.5f); verticalLineTo(14.5f)
            moveTo(8f, 14.5f); verticalLineTo(19.5f)
        }
    }
    val Profile: ImageVector by lazy {
        stroked("Profile") {
            moveTo(15.2f, 8f)
            curveTo(15.2f, 9.77f, 13.77f, 11.2f, 12f, 11.2f)
            curveTo(10.23f, 11.2f, 8.8f, 9.77f, 8.8f, 8f)
            curveTo(8.8f, 6.23f, 10.23f, 4.8f, 12f, 4.8f)
            curveTo(13.77f, 4.8f, 15.2f, 6.23f, 15.2f, 8f)
            close()
            moveTo(5f, 19f)
            curveTo(5f, 15.5f, 8f, 14f, 12f, 14f)
            curveTo(16f, 14f, 19f, 15.5f, 19f, 19f)
        }
    }
    val Back: ImageVector by lazy {
        stroked("Back") { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
    }
    val Up: ImageVector by lazy {
        stroked("Up") { moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f) }
    }
    val Down: ImageVector by lazy {
        stroked("Down") { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
    }
    val Search: ImageVector by lazy {
        stroked("Search") {
            moveTo(16f, 10.5f)
            curveTo(16f, 13.54f, 13.54f, 16f, 10.5f, 16f)
            curveTo(7.46f, 16f, 5f, 13.54f, 5f, 10.5f)
            curveTo(5f, 7.46f, 7.46f, 5f, 10.5f, 5f)
            curveTo(13.54f, 5f, 16f, 7.46f, 16f, 10.5f)
            close()
            moveTo(14.5f, 14.5f); lineTo(19.5f, 19.5f)
        }
    }
    val Close: ImageVector by lazy {
        stroked("Close") {
            moveTo(6f, 6f); lineTo(18f, 18f)
            moveTo(18f, 6f); lineTo(6f, 18f)
        }
    }
    val Folder: ImageVector by lazy {
        stroked("Folder") {
            moveTo(4f, 7f); horizontalLineTo(9.5f); lineTo(11.5f, 9f); horizontalLineTo(20f)
            verticalLineTo(18f); horizontalLineTo(4f); close()
        }
    }
    val Pause: ImageVector by lazy {
        stroked("Pause") {
            moveTo(9f, 5f); verticalLineTo(19f)
            moveTo(15f, 5f); verticalLineTo(19f)
        }
    }
    val Next: ImageVector by lazy {
        stroked("Next") {
            moveTo(6f, 5f); lineTo(15f, 12f); lineTo(6f, 19f); close()
            moveTo(18f, 5f); verticalLineTo(19f)
        }
    }
    val Previous: ImageVector by lazy {
        stroked("Previous") {
            moveTo(18f, 5f); lineTo(9f, 12f); lineTo(18f, 19f); close()
            moveTo(6f, 5f); verticalLineTo(19f)
        }
    }
    val Shuffle: ImageVector by lazy {
        stroked("Shuffle") {
            moveTo(4f, 7f); horizontalLineTo(8f); lineTo(16f, 17f); horizontalLineTo(20f)
            moveTo(4f, 17f); horizontalLineTo(8f); lineTo(10.5f, 13.8f)
            moveTo(13.5f, 10.2f); lineTo(16f, 7f); horizontalLineTo(20f)
            moveTo(18f, 5f); lineTo(20f, 7f); lineTo(18f, 9f)
            moveTo(18f, 15f); lineTo(20f, 17f); lineTo(18f, 19f)
        }
    }
    val Repeat: ImageVector by lazy {
        stroked("Repeat") {
            moveTo(5f, 11f); verticalLineTo(9f)
            curveTo(5f, 7.9f, 5.9f, 7f, 7f, 7f); horizontalLineTo(18f)
            moveTo(16f, 5f); lineTo(18f, 7f); lineTo(16f, 9f)
            moveTo(19f, 13f); verticalLineTo(15f)
            curveTo(19f, 16.1f, 18.1f, 17f, 17f, 17f); horizontalLineTo(6f)
            moveTo(8f, 15f); lineTo(6f, 17f); lineTo(8f, 19f)
        }
    }
    val Queue: ImageVector by lazy {
        stroked("Queue") {
            moveTo(4f, 7f); horizontalLineTo(15f)
            moveTo(4f, 12f); horizontalLineTo(15f)
            moveTo(4f, 17f); horizontalLineTo(11f)
            moveTo(16f, 13f); lineTo(21f, 16.5f); lineTo(16f, 20f); close()
        }
    }
    val Info: ImageVector by lazy {
        stroked("Info") {
            moveTo(20f, 12f)
            curveTo(20f, 16.42f, 16.42f, 20f, 12f, 20f)
            curveTo(7.58f, 20f, 4f, 16.42f, 4f, 12f)
            curveTo(4f, 7.58f, 7.58f, 4f, 12f, 4f)
            curveTo(16.42f, 4f, 20f, 7.58f, 20f, 12f)
            close()
            moveTo(12f, 11f); verticalLineTo(16f)
            moveTo(12f, 8f); verticalLineTo(8.2f)
        }
    }
    val Heart: ImageVector by lazy {
        stroked("Heart") { heartPath() }
    }
    val HeartFilled: ImageVector by lazy {
        ImageVector.Builder("HeartFilled", 24.dp, 24.dp, 24f, 24f).path(
            fill = SolidColor(Color.Black),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.6f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = { heartPath() },
        ).build()
    }

    private fun PathBuilder.heartPath() {
        moveTo(12f, 20f)
        curveTo(5f, 15f, 3f, 11f, 3f, 8.5f)
        curveTo(3f, 6f, 5f, 4.5f, 7.2f, 4.5f)
        curveTo(9.2f, 4.5f, 11f, 5.6f, 12f, 7.5f)
        curveTo(13f, 5.6f, 14.8f, 4.5f, 16.8f, 4.5f)
        curveTo(19f, 4.5f, 21f, 6f, 21f, 8.5f)
        curveTo(21f, 11f, 19f, 15f, 12f, 20f)
        close()
    }
    val PlaylistAdd: ImageVector by lazy {
        stroked("PlaylistAdd") {
            moveTo(4f, 7f); horizontalLineTo(14f)
            moveTo(4f, 12f); horizontalLineTo(14f)
            moveTo(4f, 17f); horizontalLineTo(10f)
            moveTo(17f, 12.5f); verticalLineTo(19.5f)
            moveTo(13.5f, 16f); horizontalLineTo(20.5f)
        }
    }
    val Timer: ImageVector by lazy {
        stroked("Timer") {
            moveTo(19.5f, 13f)
            curveTo(19.5f, 17.14f, 16.14f, 20.5f, 12f, 20.5f)
            curveTo(7.86f, 20.5f, 4.5f, 17.14f, 4.5f, 13f)
            curveTo(4.5f, 8.86f, 7.86f, 5.5f, 12f, 5.5f)
            curveTo(16.14f, 5.5f, 19.5f, 8.86f, 19.5f, 13f)
            close()
            moveTo(12f, 13f); lineTo(12f, 9.5f)
            moveTo(12f, 13f); lineTo(14.5f, 14.5f)
            moveTo(10f, 2.5f); horizontalLineTo(14f)
        }
    }
}
