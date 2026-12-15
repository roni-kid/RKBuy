package com.rkbuy.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Crisp 24x24 vector icons for RK Buy (no emoji icons, zero heavy icon-pack APK bloat).
 * Every state (Running, PIN Needed, Confirmed/Complete, Failed, Unconfirmed, Dry Run) has its own
 * distinct icon so color is always paired with shape and words (Section 14 UI rules).
 */
object RKBuyIcons {

    private inline fun strokeIcon(
        name: String,
        strokeWidth: Float = 2f,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.strokePath(
        strokeWidth: Float = 2f,
        pathBuilder: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
    ) {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
            pathBuilder = pathBuilder,
        )
    }

    val Home: ImageVector by lazy {
        strokeIcon("Home") {
            strokePath {
                moveTo(3f, 10.5f)
                lineTo(12f, 3f)
                lineTo(21f, 10.5f)
                verticalLineTo(20f)
                arcTo(1f, 1f, 0f, false, true, 20f, 21f)
                horizontalLineTo(15f)
                verticalLineTo(14.5f)
                horizontalLineTo(9f)
                verticalLineTo(21f)
                horizontalLineTo(4f)
                arcTo(1f, 1f, 0f, false, true, 3f, 20f)
                close()
            }
        }
    }

    val History: ImageVector by lazy {
        strokeIcon("History") {
            strokePath {
                moveTo(3f, 12f)
                arcTo(9f, 9f, 0f, true, false, 6f, 5.3f)
                lineTo(3f, 8f)
            }
            strokePath {
                moveTo(3f, 3.5f)
                verticalLineTo(8f)
                horizontalLineTo(7.5f)
            }
            strokePath {
                moveTo(12f, 7.5f)
                verticalLineTo(12f)
                lineTo(15.5f, 14f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            strokePath {
                moveTo(4f, 6f)
                horizontalLineTo(20f)
                moveTo(4f, 12f)
                horizontalLineTo(20f)
                moveTo(4f, 18f)
                horizontalLineTo(20f)
            }
            strokePath {
                moveTo(9f, 4f)
                verticalLineTo(8f)
                moveTo(15f, 10f)
                verticalLineTo(14f)
                moveTo(10f, 16f)
                verticalLineTo(20f)
            }
        }
    }

    val Sun: ImageVector by lazy {
        strokeIcon("Sun") {
            strokePath {
                moveTo(12f, 8f)
                arcTo(4f, 4f, 0f, true, true, 11.99f, 8f)
                close()
            }
            strokePath {
                moveTo(12f, 2f); verticalLineTo(4f)
                moveTo(12f, 20f); verticalLineTo(22f)
                moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
                moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
                moveTo(2f, 12f); horizontalLineTo(4f)
                moveTo(20f, 12f); horizontalLineTo(22f)
                moveTo(4.93f, 19.07f); lineTo(6.34f, 17.66f)
                moveTo(17.66f, 6.34f); lineTo(19.07f, 4.93f)
            }
        }
    }

    val Moon: ImageVector by lazy {
        strokeIcon("Moon") {
            strokePath {
                moveTo(20.5f, 14.5f)
                arcTo(8.5f, 8.5f, 0f, false, true, 9.5f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, false, 20.5f, 14.5f)
                close()
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        strokeIcon("ArrowBack") {
            strokePath {
                moveTo(19f, 12f)
                horizontalLineTo(5f)
                moveTo(11f, 6f)
                lineTo(5f, 12f)
                lineTo(11f, 18f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            strokePath {
                moveTo(9f, 6f)
                lineTo(15f, 12f)
                lineTo(9f, 18f)
            }
        }
    }

    val ChevronDown: ImageVector by lazy {
        strokeIcon("ChevronDown") {
            strokePath {
                moveTo(6f, 9f)
                lineTo(12f, 15f)
                lineTo(18f, 9f)
            }
        }
    }

    val ChevronUp: ImageVector by lazy {
        strokeIcon("ChevronUp") {
            strokePath {
                moveTo(6f, 15f)
                lineTo(12f, 9f)
                lineTo(18f, 15f)
            }
        }
    }

    /** Confirmed / Complete icon: circle with checkmark. */
    val CheckCircle: ImageVector by lazy {
        strokeIcon("CheckCircle") {
            strokePath {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, true, true, 11.99f, 3f)
                close()
            }
            strokePath {
                moveTo(8.2f, 12.3f)
                lineTo(10.8f, 14.9f)
                lineTo(16f, 9.5f)
            }
        }
    }

    /** Failed icon: circle with X cross. */
    val ErrorCircle: ImageVector by lazy {
        strokeIcon("ErrorCircle") {
            strokePath {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, true, true, 11.99f, 3f)
                close()
            }
            strokePath {
                moveTo(9.2f, 9.2f); lineTo(14.8f, 14.8f)
                moveTo(14.8f, 9.2f); lineTo(9.2f, 14.8f)
            }
        }
    }

    /**
     * Distinct 5th-state Unconfirmed icon (Section 14: "History gives it its own icon"):
     * Shield with question mark (`?`) — visually distinct from both Failed (X) and PIN Needed (Key).
     */
    val UnconfirmedShield: ImageVector by lazy {
        strokeIcon("UnconfirmedShield") {
            strokePath {
                moveTo(12f, 2.5f)
                lineTo(19.5f, 5.5f)
                verticalLineTo(11.5f)
                curveTo(19.5f, 16.5f, 16.2f, 19.8f, 12f, 21.5f)
                curveTo(7.8f, 19.8f, 4.5f, 16.5f, 4.5f, 11.5f)
                verticalLineTo(5.5f)
                close()
            }
            strokePath {
                moveTo(9.8f, 9.5f)
                arcTo(2.2f, 2.2f, 0f, true, true, 13.4f, 11.2f)
                curveTo(12.6f, 11.8f, 12f, 12.3f, 12f, 13.5f)
            }
            strokePath(strokeWidth = 2.4f) {
                moveTo(12f, 16.8f)
                lineTo(12.01f, 16.8f)
            }
        }
    }

    /** PIN Needed icon: key silhouette for system USSD PIN prompt banner. */
    val PinKey: ImageVector by lazy {
        strokeIcon("PinKey") {
            strokePath {
                moveTo(8.5f, 10f)
                arcTo(4.5f, 4.5f, 0f, true, true, 8.49f, 10f)
                close()
            }
            strokePath {
                moveTo(12.5f, 13.5f)
                lineTo(20.5f, 13.5f)
                verticalLineTo(17.5f)
                moveTo(17f, 13.5f)
                verticalLineTo(16.5f)
            }
        }
    }

    /** Active Running / Dialing bolt icon. */
    val Bolt: ImageVector by lazy {
        strokeIcon("Bolt") {
            strokePath {
                moveTo(13f, 2.5f)
                lineTo(4.5f, 13.5f)
                horizontalLineTo(11.5f)
                lineTo(10.5f, 21.5f)
                lineTo(19.5f, 10.5f)
                horizontalLineTo(12.5f)
                close()
            }
        }
    }

    /** Dry run preview eye icon. */
    val DryRunEye: ImageVector by lazy {
        strokeIcon("DryRunEye") {
            strokePath {
                moveTo(2.2f, 12f)
                curveTo(4.5f, 7.2f, 8.1f, 5f, 12f, 5f)
                curveTo(15.9f, 5f, 19.5f, 7.2f, 21.8f, 12f)
                curveTo(19.5f, 16.8f, 15.9f, 19f, 12f, 19f)
                curveTo(8.1f, 19f, 4.5f, 16.8f, 2.2f, 12f)
                close()
            }
            strokePath {
                moveTo(12f, 9.2f)
                arcTo(2.8f, 2.8f, 0f, true, true, 11.99f, 9.2f)
                close()
            }
        }
    }

    /** Stop square-in-octagon icon for always-visible Stop button. */
    val StopOctagon: ImageVector by lazy {
        strokeIcon("StopOctagon") {
            strokePath {
                moveTo(8f, 2.5f)
                horizontalLineTo(16f)
                lineTo(21.5f, 8f)
                verticalLineTo(16f)
                lineTo(16f, 21.5f)
                horizontalLineTo(8f)
                lineTo(2.5f, 16f)
                verticalLineTo(8f)
                close()
            }
            strokePath {
                moveTo(9.2f, 9.2f)
                horizontalLineTo(14.8f)
                verticalLineTo(14.8f)
                horizontalLineTo(9.2f)
                close()
            }
        }
    }

    val SimCard: ImageVector by lazy {
        strokeIcon("SimCard") {
            strokePath {
                moveTo(6f, 3f)
                horizontalLineTo(14f)
                lineTo(19f, 8f)
                verticalLineTo(19.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 17.5f, 21f)
                horizontalLineTo(6.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 5f, 19.5f)
                verticalLineTo(4.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 6.5f, 3f)
                close()
            }
            strokePath {
                moveTo(9f, 12f)
                horizontalLineTo(15f)
                verticalLineTo(17f)
                horizontalLineTo(9f)
                close()
            }
        }
    }

    val WarningTriangle: ImageVector by lazy {
        strokeIcon("WarningTriangle") {
            strokePath {
                moveTo(12f, 3.5f)
                lineTo(21.2f, 19.5f)
                horizontalLineTo(2.8f)
                close()
            }
            strokePath {
                moveTo(12f, 9.5f)
                verticalLineTo(13.8f)
            }
            strokePath(strokeWidth = 2.4f) {
                moveTo(12f, 16.8f)
                lineTo(12.01f, 16.8f)
            }
        }
    }

    val Copy: ImageVector by lazy {
        strokeIcon("Copy") {
            strokePath {
                moveTo(9f, 9f)
                horizontalLineTo(19f)
                verticalLineTo(20f)
                horizontalLineTo(9f)
                close()
            }
            strokePath {
                moveTo(15f, 9f)
                verticalLineTo(4.5f)
                horizontalLineTo(5f)
                verticalLineTo(15.5f)
                horizontalLineTo(9f)
            }
        }
    }

    val Share: ImageVector by lazy {
        strokeIcon("Share") {
            strokePath {
                moveTo(16f, 6f)
                arcTo(2.3f, 2.3f, 0f, true, true, 15.99f, 6f)
                close()
                moveTo(6f, 12f)
                arcTo(2.3f, 2.3f, 0f, true, true, 5.99f, 12f)
                close()
                moveTo(16f, 18f)
                arcTo(2.3f, 2.3f, 0f, true, true, 15.99f, 18f)
                close()
            }
            strokePath {
                moveTo(8.1f, 10.9f); lineTo(15.9f, 7.1f)
                moveTo(8.1f, 13.1f); lineTo(15.9f, 16.9f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            strokePath {
                moveTo(4f, 6.5f); horizontalLineTo(20f)
                moveTo(9.5f, 6.5f); verticalLineTo(4f); horizontalLineTo(14.5f); verticalLineTo(6.5f)
                moveTo(6.5f, 6.5f); lineTo(7.5f, 20f); horizontalLineTo(16.5f); lineTo(17.5f, 6.5f)
                moveTo(10.5f, 10.5f); verticalLineTo(16.5f)
                moveTo(13.5f, 10.5f); verticalLineTo(16.5f)
            }
        }
    }
}
