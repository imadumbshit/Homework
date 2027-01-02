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
import com.screenlens.ai.domain.ai.ParsedAnswer
import com.screenlens.ai.domain.ai.QuestionType
import com.screenlens.ai.domain.model.AutoFillMode
import com.screenlens.ai.domain.model.ExecutionPath
import kotlin.math.abs

/**
 * Điều khiển bong bóng nổi và thẻ pop-up kết quả bằng WindowManager (TYPE_APPLICATION_OVERLAY).
 * Nâng cấp v1.1:
 * - Bong bóng nổi đổi viền & trạng thái theo chế độ (Thường / Full Automation / Tạm dừng)
 * - Chạm 1 lần để tạm dừng ngay khi Full Automation đang chạy; nhấn giữ để mở nhanh thẻ kết quả
 * - Thẻ kết quả hiển thị nổi bật đáp án, độ trễ (OCR ms + AI ms), nút 'Điền đáp án' cho ABCD & Đúng/Sai
 */
class OverlayViewController(
    private val context: Context,
    private val onScanRequested: () -> Unit,
    private val onForceVisionRequested: () -> Unit,
    private val onFillAnswerRequested: () -> Unit,
    private val onTogglePauseRequested: () -> Unit,
    private val onCloseServiceRequested: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var bubbleView: View? = null
    private var bubbleCircle: FrameLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleIcon: ImageView? = null
    private var bubbleBadgeDot: View? = null

    private var cardView: View? = null
    private var cardParams: WindowManager.LayoutParams? = null
    private var pathBadgeText: TextView? = null
    private var questionTypeBadge: TextView? = null
    private var modelMetaText: TextView? = null
    private var answerTextView: TextView? = null
    private var fillStatusBanner: TextView? = null
    private var loadingRow: LinearLayout? = null
    private var loadingLabel: TextView? = null
    private var fillButton: TextView? = null
    private var pauseButton: TextView? = null

    private var isCardExpanded = false
    private var isPausedVisual = false
    private var isFullAutoVisual = false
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
            updateModeVisuals(paused = false, fullAutomation = false)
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

    fun updateModeVisuals(paused: Boolean, fullAutomation: Boolean) {
        mainHandler.post {
            isPausedVisual = paused
            isFullAutoVisual = fullAutomation

            val strokeColor = when {
                paused -> Color.parseColor("#F59E0B")
                fullAutomation -> Color.parseColor("#6366F1")
                else -> Color.parseColor("#14B8A6")
            }
            val dotColor = when {
                paused -> Color.parseColor("#F59E0B")
                fullAutomation -> Color.parseColor("#38BDF8")
                else -> Color.parseColor("#14B8A6")
            }
            val iconTint = when {
                paused -> Color.parseColor("#FCD34D")
                fullAutomation -> Color.parseColor("#A5B4FC")
                else -> Color.parseColor("#5EEAD4")
            }

            bubbleCircle?.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0B1220"), Color.parseColor("#1E293B"))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), strokeColor)
            }
            bubbleIcon?.setColorFilter(iconTint)
            bubbleBadgeDot?.background = roundedDrawable(
                fillColor = dotColor,
                cornerRadiusDp = 6f,
                strokeColor = Color.parseColor("#0B1220"),
                strokeWidthDp = 1.5f
            )
            bubbleView?.alpha = when {
                paused -> 0.52f
                fullAutomation -> 0.92f
                else -> 0.78f
            }

            pauseButton?.text = if (paused) "Tiếp tục" else "Tạm dừng"
        }
    }

    fun setPausedVisual(paused: Boolean) {
        updateModeVisuals(paused = paused, fullAutomation = isFullAutoVisual)
    }

    fun showLoading(message: String) {
        mainHandler.post {
            expandCard()
            loadingRow?.visibility = View.VISIBLE
            loadingLabel?.text = message
            answerTextView?.visibility = View.GONE
            fillStatusBanner?.visibility = View.GONE
            questionTypeBadge?.visibility = View.GONE
            pathBadgeText?.text = if (isFullAutoVisual) "Full Auto" else "Đang quét"
            pathBadgeText?.background = roundedDrawable(
                Color.parseColor(if (isFullAutoVisual) "#4338CA" else "#334155"),
                99f
            )
            modelMetaText?.text = ""
        }
    }

    fun showResult(
        path: ExecutionPath,
        answerText: String,
        modelLabel: String,
        ocrMs: Long,
        aiMs: Long,
        parsedAnswer: ParsedAnswer?,
        autoFillMode: AutoFillMode,
        fullAutomation: Boolean,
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

            if (parsedAnswer != null && parsedAnswer.questionType != QuestionType.UNKNOWN) {
                questionTypeBadge?.visibility = View.VISIBLE
                questionTypeBadge?.text = parsedAnswer.displayChipLabel
                val qColor = when (parsedAnswer.questionType) {
                    QuestionType.MULTIPLE_CHOICE -> Color.parseColor("#115E59")
                    QuestionType.TRUE_FALSE -> Color.parseColor("#3730A3")
                    QuestionType.SHORT_ANSWER -> Color.parseColor("#475569")
                    QuestionType.UNKNOWN -> Color.parseColor("#334155")
                }
                questionTypeBadge?.background = roundedDrawable(qColor, 99f)
            } else {
                questionTypeBadge?.visibility = View.GONE
            }

            val metaParts = buildList {
                add(modelLabel)
                if (ocrMs > 0) add("OCR ${ocrMs}ms")
                if (aiMs > 0) add("AI ${aiMs}ms")
                if (!note.isNullOrBlank()) add(note)
            }
            modelMetaText?.text = metaParts.joinToString(" · ")

            // Cập nhật nút Điền đáp án theo phạm vi hỗ trợ v1.1 (ABCD & Đúng/Sai)
            val fillBtn = fillButton
            if (fillBtn != null) {
                val showFill = autoFillMode != AutoFillMode.DISABLED || fullAutomation
                fillBtn.visibility = if (showFill) View.VISIBLE else View.GONE
                if (parsedAnswer?.isAutoFillSupportedV1 == true) {
                    fillBtn.isEnabled = true
                    fillBtn.text = "Điền ${parsedAnswer.choiceLetter ?: parsedAnswer.choiceContent}"
                    fillBtn.setTextColor(Color.parseColor("#ECFDF5"))
                    fillBtn.background = roundedDrawable(Color.parseColor("#0F766E"), 11f)
                } else {
                    fillBtn.isEnabled = true
                    fillBtn.text = "Tự luận (v1.2)"
                    fillBtn.setTextColor(Color.parseColor("#94A3B8"))
                    fillBtn.background = roundedDrawable(Color.parseColor("#1E293B"), 11f)
                }
            }
        }
    }

    fun showFillFeedback(message: String, isSuccess: Boolean, isWarning: Boolean = false) {
        mainHandler.post {
            fillStatusBanner?.visibility = View.VISIBLE
            fillStatusBanner?.text = message
            val (bg, fg) = when {
                isSuccess -> Color.parseColor("#134E4A") to Color.parseColor("#99F6E4")
                isWarning -> Color.parseColor("#451A03") to Color.parseColor("#FDE68A")
                else -> Color.parseColor("#4C0519") to Color.parseColor("#FECDD3")
            }
            fillStatusBanner?.background = roundedDrawable(bg, 10f)
            fillStatusBanner?.setTextColor(fg)
        }
    }

    fun clearFillFeedback() {
        mainHandler.post {
            fillStatusBanner?.visibility = View.GONE
        }
    }

    fun showError(message: String) {
        mainHandler.post {
            expandCard()
            loadingRow?.visibility = View.GONE
            fillStatusBanner?.visibility = View.GONE
            questionTypeBadge?.visibility = View.GONE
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
            bubbleView?.alpha = if (isFullAutoVisual && !isPausedVisual) 0.90f else 0.68f
        }
    }

    fun release() {
        val cleanup = {
            bubbleView?.let { runCatching { windowManager.removeView(it) } }
            cardView?.let { runCatching { windowManager.removeView(it) } }
            bubbleView = null
            bubbleCircle = null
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
        val sizePx = dp(56)
        val root = FrameLayout(context).apply {
            alpha = 0.78f
        }

        val circle = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0B1220"), Color.parseColor("#1E293B"))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#14B8A6"))
            }
            elevation = dp(10).toFloat()
        }
        bubbleCircle = circle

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
                strokeColor = Color.parseColor("#0B1220"),
                strokeWidthDp = 1.5f
            )
        }
        bubbleBadgeDot = dot

        root.addView(circle, FrameLayout.LayoutParams(sizePx, sizePx, Gravity.CENTER))
        root.addView(
            dot,
            FrameLayout.LayoutParams(dp(13), dp(13), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(2)
                marginEnd = dp(2)
            }
        )

        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels

        val params = WindowManager.LayoutParams(
            dp(60),
            dp(60),
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - dp(68)
            y = (screenHeight * 0.36f).toInt()
        }

        var initialX = 0
        var initialY = 0
        var downRawX = 0f
        var downRawY = 0f
        var downTime = 0L
        var moved = false

        root.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    root.alpha = 1f
                    initialX = params.x
                    initialY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downTime = System.currentTimeMillis()
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                    }
                    params.x = (initialX + dx).coerceIn(0, screenWidth - dp(60))
                    params.y = (initialY + dy).coerceIn(dp(24), screenHeight - dp(92))
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val elapsed = System.currentTimeMillis() - downTime
                    if (!moved) {
                        when {
                            elapsed >= 450L -> {
                                // Nhấn giữ: mở nhanh thẻ kết quả gần nhất
                                expandCard()
                            }
                            isFullAutoVisual && !isPausedVisual -> {
                                // Khi Full Automation đang chạy, chạm 1 lần để tạm dừng an toàn ngay lập tức
                                onTogglePauseRequested()
                                Toast.makeText(
                                    context,
                                    "Đã tạm dừng Full Automation",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            else -> onScanRequested()
                        }
                    } else {
                        val snapRight = params.x + dp(30) > screenWidth / 2
                        params.x = if (snapRight) screenWidth - dp(60) else 0
                        runCatching { windowManager.updateViewLayout(root, params) }
                        val restAlpha = if (isFullAutoVisual && !isPausedVisual) 0.90f else 0.68f
                        root.animate().alpha(restAlpha).setDuration(200).start()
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
        val cardWidth = (screenWidth - dp(24)).coerceAtMost(dp(356))

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(
                fillColor = Color.parseColor("#F20B1220"),
                cornerRadiusDp = 22f,
                strokeColor = Color.parseColor("#334155"),
                strokeWidthDp = 1f
            )
            elevation = dp(14).toFloat()
            setPadding(dp(14), dp(8), dp(14), dp(12))
            visibility = View.GONE
        }

        // ---------- Drag Handle Pill ----------
        val handleContainer = FrameLayout(context).apply {
            setPadding(0, 0, 0, dp(6))
        }
        val dragPill = View(context).apply {
            background = roundedDrawable(Color.parseColor("#475569"), 99f)
        }
        handleContainer.addView(dragPill, FrameLayout.LayoutParams(dp(36), dp(4), Gravity.CENTER))

        // ---------- Header (Draggable) ----------
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(handleContainer)
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(4))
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

        val qBadge = TextView(context).apply {
            text = ""
            setTextColor(Color.parseColor("#E0F2FE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(typeface, Typeface.BOLD)
            background = roundedDrawable(Color.parseColor("#115E59"), 99f)
            setPadding(dp(9), dp(3), dp(9), dp(3))
            visibility = View.GONE
        }
        questionTypeBadge = qBadge

        val spacer = View(context)

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            background = roundedDrawable(Color.parseColor("#1E293B"), 99f)
            setOnClickListener { onCloseServiceRequested() }
        }

        headerRow.addView(badge)
        headerRow.addView(
            qBadge,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        )
        headerRow.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        headerRow.addView(closeBtn, LinearLayout.LayoutParams(dp(26), dp(26)))

        val meta = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(2), 0, dp(2), dp(6))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        modelMetaText = meta

        header.addView(headerRow)
        header.addView(meta)

        // ---------- Answer Body Container ----------
        val loadingContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setLineSpacing(dp(2).toFloat(), 1.2f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = roundedDrawable(Color.parseColor("#162033"), 14f)
        }
        answerTextView = answerView

        val fillBanner = TextView(context).apply {
            setTextColor(Color.parseColor("#99F6E4"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = roundedDrawable(Color.parseColor("#134E4A"), 10f)
            visibility = View.GONE
        }
        fillStatusBanner = fillBanner

        val maxScrollHeightPx = dp(220)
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
                    addView(
                        answerView,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                    )
                    addView(
                        fillBanner,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(6) }
                    )
                }
            )
        }

        // ---------- Primary Actions Row (Điền đáp án / Sao chép / Thu gọn) ----------
        val primaryActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(6))
        }

        val fillBtn = actionChip("Điền đáp án", "#0F766E", "#ECFDF5", 12f) {
            onFillAnswerRequested()
        }
        fillButton = fillBtn

        val copyBtn = actionChip("Sao chép", "#1E293B", "#E2E8F0", 11.5f) {
            copyAnswerToClipboard()
        }

        val collapseBtn = actionChip("Thu gọn", "#1E293B", "#CBD5E1", 11.5f) {
            collapseToBubble()
        }

        primaryActions.addView(
            fillBtn,
            LinearLayout.LayoutParams(0, dp(36), 1.45f).apply { marginEnd = dp(6) }
        )
        primaryActions.addView(
            copyBtn,
            LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
        )
        primaryActions.addView(
            collapseBtn,
            LinearLayout.LayoutParams(0, dp(36), 0.9f)
        )

        // ---------- Secondary Actions Row (Gửi ảnh / Quét lại / Tạm dừng) ----------
        val secondaryActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val sendVisionBtn = actionChip("Gửi ảnh", "#312E81", "#C7D2FE", 11.5f) {
            onForceVisionRequested()
        }
        val rescanBtn = actionChip("Quét lại", "#1E293B", "#5EEAD4", 11.5f) {
            onScanRequested()
        }
        val pauseBtn = actionChip("Tạm dừng", "#1E293B", "#FDE68A", 11.5f) {
            onTogglePauseRequested()
        }
        pauseButton = pauseBtn

        fun secLp(hasEnd: Boolean) = LinearLayout.LayoutParams(0, dp(31), 1f).apply {
            if (hasEnd) marginEnd = dp(6)
        }
        secondaryActions.addView(sendVisionBtn, secLp(true))
        secondaryActions.addView(rescanBtn, secLp(true))
        secondaryActions.addView(pauseBtn, secLp(false))

        card.addView(header)
        card.addView(
            scrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        card.addView(primaryActions)
        card.addView(secondaryActions)

        val params = WindowManager.LayoutParams(
            cardWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = (screenHeight * 0.10f).toInt()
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
                        .coerceIn(dp(16), screenHeight - dp(180))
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
        textSizeSp: Float,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        setTextColor(Color.parseColor(textHex))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        background = roundedDrawable(Color.parseColor(bgHex), 11f)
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
