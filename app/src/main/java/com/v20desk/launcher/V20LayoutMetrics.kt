package com.v20desk.launcher

import android.content.Context
import android.content.res.Configuration
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.WindowManager

data class V20Metrics(
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val widthDp: Float,
    val heightDp: Float,
    val isLandscape: Boolean,
    val isLargeDisplay: Boolean,
    val desktopColumns: Int,
    val desktopIconPx: Int,
    val taskbarHeightPx: Int,
    val startTileColumns: Int,
    val isLgV20Device: Boolean
)

object V20LayoutMetrics {

    fun dp(context: Context, value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        ).toInt()
    }

    fun inspect(context: Context): V20Metrics {
        val dm = DisplayMetrics()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)

        val cfg = context.resources.configuration
        val widthDp = dm.widthPixels / dm.density
        val heightDp = dm.heightPixels / dm.density
        val isLandscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE || widthDp > heightDp
        val isLargeDisplay = widthDp >= 640f

        // LG V20 (F800 / H910 / H918 / H990 / VS995 / US996) QHD 1440x2560 패널 대응
        val minSide = minOf(dm.widthPixels, dm.heightPixels)
        val maxSide = maxOf(dm.widthPixels, dm.heightPixels)
        val isLgV20 = (minSide == 1440 && maxSide >= 2560) ||
            android.os.Build.MODEL.contains("F800", ignoreCase = true) ||
            android.os.Build.MODEL.contains("H990", ignoreCase = true) ||
            android.os.Build.MODEL.contains("H91", ignoreCase = true) ||
            android.os.Build.MODEL.contains("VS995", ignoreCase = true) ||
            android.os.Build.MODEL.contains("US996", ignoreCase = true)

        val desktopCols = when {
            widthDp >= 900f -> 7
            widthDp >= 600f -> 5
            widthDp >= 400f -> 4
            else -> 3
        }

        val iconDp = when {
            widthDp >= 720f -> 46f
            widthDp >= 400f -> 44f
            else -> 40f
        }

        val taskbarDp = if (isLandscape && isLargeDisplay) 46f else 50f
        val tileCols = if (widthDp >= 640f) 3 else 2

        return V20Metrics(
            widthPx = dm.widthPixels,
            heightPx = dm.heightPixels,
            densityDpi = dm.densityDpi,
            widthDp = widthDp,
            heightDp = heightDp,
            isLandscape = isLandscape,
            isLargeDisplay = isLargeDisplay,
            desktopColumns = desktopCols,
            desktopIconPx = dp(context, iconDp),
            taskbarHeightPx = dp(context, taskbarDp),
            startTileColumns = tileCols,
            isLgV20Device = isLgV20
        )
    }
}
