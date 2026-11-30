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
    ACCEPT_ORDER,
    DECLINE_ORDER,
    TODAY_ANALYSIS,
    TRANSLATE_CUSTOMER,
    OPEN_APP
}

/**
 * Unobtrusive, collapsible side-docked floating pill for connected delivery apps
 * (Blinkit, Zomato, Swiggy, Zepto, Swish, Rapido, Porter, LoadShare, Ola, Uber).
 *
 * Key design fixes:
 * - Docks cleanly on the **right side edge** (well below Blinkit's upper header/online/earnings bar),
 *   NEVER covering the top status bar or upper controls of any delivery app.
 * - Starts **collapsed** as a compact draggable pill; tap to expand quick actions
 *   (Mic, Accept, Skip, Today, Translate, Collapse, Hide).
 * - Remembers per-package dismissal (`dismissedForPackage`) when the rider taps `✕`, so
 *   window content changes inside Blinkit will NOT immediately pop the bar back up.
 */
class FloatingCopilotOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var collapsedPill: LinearLayout? = null
    private var expandedPanel: LinearLayout? = null
    private var collapsedBadgeText: TextView? = null
    private var collapsedIconView: ImageView? = null

    private var titleText: TextView? = null
    private var statusText: TextView? = null
    private var expandedIconView: ImageView? = null

    private var isExpanded: Boolean = false
    private var currentAppLabel: String = "Delivery App"
    private var currentAppPackage: String? = null
    private var currentAssistantName: String = "Rider Bol"
    private var currentStatusLine: String = "Hands-free ready"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlayView()
                _isShowing.value = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                if (!_isShowing.value || rootView == null) return START_NOT_STICKY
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

        val incomingPkg = intent?.getStringExtra(EXTRA_APP_PACKAGE)?.takeIf { it.isNotBlank() }
        val forceShow = intent?.getBooleanExtra(EXTRA_FORCE_SHOW, false) ?: false
        if (!forceShow && incomingPkg != null && incomingPkg.equals(dismissedForPackage, ignoreCase = true)) {
            // Respect user's explicit close (`✕`) while they stay in this delivery app
            return START_NOT_STICKY
        }

        intent?.getStringExtra(EXTRA_APP_LABEL)?.takeIf { it.isNotBlank() }?.let { currentAppLabel = it }
        if (incomingPkg != null) currentAppPackage = incomingPkg
        intent?.getStringExtra(EXTRA_ASSISTANT_NAME)?.takeIf { it.isNotBlank() }?.let { currentAssistantName = it }
        intent?.getStringExtra(EXTRA_STATUS_LINE)?.takeIf { it.isNotBlank() }?.let { currentStatusLine = it }

        if (rootView == null) {
            isExpanded = false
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

        // Dock on the right side edge mid-upper screen — never blocks Blinkit's upper header bar!
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(6)
            y = dp(185)
        }
        layoutParams = params

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        // 1. Compact Collapsed Pill (default — tiny, zero obstruction)
        val pillBg = GradientDrawable().apply {
            setColor(Color.parseColor("#F5FFFFFF"))
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), Color.parseColor("#FF0C831F"))
        }
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg
            setPadding(dp(8), dp(6), dp(9), dp(6))
            elevation = dp(8).toFloat()
        }

        val liveDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF0C831F"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginEnd = dp(5)
            }
        }
        pill.addView(liveDot)

        val smallIcon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                marginEnd = dp(5)
            }
            visibility = View.GONE
        }
        collapsedIconView = smallIcon
        pill.addView(smallIcon)

        val badge = TextView(this).apply {
            text = "Bol"
            setTextColor(Color.parseColor("#FF111827"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(76)
        }
        collapsedBadgeText = badge
        pill.addView(badge)

        collapsedPill = pill
        wrapper.addView(pill)

        // 2. Expanded Quick-Action Card (shown only when rider taps the compact pill)
        val panelBg = GradientDrawable().apply {
            setColor(Color.parseColor("#FCFFFFFF"))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.parseColor("#D1D5DB"))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg
            setPadding(dp(10), dp(8), dp(10), dp(8))
            elevation = dp(12).toFloat()
            visibility = View.GONE
        }

        // Top row of expanded card: icon + title/status + collapse & close buttons
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }

        val expIcon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                marginEnd = dp(6)
            }
            visibility = View.GONE
        }
        expandedIconView = expIcon
        headerRow.addView(expIcon)

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
        }
        val title = TextView(this).apply {
            setTextColor(Color.parseColor("#FF111827"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(160)
        }
        titleText = title
        textCol.addView(title)

        val status = TextView(this).apply {
            setTextColor(Color.parseColor("#FF525C6A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(160)
        }
        statusText = status
        textCol.addView(status)
        headerRow.addView(textCol)

        headerRow.addView(buildChipButton("−", "#FFF0F2F6", "#FF111827") {
            setExpandedState(false)
        })
        headerRow.addView(buildChipButton("✕", "#FFFEE2E2", "#FFB91C1C") {
            dismissedForPackage = currentAppPackage
            removeOverlayView()
            _isShowing.value = false
            stopSelf()
        })
        panel.addView(headerRow)

        // Action row 1: Mic, Accept, Skip
        val primaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(5)
            }
        }
        primaryRow.addView(buildChipButton("Mic", "#FF0C831F", "#FFFFFFFF") {
            _commands.tryEmit(FloatingOverlayCommand.OPEN_MIC)
            setExpandedState(false)
        })
        primaryRow.addView(buildChipButton("Accept", "#FF1A73E8", "#FFFFFFFF") {
            _commands.tryEmit(FloatingOverlayCommand.ACCEPT_ORDER)
            setExpandedState(false)
        })
        primaryRow.addView(buildChipButton("Skip", "#FFF3F4F6", "#FF374151") {
            _commands.tryEmit(FloatingOverlayCommand.DECLINE_ORDER)
            setExpandedState(false)
        })
        panel.addView(primaryRow)

        // Action row 2: Today, Translate, Open App
        val secondaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        secondaryRow.addView(buildChipButton("Today", "#FFF0F2F6", "#FF111827") {
            _commands.tryEmit(FloatingOverlayCommand.TODAY_ANALYSIS)
            setExpandedState(false)
        })
        secondaryRow.addView(buildChipButton("Translate", "#FFFFF8DC", "#FF1F1A08") {
            _commands.tryEmit(FloatingOverlayCommand.TRANSLATE_CUSTOMER)
            setExpandedState(false)
        })
        secondaryRow.addView(buildChipButton("App", "#FFEFF6FF", "#FF1D4ED8") {
            val openIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            runCatching { startActivity(openIntent) }
            setExpandedState(false)
        })
        panel.addView(secondaryRow)

        expandedPanel = panel
        wrapper.addView(panel)

        // Drag vertically/horizontally on the collapsed pill; tap toggles expanded panel
        attachDragAndTapListener(
            target = pill,
            params = params,
            wm = wm,
            root = wrapper,
            onTap = { setExpandedState(true) }
        )
        attachDragAndTapListener(
            target = textCol,
            params = params,
            wm = wm,
            root = wrapper,
            onTap = { setExpandedState(false) }
        )

        try {
            wm.addView(wrapper, params)
            rootView = wrapper
            setExpandedState(false)
            refreshTextContent()
        } catch (e: Exception) {
            Log.e(OVERLAY_TAG, "Failed to attach floating overlay", e)
            rootView = null
        }
    }

    private fun setExpandedState(expanded: Boolean) {
        isExpanded = expanded
        collapsedPill?.visibility = if (expanded) View.GONE else View.VISIBLE
        expandedPanel?.visibility = if (expanded) View.VISIBLE else View.GONE
        val view = rootView
        val params = layoutParams
        if (view != null && params != null) {
            runCatching { windowManager?.updateViewLayout(view, params) }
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
                cornerRadius = dp(11).toFloat()
            }
            setPadding(dp(9), dp(6), dp(9), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(4)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragAndTapListener(
        target: View,
        params: WindowManager.LayoutParams,
        wm: WindowManager,
        root: View,
        onTap: () -> Unit
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        target.setOnTouchListener { _, event ->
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
                    if (abs(dx) > 8 || abs(dy) > 8) {
                        moved = true
                        // Gravity.END: dragging left increases x offset from right edge
                        params.x = (initialX - dx).coerceAtLeast(0)
                        params.y = (initialY + dy).coerceAtLeast(dp(72))
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onTap()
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

        // Show compact net pay badge on the side pill if an incoming order is active
        val rupeeMatch = Regex("₹\\s*\\d+").find(currentStatusLine)?.value
        collapsedBadgeText?.text = rupeeMatch ?: currentAssistantName.take(9)

        val pkg = currentAppPackage
        val drawable = if (!pkg.isNullOrBlank()) {
            runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()
        } else {
            null
        }
        listOfNotNull(collapsedIconView, expandedIconView).forEach { iconView ->
            if (drawable != null) {
                iconView.setImageDrawable(drawable)
                iconView.visibility = View.VISIBLE
            } else {
                iconView.visibility = View.GONE
            }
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
        private const val EXTRA_FORCE_SHOW = "extra_force_show"

        @Volatile
        private var dismissedForPackage: String? = null

        private val _isShowing = MutableStateFlow(false)
        val isShowing: StateFlow<Boolean> = _isShowing.asStateFlow()

        private val _commands = MutableSharedFlow<FloatingOverlayCommand>(extraBufferCapacity = 8)
        val commands: SharedFlow<FloatingOverlayCommand> = _commands.asSharedFlow()

        fun clearDismissalIfDifferentPackage(activePackage: String?) {
            if (activePackage == null || !activePackage.equals(dismissedForPackage, ignoreCase = true)) {
                dismissedForPackage = null
            }
        }

        fun showForDeliveryApp(
            context: Context,
            appLabel: String,
            assistantName: String,
            statusLine: String,
            appPackageName: String? = null,
            forceShow: Boolean = false
        ) {
            if (!Settings.canDrawOverlays(context)) return
            if (!forceShow && appPackageName != null && appPackageName.equals(dismissedForPackage, ignoreCase = true)) {
                return
            }
            if (forceShow) dismissedForPackage = null
            val intent = Intent(context, FloatingCopilotOverlayService::class.java).apply {
                action = ACTION_SHOW
                putExtra(EXTRA_APP_LABEL, appLabel)
                appPackageName?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_APP_PACKAGE, it) }
                putExtra(EXTRA_ASSISTANT_NAME, assistantName.ifBlank { "Rider Bol" })
                putExtra(EXTRA_STATUS_LINE, statusLine)
                putExtra(EXTRA_FORCE_SHOW, forceShow)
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
