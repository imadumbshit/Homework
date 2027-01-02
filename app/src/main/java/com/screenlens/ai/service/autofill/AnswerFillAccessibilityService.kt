package com.screenlens.ai.service.autofill

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.screenlens.ai.domain.ai.AnswerParser
import com.screenlens.ai.domain.ai.ParsedAnswer
import com.screenlens.ai.service.ServiceStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * AccessibilityService gọn nhẹ phục vụ điền đáp án ABCD & Đúng/Sai:
 * - Tìm node đáp án khớp nhất trong cửa sổ ứng dụng đích (bỏ qua cửa sổ của chính ScreenLens AI)
 * - Gọi ACTION_CLICK trên node hoặc parent clickable gần nhất
 * - Fallback chạm tọa độ (dispatchGesture) từ OCR bounding box khi app/WebView không expose node
 * - Hỗ trợ tìm nút "Tiếp theo / Next" khi người dùng bật Full Automation + Tự chuyển câu
 */
class AnswerFillAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ServiceStateHolder.update { it.copy(isAccessibilityConnected = true) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Không xử lý event nền liên tục để giữ mức tiêu thụ pin bằng 0 khi không quét.
    }

    override fun onInterrupt() {
        // Không cần xử lý đặc biệt.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        ServiceStateHolder.update { it.copy(isAccessibilityConnected = false) }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        ServiceStateHolder.update { it.copy(isAccessibilityConnected = false) }
        super.onDestroy()
    }

    /**
     * Tìm lựa chọn khớp nhất trong cây Accessibility của ứng dụng đang hiển thị và bấm chọn.
     */
    suspend fun findAndClickChoice(
        parsed: ParsedAnswer,
        minScore: Float = 0.72f
    ): Boolean = withContext(Dispatchers.Main.immediate) {
        val roots = collectTargetRoots()
        if (roots.isEmpty()) return@withContext false

        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0f
        val bounds = Rect()

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_TREE_DEPTH) return
            if (!node.isVisibleToUser) return

            val label = buildNodeLabel(node)
            if (label.isNotEmpty()) {
                val baseScore = AnswerParser.matchChoiceScore(label, parsed)
                if (baseScore >= minScore) {
                    val clickableTarget = findClickableAncestor(node)
                    val interactiveBonus = when {
                        node.isCheckable || clickableTarget?.isCheckable == true -> 0.06f
                        clickableTarget != null -> 0.04f
                        else -> 0f
                    }
                    node.getBoundsInScreen(bounds)
                    val isValidBounds = bounds.width() > 8 && bounds.height() > 8
                    val finalScore = if (isValidBounds) baseScore + interactiveBonus else 0f
                    if (finalScore > bestScore) {
                        bestScore = finalScore
                        bestNode = clickableTarget ?: node
                    }
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                visit(node.getChild(i), depth + 1)
            }
        }

        for (root in roots) {
            visit(root, 0)
        }

        val target = bestNode ?: return@withContext false
        if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return@withContext true
        }

        // Nếu node không hỗ trợ ACTION_CLICK trực tiếp, fallback tap vào tâm bounds của node đó
        val targetRect = Rect()
        target.getBoundsInScreen(targetRect)
        if (targetRect.width() > 6 && targetRect.height() > 6) {
            return@withContext tapAt(targetRect.exactCenterX(), targetRect.exactCenterY())
        }
        false
    }

    /**
     * Tìm và bấm nút chuyển câu ("Tiếp theo", "Next", "Câu tiếp"...) khi Full Automation bật Auto-Next.
     */
    suspend fun clickNextNavigationButton(): Boolean = withContext(Dispatchers.Main.immediate) {
        val roots = collectTargetRoots()
        if (roots.isEmpty()) return@withContext false

        var candidateNode: AccessibilityNodeInfo? = null
        var bestBottomY = -1
        val rect = Rect()

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_TREE_DEPTH) return
            if (!node.isVisibleToUser || !node.isEnabled) return

            val label = buildNodeLabel(node)
            if (label.isNotEmpty() && AnswerParser.isNextNavigationLabel(label)) {
                val clickable = findClickableAncestor(node) ?: node
                clickable.getBoundsInScreen(rect)
                // Ưu tiên nút nằm phía dưới màn hình (thường là nút Next của quiz)
                if (rect.width() > 20 && rect.height() > 20 && rect.bottom >= bestBottomY) {
                    bestBottomY = rect.bottom
                    candidateNode = clickable
                }
            }

            for (i in 0 until node.childCount) {
                visit(node.getChild(i), depth + 1)
            }
        }

        for (root in roots) {
            visit(root, 0)
        }

        val target = candidateNode ?: return@withContext false
        if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return@withContext true
        }
        target.getBoundsInScreen(rect)
        if (rect.width() > 8 && rect.height() > 8) {
            return@withContext tapAt(rect.exactCenterX(), rect.exactCenterY())
        }
        false
    }

    /**
     * Thực hiện cử chỉ chạm chính xác vào tọa độ (x, y) trên màn hình (API 24+).
     */
    suspend fun tapAt(x: Float, y: Float): Boolean = withContext(Dispatchers.Main.immediate) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return@withContext false
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)

        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION_MS)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        withTimeoutOrNull(1_500L) {
            suspendCancellableCoroutine { cont ->
                val dispatched = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
                if (!dispatched && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false
    }

    private fun collectTargetRoots(): List<AccessibilityNodeInfo> {
        val myPkg = packageName
        val result = mutableListOf<AccessibilityNodeInfo>()

        // Ưu tiên danh sách cửa sổ ứng dụng (bỏ qua overlay của ScreenLens AI và SystemUI)
        runCatching {
            windows?.forEach { window ->
                val root = window.root ?: return@forEach
                val pkg = root.packageName?.toString().orEmpty()
                if (pkg.isNotEmpty() && pkg != myPkg && pkg != "com.android.systemui") {
                    result.add(root)
                }
            }
        }

        if (result.isEmpty()) {
            rootInActiveWindow?.let { active ->
                val pkg = active.packageName?.toString().orEmpty()
                if (pkg != myPkg) {
                    result.add(active)
                }
            }
        }
        return result
    }

    private fun buildNodeLabel(node: AccessibilityNodeInfo): String {
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        return when {
            text.isNotEmpty() && desc.isNotEmpty() && !text.equals(desc, ignoreCase = true) ->
                "$text $desc"
            text.isNotEmpty() -> text
            else -> desc
        }
    }

    private fun findClickableAncestor(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = start
        var hops = 0
        while (current != null && hops <= 4) {
            if (current.isClickable || current.isCheckable) {
                return current
            }
            current = current.parent
            hops++
        }
        return null
    }

    companion object {
        private const val MAX_TREE_DEPTH = 28
        private const val TAP_DURATION_MS = 45L

        @Volatile
        var instance: AnswerFillAccessibilityService? = null
            private set

        /**
         * Kiểm tra xem người dùng đã bật dịch vụ trợ năng trong Cài đặt hệ thống hay chưa.
         */
        fun isEnabledInSettings(context: Context): Boolean {
            if (instance != null) return true
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val expected = ComponentName(context, AnswerFillAccessibilityService::class.java)
            val expectedFlat = expected.flattenToString()
            val expectedShort = expected.flattenToShortString()
            return enabledServices.split(':').any { entry ->
                entry.equals(expectedFlat, ignoreCase = true) ||
                    entry.equals(expectedShort, ignoreCase = true)
            }
        }
    }
}
