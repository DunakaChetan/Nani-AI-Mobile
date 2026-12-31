package com.dunakachetan.nani.automation

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Compact floating STOP pill shown while Nani is automating other Android apps,
 * letting the user interrupt any multi-step screen task with a single tap.
 */
class FloatingStopBar(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var rootView: LinearLayout? = null
    private var statusText: TextView? = null

    fun show(label: String, onStop: () -> Unit) {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            if (rootView != null) {
                statusText?.text = label
                return@post
            }
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(28, 14, 20, 14)
                background = GradientDrawable().apply {
                    cornerRadius = 999f
                    setColor(Color.parseColor("#E61A1C26"))
                    setStroke(2, Color.parseColor("#665B8DEF"))
                }
            }

            val tv = TextView(context).apply {
                text = label
                setTextColor(Color.parseColor("#F3F5FA"))
                textSize = 12f
                setPadding(0, 0, 20, 0)
            }
            statusText = tv

            val stopBtn = TextView(context).apply {
                text = "STOP"
                setTextColor(Color.WHITE)
                textSize = 11f
                setPadding(22, 10, 22, 10)
                background = GradientDrawable().apply {
                    cornerRadius = 999f
                    setColor(Color.parseColor("#E11D48"))
                }
                setOnClickListener {
                    onStop()
                    hide()
                }
            }

            container.addView(tv)
            container.addView(stopBtn)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = 90
            }

            runCatching {
                wm.addView(container, params)
                rootView = container
            }
        }
    }

    fun hide() {
        mainHandler.post {
            val view = rootView ?: return@post
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            runCatching { wm.removeViewImmediate(view) }
            rootView = null
            statusText = null
        }
    }
}
