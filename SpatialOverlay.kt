package com.example.visionspacelite

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

class SpatialOverlay(context: Context) : View(context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF63E7C6.toInt(); strokeWidth = 3f; style = Paint.Style.STROKE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF63E7C6.toInt(); style = Paint.Style.FILL }
    private val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDD111D2D.toInt(); style = Paint.Style.FILL }
    private val panelEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF63E7C6.toInt(); strokeWidth = 2f; style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF1FAFF.toInt(); textSize = 30f }
    private var hands: List<List<PointF>> = emptyList()
    private var panelX = 0.12f
    private var panelY = 0.34f
    private var dragging = false
    private var grabDx = 0f
    private var grabDy = 0f
    private var pinching = false
    private val panelRect get() = RectF(panelX * width, panelY * height, panelX * width + width * 0.52f, panelY * height + height * 0.20f)

    fun loadPosition(prefs: SharedPreferences) {
        panelX = prefs.getFloat("panel_x", 0.12f); panelY = prefs.getFloat("panel_y", 0.34f)
    }
    fun savePosition(prefs: SharedPreferences) {
        prefs.edit().putFloat("panel_x", panelX).putFloat("panel_y", panelY).apply()
    }

    fun updateHands(value: List<List<PointF>>) {
        hands = value
        val pinchNow = value.any { hand -> hand.size > 8 && distance(hand[4], hand[8]) < 0.055f }
        val cursor = value.firstOrNull()?.getOrNull(8)
        if (pinchNow && !pinching && cursor != null) {
            val x = cursor.x * width; val y = cursor.y * height
            if (panelRect.contains(x, y)) { dragging = true; grabDx = x - panelRect.left; grabDy = y - panelRect.top }
        }
        if (pinchNow && dragging && cursor != null) {
            panelX = ((cursor.x * width - grabDx) / width).coerceIn(0f, 0.78f)
            panelY = ((cursor.y * height - grabDy) / height).coerceIn(0.08f, 0.72f)
        }
        if (!pinchNow) dragging = false
        pinching = pinchNow
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val r = panelRect
        canvas.drawRoundRect(r, 24f, 24f, panel)
        canvas.drawRoundRect(r, 24f, 24f, panelEdge)
        canvas.drawText("SPATIAL WINDOW", r.left + 24f, r.top + 42f, text)
        canvas.drawText("Pinch and move to reposition", r.left + 24f, r.top + 82f, text.apply { textSize = 22f })
        canvas.drawText("Demo panel", r.left + 24f, r.top + 126f, text)
        for (hand in hands) {
            for (point in hand) canvas.drawCircle(point.x * width, point.y * height, 5f, dot)
            if (hand.size > 8) {
                val a = hand[4]; val b = hand[8]
                canvas.drawLine(a.x * width, a.y * height, b.x * width, b.y * height, line)
                canvas.drawCircle(b.x * width, b.y * height, 13f, line)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> if (panelRect.contains(event.x, event.y)) { dragging = true; grabDx = event.x - panelRect.left; grabDy = event.y - panelRect.top; return true }
            MotionEvent.ACTION_MOVE -> if (dragging && !pinching) { panelX = ((event.x - grabDx) / width).coerceIn(0f, 0.78f); panelY = ((event.y - grabDy) / height).coerceIn(0.08f, 0.72f); invalidate(); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; return true }
        }
        return true
    }

    private fun distance(a: PointF, b: PointF) = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
}
