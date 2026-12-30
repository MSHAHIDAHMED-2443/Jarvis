package com.shahid.jarvis.service

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.shahid.jarvis.R
import com.shahid.jarvis.data.AssistantState
import kotlin.math.abs

/**
 * Manages the floating circular Jarvis button on top of all apps plus a compact
 * HUD card showing live state, transcript, confirmation buttons, and a visible STOP button.
 */
class FloatingOverlayController(
    private val context: Context,
    private val onOrbTapped: () -> Unit,
    private val onStopTapped: () -> Unit,
    private val onConfirmTapped: (Boolean) -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var orbView: View? = null
    private var orbRing: GradientDrawable? = null
    private var orbIcon: ImageView? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var pulseAnimator: ObjectAnimator? = null

    private var cardView: LinearLayout? = null
    private var cardTitleView: TextView? = null
    private var cardBodyView: TextView? = null
    private var cardConfirmRow: LinearLayout? = null
    private var cardVisible = false

    fun show() {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (orbView != null) {
                update()
                return@post
            }
            createOrbView()
            createCardView()
            update()
        }
    }

    fun hide() {
        mainHandler.post {
            stopPulse()
            orbView?.let { runCatching { windowManager.removeView(it) } }
            cardView?.let { runCatching { windowManager.removeView(it) } }
            orbView = null
            cardView = null
            cardVisible = false
        }
    }

    fun update() {
        mainHandler.post {
            val state = JarvisStateHolder.uiState.value
            val aState = state.assistantState

            val accent = when (aState) {
                AssistantState.IDLE -> Color.parseColor("#00E5FF")
                AssistantState.LISTENING -> Color.parseColor("#00FFA3")
                AssistantState.THINKING -> Color.parseColor("#FFB300")
                AssistantState.CONFIRMING -> Color.parseColor("#FF9100")
                AssistantState.EXECUTING -> Color.parseColor("#40C4FF")
                AssistantState.SPEAKING -> Color.parseColor("#80F8FF")
                AssistantState.ERROR -> Color.parseColor("#FF5252")
            }

            orbRing?.setStroke(dp(3), accent)
            orbIcon?.setColorFilter(accent)
            if (aState == AssistantState.IDLE) {
                orbIcon?.setImageResource(R.drawable.ic_mic)
                stopPulse()
            } else {
                orbIcon?.setImageResource(
                    if (aState == AssistantState.LISTENING) R.drawable.ic_mic else R.drawable.ic_stop
                )
                startPulse()
            }

            val shouldShowCard = aState != AssistantState.IDLE || state.pendingConfirmation != null
            if (shouldShowCard && Settings.canDrawOverlays(context)) {
                cardTitleView?.text = "JARVIS • ${aState.labelRomanUrdu}"
                cardTitleView?.setTextColor(accent)

                val bodyText = when {
                    state.pendingConfirmation != null -> state.pendingConfirmation.promptRomanUrdu
                    aState == AssistantState.LISTENING && state.lastTranscript.isNotBlank() -> state.lastTranscript
                    state.statusDetail.isNotBlank() -> state.statusDetail
                    state.lastReply.isNotBlank() -> state.lastReply
                    else -> state.lastTranscript
                }
                cardBodyView?.text = bodyText.ifBlank { "..." }
                cardConfirmRow?.visibility = if (state.pendingConfirmation != null) View.VISIBLE else View.GONE

                if (!cardVisible && cardView != null) {
                    runCatching {
                        windowManager.addView(cardView, buildCardParams())
                        cardVisible = true
                    }
                }
            } else if (cardVisible) {
                cardView?.let { runCatching { windowManager.removeView(it) } }
                cardVisible = false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createOrbView() {
        val sizePx = dp(60)
        val container = FrameLayout(context)

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EE0A1520"))
            setStroke(dp(3), Color.parseColor("#00E5FF"))
        }
        orbRing = bg
        container.background = bg
        container.elevation = dp(8).toFloat()

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_mic)
            setColorFilter(Color.parseColor("#00E5FF"))
            setPadding(dp(15), dp(15), dp(15), dp(15))
        }
        orbIcon = icon
        container.addView(icon, FrameLayout.LayoutParams(sizePx, sizePx, Gravity.CENTER))

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = context.resources.displayMetrics.widthPixels - sizePx - dp(16)
            y = context.resources.displayMetrics.heightPixels / 2
        }
        orbParams = params

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved) {
                        params.x = startX + dx
                        params.y = startY + dy
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val currentState = JarvisStateHolder.uiState.value.assistantState
                        if (currentState == AssistantState.IDLE) onOrbTapped() else onStopTapped()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(container, params)
            orbView = container
        }
    }

    private fun createCardView() {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F20B1622"))
                setStroke(dp(1), Color.parseColor("#6600E5FF"))
            }
            elevation = dp(10).toFloat()
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(context).apply {
            text = "JARVIS"
            setTextColor(Color.parseColor("#00E5FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        cardTitleView = title

        val stopBtn = Button(context).apply {
            text = "STOP"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#D32F2F"))
            }
            setOnClickListener { onStopTapped() }
        }

        header.addView(title)
        header.addView(stopBtn)
        card.addView(header)

        val body = TextView(context).apply {
            setTextColor(Color.parseColor("#E8F4F8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(8), 0, dp(4))
            maxLines = 5
        }
        cardBodyView = body
        card.addView(body)

        val confirmRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
        }
        val yesBtn = Button(context).apply {
            text = "HAAN (YES)"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) }
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#00FFA3"))
            }
            setOnClickListener { onConfirmTapped(true) }
        }
        val noBtn = Button(context).apply {
            text = "NAHI (NO)"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(6) }
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#455A64"))
            }
            setOnClickListener { onConfirmTapped(false) }
        }
        confirmRow.addView(yesBtn)
        confirmRow.addView(noBtn)
        cardConfirmRow = confirmRow
        card.addView(confirmRow)

        cardView = card
    }

    private fun buildCardParams(): WindowManager.LayoutParams {
        val width = (context.resources.displayMetrics.widthPixels * 0.88f).toInt()
        return WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(42)
        }
    }

    private fun startPulse() {
        val view = orbView ?: return
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
            view,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1.0f, 1.12f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.0f, 1.12f)
        ).apply {
            duration = 650
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        orbView?.scaleX = 1f
        orbView?.scaleY = 1f
    }

    private fun overlayType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()
}
