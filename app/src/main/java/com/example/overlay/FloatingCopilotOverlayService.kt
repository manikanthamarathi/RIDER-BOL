package com.example.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

private const val OVERLAY_TAG = "RiderBolOverlay"

enum class FloatingOverlayCommand {
    OPEN_MIC,
    TODAY_ANALYSIS,
    TRANSLATE_CUSTOMER,
    OPEN_APP
}

/**
 * Lightweight, zero-lag floating HUD bar that automatically appears on top of connected
 * delivery apps (Zomato, Swiggy, Zepto, Swish, Rapido, Ola, Uber, or custom apps) when
 * Display Over Other Apps permission is enabled.
 *
 * Uses native Android Views inside WindowManager (no heavy Compose overlay window overhead)
 * so delivery apps stay completely responsive and smooth.
 */
class FloatingCopilotOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var titleText: TextView? = null
    private var statusText: TextView? = null
    private var dotView: View? = null
    private var appIconView: ImageView? = null

    private var currentAppLabel: String = "Delivery App"
    private var currentAppPackage: String? = null
    private var currentAssistantName: String = "Rider Bol"
    private var currentStatusLine: String = "Hands-free active"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlayView()
                _isShowing.value = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                if (!_isShowing.value) return START_NOT_STICKY
                intent.getStringExtra(EXTRA_APP_LABEL)?.takeIf { it.isNotBlank() }?.let { currentAppLabel = it }
                intent.getStringExtra(EXTRA_APP_PACKAGE)?.takeIf { it.isNotBlank() }?.let { currentAppPackage = it }
                intent.getStringExtra(EXTRA_ASSISTANT_NAME)?.takeIf { it.isNotBlank() }?.let { currentAssistantName = it }
                intent.getStringExtra(EXTRA_STATUS_LINE)?.takeIf { it.isNotBlank() }?.let { currentStatusLine = it }
                refreshTextContent()
                return START_STICKY
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            Log.w(OVERLAY_TAG, "Overlay permission not granted; skipping floating HUD.")
            _isShowing.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        intent?.getStringExtra(EXTRA_APP_LABEL)?.takeIf { it.isNotBlank() }?.let { currentAppLabel = it }
        intent?.getStringExtra(EXTRA_APP_PACKAGE)?.takeIf { it.isNotBlank() }?.let { currentAppPackage = it }
        intent?.getStringExtra(EXTRA_ASSISTANT_NAME)?.takeIf { it.isNotBlank() }?.let { currentAssistantName = it }
        intent?.getStringExtra(EXTRA_STATUS_LINE)?.takeIf { it.isNotBlank() }?.let { currentStatusLine = it }

        if (rootView == null) {
            createAndAttachOverlay()
        } else {
            refreshTextContent()
        }
        _isShowing.value = rootView != null
        return START_STICKY
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    private fun createAndAttachOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(44)
        }
        layoutParams = params

        val bgDrawable = GradientDrawable().apply {
            setColor(Color.parseColor("#FCFFFFFF"))
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), Color.parseColor("#D1D5DB"))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bgDrawable
            setPadding(dp(12), dp(8), dp(10), dp(8))
            elevation = dp(10).toFloat()
        }

        // Selected Delivery App Icon (loads real Android launcher icon when installed)
        val iconImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                marginEnd = dp(6)
            }
            visibility = View.GONE
        }
        appIconView = iconImg
        container.addView(iconImg)

        // Live Partner Green Dot
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF0B8A24"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginEnd = dp(7)
            }
        }
        dotView = dot
        container.addView(dot)

        // Text Column (App + Status)
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(10)
            }
        }

        val title = TextView(this).apply {
            setTextColor(Color.parseColor("#FF111827"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(165)
        }
        titleText = title
        textCol.addView(title)

        val status = TextView(this).apply {
            setTextColor(Color.parseColor("#FF525C6A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(165)
        }
        statusText = status
        textCol.addView(status)
        container.addView(textCol)

        // Quick Pill Actions (Mic, Today, Translate, Close)
        container.addView(buildChipButton("Mic", "#FF0C831F", "#FFFFFFFF") {
            _commands.tryEmit(FloatingOverlayCommand.OPEN_MIC)
        })
        container.addView(buildChipButton("Today", "#FFF0F2F6", "#FF111827") {
            _commands.tryEmit(FloatingOverlayCommand.TODAY_ANALYSIS)
        })
        container.addView(buildChipButton("Translate", "#FFFFF8DC", "#FF1F1A08") {
            _commands.tryEmit(FloatingOverlayCommand.TRANSLATE_CUSTOMER)
        })
        container.addView(buildChipButton("✕", "#FFF0F2F6", "#FF525C6A") {
            removeOverlayView()
            _isShowing.value = false
            stopSelf()
        })

        // Smooth drag-to-move on the text header area
        attachDragListener(textCol, params, wm, container)

        try {
            wm.addView(container, params)
            rootView = container
            refreshTextContent()
        } catch (e: Exception) {
            Log.e(OVERLAY_TAG, "Failed to attach floating overlay", e)
            rootView = null
        }
    }

    private fun buildChipButton(
        label: String,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(9), dp(6), dp(9), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragListener(
        dragHandle: View,
        params: WindowManager.LayoutParams,
        wm: WindowManager,
        root: View
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        dragHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) {
                        moved = true
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val openIntent = Intent(this, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        runCatching { startActivity(openIntent) }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun refreshTextContent() {
        titleText?.text = "$currentAssistantName · $currentAppLabel"
        statusText?.text = currentStatusLine
        val pkg = currentAppPackage
        val iconView = appIconView
        if (!pkg.isNullOrBlank() && iconView != null) {
            val drawable = runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()
            if (drawable != null) {
                iconView.setImageDrawable(drawable)
                iconView.visibility = View.VISIBLE
            } else {
                iconView.visibility = View.GONE
            }
        } else {
            iconView?.visibility = View.GONE
        }
    }

    private fun removeOverlayView() {
        val view = rootView
        if (view != null) {
            runCatching { windowManager?.removeView(view) }
            rootView = null
        }
    }

    override fun onDestroy() {
        removeOverlayView()
        _isShowing.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ACTION_SHOW = "com.example.overlay.SHOW"
        private const val ACTION_UPDATE = "com.example.overlay.UPDATE"
        private const val ACTION_HIDE = "com.example.overlay.HIDE"

        private const val EXTRA_APP_LABEL = "extra_app_label"
        private const val EXTRA_APP_PACKAGE = "extra_app_package"
        private const val EXTRA_ASSISTANT_NAME = "extra_assistant_name"
        private const val EXTRA_STATUS_LINE = "extra_status_line"

        private val _isShowing = MutableStateFlow(false)
        val isShowing: StateFlow<Boolean> = _isShowing.asStateFlow()

        private val _commands = MutableSharedFlow<FloatingOverlayCommand>(extraBufferCapacity = 8)
        val commands: SharedFlow<FloatingOverlayCommand> = _commands.asSharedFlow()

        fun showForDeliveryApp(
            context: Context,
            appLabel: String,
            assistantName: String,
            statusLine: String,
            appPackageName: String? = null
        ) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingCopilotOverlayService::class.java).apply {
                action = ACTION_SHOW
                putExtra(EXTRA_APP_LABEL, appLabel)
                appPackageName?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_APP_PACKAGE, it) }
                putExtra(EXTRA_ASSISTANT_NAME, assistantName.ifBlank { "Rider Bol" })
                putExtra(EXTRA_STATUS_LINE, statusLine)
            }
            runCatching { context.startService(intent) }
        }

        fun updateStatus(
            context: Context,
            appLabel: String? = null,
            assistantName: String? = null,
            statusLine: String,
            appPackageName: String? = null
        ) {
            if (!_isShowing.value) return
            val intent = Intent(context, FloatingCopilotOverlayService::class.java).apply {
                action = ACTION_UPDATE
                appLabel?.let { putExtra(EXTRA_APP_LABEL, it) }
                appPackageName?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_APP_PACKAGE, it) }
                assistantName?.let { putExtra(EXTRA_ASSISTANT_NAME, it) }
                putExtra(EXTRA_STATUS_LINE, statusLine)
            }
            runCatching { context.startService(intent) }
        }

        fun hide(context: Context) {
            if (!_isShowing.value) return
            val intent = Intent(context, FloatingCopilotOverlayService::class.java).apply {
                action = ACTION_HIDE
            }
            runCatching { context.startService(intent) }
        }
    }
}
