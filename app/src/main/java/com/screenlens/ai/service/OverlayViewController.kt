package com.screenlens.ai.service

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.screenlens.ai.R
import com.screenlens.ai.domain.model.ExecutionPath
import kotlin.math.abs

/**
 * Điều khiển bong bóng nổi và thẻ pop-up kết quả bằng WindowManager (TYPE_APPLICATION_OVERLAY).
 * Thiết kế gọn nhẹ, không tạo rò rỉ lifecycle, kéo thả mượt và tự bám mép màn hình.
 */
class OverlayViewController(
    private val context: Context,
    private val onScanRequested: () -> Unit,
    private val onForceVisionRequested: () -> Unit,
    private val onCloseServiceRequested: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleIcon: ImageView? = null
    private var bubbleBadgeDot: View? = null

    private var cardView: View? = null
    private var cardParams: WindowManager.LayoutParams? = null
    private var pathBadgeText: TextView? = null
    private var modelMetaText: TextView? = null
    private var answerTextView: TextView? = null
    private var loadingRow: LinearLayout? = null
    private var loadingLabel: TextView? = null
    private var visionButton: TextView? = null

    private var isCardExpanded = false
    private var lastRawAnswer: String = ""
    private var isAttached = false

    private val overlayWindowType: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    fun attach() {
        mainHandler.post {
            if (isAttached) return@post
            buildAndAttachBubble()
            buildAndAttachCard()
            isAttached = true
            setPausedVisual(false)
        }
    }

    fun setTemporaryHidden(hidden: Boolean) {
        val apply = {
            if (hidden) {
                bubbleView?.visibility = View.INVISIBLE
                cardView?.visibility = View.INVISIBLE
            } else {
                if (isCardExpanded) {
                    bubbleView?.visibility = View.GONE
                    cardView?.visibility = View.VISIBLE
                } else {
                    bubbleView?.visibility = View.VISIBLE
                    cardView?.visibility = View.GONE
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            apply()
        } else {
            mainHandler.post(apply)
        }
    }

    fun setPausedVisual(paused: Boolean) {
        mainHandler.post {
            bubbleBadgeDot?.background = roundedDrawable(
                fillColor = if (paused) Color.parseColor("#F59E0B") else Color.parseColor("#14B8A6"),
                cornerRadiusDp = 6f,
                strokeColor = Color.parseColor("#0F172A"),
                strokeWidthDp = 1.5f
            )
            bubbleView?.alpha = if (paused) 0.55f else 0.78f
        }
    }

    fun showLoading(message: String) {
        mainHandler.post {
            expandCard()
            loadingRow?.visibility = View.VISIBLE
            loadingLabel?.text = message
            answerTextView?.visibility = View.GONE
            pathBadgeText?.text = "Đang xử lý"
            pathBadgeText?.background = roundedDrawable(Color.parseColor("#334155"), 99f)
            modelMetaText?.text = ""
        }
    }

    fun showResult(
        path: ExecutionPath,
        answerText: String,
        modelLabel: String,
        latencyMs: Long,
        note: String? = null
    ) {
        mainHandler.post {
            expandCard()
            lastRawAnswer = answerText.replace("**", "").trim()
            loadingRow?.visibility = View.GONE
            answerTextView?.visibility = View.VISIBLE
            answerTextView?.text = renderSimpleBoldMarkdown(answerText)

            val badgeColor = when (path) {
                ExecutionPath.OCR_TEXT -> Color.parseColor("#0F766E")
                ExecutionPath.VISION -> Color.parseColor("#4338CA")
                ExecutionPath.CACHE -> Color.parseColor("#B45309")
            }
            pathBadgeText?.text = path.badgeLabel
            pathBadgeText?.background = roundedDrawable(badgeColor, 99f)

            val metaParts = buildList {
                add(modelLabel)
                if (latencyMs > 0) add("${latencyMs}ms")
                if (!note.isNullOrBlank()) add(note)
            }
            modelMetaText?.text = metaParts.joinToString(" · ")
        }
    }

    fun showError(message: String) {
        mainHandler.post {
            expandCard()
            loadingRow?.visibility = View.GONE
            answerTextView?.visibility = View.VISIBLE
            answerTextView?.text = message
            pathBadgeText?.text = "Thông báo"
            pathBadgeText?.background = roundedDrawable(Color.parseColor("#BE123C"), 99f)
            modelMetaText?.text = "Chạm Quét lại hoặc Gửi ảnh"
        }
    }

    fun collapseToBubble() {
        mainHandler.post {
            isCardExpanded = false
            cardView?.visibility = View.GONE
            bubbleView?.visibility = View.VISIBLE
            bubbleView?.alpha = 0.65f
        }
    }

    fun release() {
        val cleanup = {
            bubbleView?.let { runCatching { windowManager.removeView(it) } }
            cardView?.let { runCatching { windowManager.removeView(it) } }
            bubbleView = null
            cardView = null
            bubbleParams = null
            cardParams = null
            isAttached = false
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanup()
        } else {
            mainHandler.post(cleanup)
        }
    }

    private fun expandCard() {
        isCardExpanded = true
        bubbleView?.visibility = View.GONE
        cardView?.visibility = View.VISIBLE
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildAndAttachBubble() {
        val sizePx = dp(54)
        val root = FrameLayout(context).apply {
            alpha = 0.72f
        }

        val circle = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0F172A"), Color.parseColor("#1E293B"))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#14B8A6"))
            }
            elevation = dp(8).toFloat()
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_spark_scan)
            setColorFilter(Color.parseColor("#5EEAD4"))
            val pad = dp(14)
            setPadding(pad, pad, pad, pad)
        }
        bubbleIcon = icon
        circle.addView(icon, FrameLayout.LayoutParams(sizePx, sizePx, Gravity.CENTER))

        val dot = View(context).apply {
            background = roundedDrawable(
                fillColor = Color.parseColor("#14B8A6"),
                cornerRadiusDp = 6f,
                strokeColor = Color.parseColor("#0F172A"),
                strokeWidthDp = 1.5f
            )
        }
        bubbleBadgeDot = dot

        root.addView(circle, FrameLayout.LayoutParams(sizePx, sizePx, Gravity.CENTER))
        root.addView(
            dot,
            FrameLayout.LayoutParams(dp(12), dp(12), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(2)
                marginEnd = dp(2)
            }
        )

        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels

        val params = WindowManager.LayoutParams(
            dp(58),
            dp(58),
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - dp(68)
            y = (screenHeight * 0.38f).toInt()
        }

        var initialX = 0
        var initialY = 0
        var downRawX = 0f
        var downRawY = 0f
        var moved = false

        root.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    root.alpha = 1f
                    initialX = params.x
                    initialY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                    }
                    params.x = (initialX + dx).coerceIn(0, screenWidth - dp(58))
                    params.y = (initialY + dy).coerceIn(dp(24), screenHeight - dp(88))
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onScanRequested()
                    } else {
                        // Tự bám mép gần nhất & làm mờ nhẹ
                        val snapRight = params.x + dp(29) > screenWidth / 2
                        params.x = if (snapRight) screenWidth - dp(58) else 0
                        runCatching { windowManager.updateViewLayout(root, params) }
                        root.animate().alpha(0.65f).setDuration(220).start()
                    }
                    true
                }

                else -> false
            }
        }

        bubbleView = root
        bubbleParams = params
        runCatching { windowManager.addView(root, params) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildAndAttachCard() {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        val cardWidth = (screenWidth - dp(28)).coerceAtMost(dp(344))

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(
                fillColor = Color.parseColor("#EE0F172A"),
                cornerRadiusDp = 20f,
                strokeColor = Color.parseColor("#334155"),
                strokeWidthDp = 1f
            )
            elevation = dp(12).toFloat()
            setPadding(dp(14), dp(10), dp(14), dp(12))
            visibility = View.GONE
        }

        // ---------- Header (Draggable) ----------
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(8))
        }

        val badge = TextView(context).apply {
            text = "OCR + Text"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(typeface, Typeface.BOLD)
            background = roundedDrawable(Color.parseColor("#0F766E"), 99f)
            setPadding(dp(9), dp(3), dp(9), dp(3))
        }
        pathBadgeText = badge

        val meta = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), 0, dp(6), 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        modelMetaText = meta

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            background = roundedDrawable(Color.parseColor("#1E293B"), 99f)
            setOnClickListener { onCloseServiceRequested() }
        }

        header.addView(badge)
        header.addView(meta, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(26), dp(26)))

        // ---------- Body ----------
        val loadingContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(10))
            visibility = View.GONE
        }
        val spinner = ProgressBar(context).apply {
            isIndeterminate = true
        }
        val loadingTxt = TextView(context).apply {
            text = "Đang quét OCR trên thiết bị..."
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(10), 0, 0, 0)
        }
        loadingLabel = loadingTxt
        loadingContainer.addView(spinner, LinearLayout.LayoutParams(dp(20), dp(20)))
        loadingContainer.addView(loadingTxt)
        loadingRow = loadingContainer

        val answerView = TextView(context).apply {
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setLineSpacing(dp(2).toFloat(), 1.18f)
            setPadding(0, dp(2), 0, dp(6))
        }
        answerTextView = answerView

        val maxScrollHeightPx = dp(230)
        val scrollView = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val cappedHeightSpec = MeasureSpec.makeMeasureSpec(
                    maxScrollHeightPx,
                    MeasureSpec.AT_MOST
                )
                super.onMeasure(widthMeasureSpec, cappedHeightSpec)
            }
        }.apply {
            isVerticalScrollBarEnabled = true
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(loadingContainer)
                    addView(answerView)
                }
            )
        }

        // ---------- Divider ----------
        val divider = View(context).apply {
            setBackgroundColor(Color.parseColor("#1E293B"))
        }

        // ---------- Quick Actions ----------
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }

        val copyBtn = actionChip("Sao chép", "#1E293B", "#E2E8F0") {
            copyAnswerToClipboard()
        }
        val sendVisionBtn = actionChip("Gửi ảnh", "#312E81", "#C7D2FE") {
            onForceVisionRequested()
        }
        visionButton = sendVisionBtn

        val rescanBtn = actionChip("Quét lại", "#0F766E", "#CCFBF1") {
            onScanRequested()
        }
        val collapseBtn = actionChip("Thu gọn", "#1E293B", "#CBD5E1") {
            collapseToBubble()
        }

        fun chipLp() = LinearLayout.LayoutParams(0, dp(32), 1f).apply {
            marginEnd = dp(5)
        }
        actionsRow.addView(copyBtn, chipLp())
        actionsRow.addView(sendVisionBtn, chipLp())
        actionsRow.addView(rescanBtn, chipLp())
        actionsRow.addView(collapseBtn, LinearLayout.LayoutParams(0, dp(32), 1f))

        card.addView(header)
        card.addView(
            scrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                height = LinearLayout.LayoutParams.WRAP_CONTENT
            }
        )
        card.addView(
            divider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(4)
            }
        )
        card.addView(actionsRow)

        val params = WindowManager.LayoutParams(
            cardWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = (screenHeight * 0.12f).toInt()
        }

        var initialX = 0
        var initialY = 0
        var downRawX = 0f
        var downRawY = 0f

        header.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - downRawX).toInt()
                    params.y = (initialY + (event.rawY - downRawY).toInt())
                        .coerceIn(dp(20), screenHeight - dp(180))
                    runCatching { windowManager.updateViewLayout(card, params) }
                    true
                }

                else -> false
            }
        }

        cardView = card
        cardParams = params
        runCatching { windowManager.addView(card, params) }
    }

    private fun actionChip(
        label: String,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        setTextColor(Color.parseColor(textHex))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        background = roundedDrawable(Color.parseColor(bgHex), 10f)
        maxLines = 1
        setOnClickListener { onClick() }
    }

    private fun copyAnswerToClipboard() {
        if (lastRawAnswer.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ScreenLens AI", lastRawAnswer))
        Toast.makeText(context, "Đã sao chép đáp án", Toast.LENGTH_SHORT).show()
    }

    private fun renderSimpleBoldMarkdown(text: String): CharSequence {
        val builder = SpannableStringBuilder()
        var index = 0
        while (index < text.length) {
            val startBold = text.indexOf("**", index)
            if (startBold == -1) {
                builder.append(text.substring(index))
                break
            }
            if (startBold > index) {
                builder.append(text.substring(index, startBold))
            }
            val endBold = text.indexOf("**", startBold + 2)
            if (endBold == -1) {
                builder.append(text.substring(startBold))
                break
            }
            val spanStart = builder.length
            builder.append(text.substring(startBold + 2, endBold))
            builder.setSpan(
                StyleSpan(Typeface.BOLD),
                spanStart,
                builder.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            index = endBold + 2
        }
        return builder
    }

    private fun roundedDrawable(
        fillColor: Int,
        cornerRadiusDp: Float,
        strokeColor: Int? = null,
        strokeWidthDp: Float = 0f
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fillColor)
        cornerRadius = dp(cornerRadiusDp.toInt()).toFloat()
        if (strokeColor != null && strokeWidthDp > 0f) {
            setStroke(dp(strokeWidthDp.toInt()).coerceAtLeast(1), strokeColor)
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()
}
