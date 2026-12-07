package com.v20desk.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View

/**
 * LG V20 세로(1440x2560) 및 가로/외부 모니터 해상도에 깨짐 없이 실시간 대응하는
 * 순수 Canvas 기반 Windows 10 히어로 블루 배경화면 뷰.
 */
class Win10WallpaperView(context: Context) : View(context) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val panePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paneEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val panePath = Path()
    private val beamPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Base deep navy gradient
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(
                Color.parseColor("#020814"),
                Color.parseColor("#061936"),
                Color.parseColor("#031024")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Focal blue radial glow around the Windows hero anchor
        val cx = w * 0.62f
        val cy = h * 0.45f
        val glowRadius = maxOf(w, h) * 0.65f
        glowPaint.shader = RadialGradient(
            cx, cy, glowRadius,
            intArrayOf(
                Color.argb(145, 0, 145, 255),
                Color.argb(55, 0, 96, 195),
                Color.argb(0, 2, 12, 30)
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, glowPaint)

        // Diagonal volumetric light beams projecting left-ward
        beamPaint.shader = LinearGradient(
            cx, cy, 0f, cy,
            intArrayOf(
                Color.argb(95, 56, 189, 248),
                Color.argb(28, 14, 116, 210),
                Color.argb(0, 2, 12, 30)
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        beamPath.reset()
        beamPath.moveTo(cx - w * 0.1f, cy - h * 0.14f)
        beamPath.lineTo(0f, cy - h * 0.36f)
        beamPath.lineTo(0f, cy + h * 0.36f)
        beamPath.lineTo(cx - w * 0.1f, cy + h * 0.14f)
        beamPath.close()
        canvas.drawPath(beamPath, beamPaint)

        // 4 Perspective Windows 10 architectural panes
        val spanW = minOf(w, h) * 0.36f
        val leftX = cx - spanW * 0.48f
        val midX = cx - spanW * 0.02f
        val rightX = cx + spanW * 0.52f
        val gap = spanW * 0.035f

        drawPane(
            canvas,
            leftX, cy - spanW * 0.32f,
            midX - gap, cy - spanW * 0.40f,
            midX - gap, cy - gap * 0.5f,
            leftX, cy - gap * 0.5f
        )
        drawPane(
            canvas,
            midX + gap, cy - spanW * 0.41f,
            rightX, cy - spanW * 0.50f,
            rightX, cy - gap * 0.5f,
            midX + gap, cy - gap * 0.5f
        )
        drawPane(
            canvas,
            leftX, cy + gap * 0.5f,
            midX - gap, cy + gap * 0.5f,
            midX - gap, cy + spanW * 0.40f,
            leftX, cy + spanW * 0.32f
        )
        drawPane(
            canvas,
            midX + gap, cy + gap * 0.5f,
            rightX, cy + gap * 0.5f,
            rightX, cy + spanW * 0.50f,
            midX + gap, cy + spanW * 0.41f
        )
    }

    private fun drawPane(
        canvas: Canvas,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        x4: Float, y4: Float
    ) {
        panePath.reset()
        panePath.moveTo(x1, y1)
        panePath.lineTo(x2, y2)
        panePath.lineTo(x3, y3)
        panePath.lineTo(x4, y4)
        panePath.close()

        panePaint.shader = LinearGradient(
            x1, y1, x3, y3,
            intArrayOf(
                Color.argb(175, 56, 189, 248),
                Color.argb(120, 0, 120, 215),
                Color.argb(75, 14, 65, 130)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(panePath, panePaint)

        paneEdgePaint.color = Color.argb(145, 186, 230, 253)
        canvas.drawPath(panePath, paneEdgePaint)
    }
}
