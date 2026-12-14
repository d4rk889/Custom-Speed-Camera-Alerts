package com.speedshield.tts.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.speedshield.tts.MainActivity
import com.speedshield.tts.engine.RadarUiState
import kotlin.math.abs

/**
 * 神盾風格桌面懸浮視窗 (Floating HUD)
 * 可疊加於 Google Maps / 導航王等任何畫面之上，支援手指自由拖曳位置，點擊可快速返回主畫面。
 */
class FloatingHudManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var limitBadgeView: TextView? = null
    private var speedTextView: TextView? = null
    private var unitAndDistView: TextView? = null
    private var containerDrawable: GradientDrawable? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    val isShowing: Boolean
        get() = rootView != null

    @SuppressLint("ClickableViewAccessibility")
    fun showIfPermitted() {
        if (rootView != null) return
        if (!Settings.canDrawOverlays(context)) return

        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val bgDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(28).toFloat()
            setColor(Color.parseColor("#E60F172A"))
            setStroke(dp(2), Color.parseColor("#38BDF8"))
        }
        containerDrawable = bgDrawable

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bgDrawable
            setPadding(dp(10), dp(8), dp(14), dp(8))
            elevation = dp(8).toFloat()
        }

        // 左側：台灣紅圈白底限速標誌
        val badgeBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setStroke(dp(4), Color.parseColor("#EF4444"))
        }
        val badge = TextView(context).apply {
            width = dp(42)
            height = dp(42)
            gravity = Gravity.CENTER
            background = badgeBg
            text = "--"
            setTextColor(Color.parseColor("#0F172A"))
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }
        limitBadgeView = badge
        row.addView(badge)

        // 右側：即時車速 + 測速距離提示
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            setPadding(dp(10), 0, 0, 0)
        }

        val speedTv = TextView(context).apply {
            text = "0 km/h"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        }
        speedTextView = speedTv

        val subTv = TextView(context).apply {
            text = "神盾偵測中"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }
        unitAndDistView = subTv

        rightCol.addView(speedTv)
        rightCol.addView(subTv)
        row.addView(rightCol)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(140)
        }
        layoutParams = params

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        row.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) {
                        moved = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(row, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val openIntent = Intent(context, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        runCatching { context.startActivity(openIntent) }
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(row, params)
            rootView = row
        }
    }

    fun updateState(state: RadarUiState) {
        val density = context.resources.displayMetrics.density
        val strokePx = (2 * density).toInt()

        speedTextView?.text = "${state.speedKmh} km/h"

        val alert = state.activeAlert
        if (alert != null) {
            limitBadgeView?.text = if (alert.camera.speedLimit > 0) {
                alert.camera.speedLimit.toString()
            } else {
                "執法"
            }
            unitAndDistView?.text = "前方 ${alert.distanceMeters} m"
            unitAndDistView?.setTextColor(
                if (alert.isOverspeed) Color.parseColor("#FCA5A5") else Color.parseColor("#FDE047")
            )
            containerDrawable?.apply {
                setColor(
                    if (alert.isOverspeed) Color.parseColor("#EB7F1D1D") else Color.parseColor("#EB1E293B")
                )
                setStroke(
                    strokePx,
                    if (alert.isOverspeed) Color.parseColor("#EF4444") else Color.parseColor("#F59E0B")
                )
            }
        } else {
            limitBadgeView?.text = "--"
            unitAndDistView?.text = if (state.hasGpsFix) "安全巡航中" else "定位搜尋中..."
            unitAndDistView?.setTextColor(Color.parseColor("#94A3B8"))
            containerDrawable?.apply {
                setColor(Color.parseColor("#E60F172A"))
                setStroke(strokePx, Color.parseColor("#38BDF8"))
            }
        }
    }

    fun hide() {
        rootView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootView = null
        limitBadgeView = null
        speedTextView = null
        unitAndDistView = null
        containerDrawable = null
    }
}
