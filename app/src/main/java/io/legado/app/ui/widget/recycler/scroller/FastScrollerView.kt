package io.legado.app.ui.widget.recycler.scroller

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.theme.accentColor
import io.legado.app.lib.theme.backgroundColor
import io.legado.app.lib.theme.primaryTextColor
import io.legado.app.ui.theme.AppDimens
import io.legado.app.utils.ColorUtils
import io.legado.app.utils.navigationBarHeight
import io.legado.app.utils.setOnApplyWindowInsetsListenerCompat
import kotlin.math.max

/**
 * View 版列表用的竖向滚动条（离线缓存页使用）。
 *
 * 外观与显隐还原书架 Compose 版 VerticalScrollbar：
 * - 只有一块带上下箭头的圆角浮动胶囊，无常驻轨道；
 * - 颜色跟随当前主题（底色/描边/箭头取主题色与背景色推导，深浅色与墨水屏各自适配）；
 * - 内容不可滚动时完全不显示；滚动或拖拽中显示，停止 1 秒后淡出，淡出后不拦截触摸。
 *
 * 交互：
 * - 整条胶囊所在区域都能按下：按下去立即跳到手指所在位置，拖动时跟手连续滚动；
 * - 触摸区为右侧 28dp，整体离屏幕右缘留 4dp 避开系统侧边返回手势；
 * - 轨道底部不低于控件内容区底部（默认再避让 52dp，盖住系统导航条及手势区，
 *   即蓝线以下不绘制也不响应拖动）。高度不足以放下胶囊时不显示。
 */
class FastScrollerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val railWidth = AppDimens.scrollbarRailWidth.value * density
    private val handleWidth = AppDimens.scrollbarHandleWidth.value * density
    private val handleHeight = AppDimens.scrollbarHandleHeight.value * density
    private val handleRadius = AppDimens.scrollbarHandleCornerRadius.value * density
    private val borderWidth = AppDimens.scrollbarHandleBorderWidth.value * density
    private val chevronSize = AppDimens.scrollbarChevronSize.value * density
    private val chevronSpacing = AppDimens.scrollbarChevronSpacing.value * density
    private val verticalPadding = AppDimens.scrollbarVerticalPadding.value * density
    private val rightGap = RIGHT_GAP_DP * density
    private val minBottomInset = MIN_BOTTOM_INSET_DP * density

    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = chevronSize * 0.08f
    }
    private val handleRect = RectF()
    private val shadowRect = RectF()
    private val chevronPath = Path()

    private var handleTop = 0f

    private var recyclerView: RecyclerView? = null
    private var observedAdapter: RecyclerView.Adapter<*>? = null

    /** 是否处于“显示”状态（滚动/拖拽中为 true，淡出完成后为 false） */
    private var shown = false
    private var dragging = false
    private var draggingFraction = 0f

    private val hideRunnable = Runnable { hideScrollbar() }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            syncAdapterObserver()
            updateThumb()
        }

        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (dragging) return
            when (newState) {
                RecyclerView.SCROLL_STATE_DRAGGING,
                RecyclerView.SCROLL_STATE_SETTLING -> showScrollbar()
                RecyclerView.SCROLL_STATE_IDLE -> if (shown) scheduleHide()
            }
        }
    }

    private val layoutChangeListener =
        View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncAdapterObserver()
            updateThumb()
        }

    private val adapterDataObserver = object : RecyclerView.AdapterDataObserver() {
        override fun onChanged() = updateThumb()
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = updateThumb()
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) = updateThumb()
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = updateThumb()
        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = updateThumb()
        override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) = updateThumb()
    }

    init {
        visibility = INVISIBLE
        alpha = 0f
        setPadding(paddingLeft, paddingTop, paddingRight, minBottomInset.toInt())
        // 底部避让：系统导航条与蓝线位置（约 52dp）取较大者，
        // 蓝线以下不绘制轨道、也不响应拖动。
        setOnApplyWindowInsetsListenerCompat { _, windowInsets ->
            val bottom = max(windowInsets.navigationBarHeight, minBottomInset.toInt())
            if (paddingBottom != bottom) {
                setPadding(paddingLeft, paddingTop, paddingRight, bottom)
                updateThumb()
            }
            windowInsets
        }
    }

    fun attachToRecyclerView(recyclerView: RecyclerView) {
        detachFromRecyclerView()
        this.recyclerView = recyclerView
        recyclerView.addOnScrollListener(scrollListener)
        recyclerView.addOnLayoutChangeListener(layoutChangeListener)
        syncAdapterObserver()
        updateThumb()
    }

    /**
     * 让数据观察者始终跟着 RecyclerView 当前的 adapter：
     * adapter 被替换（setAdapter / 换数据源）时先注销旧 adapter 的观察者、再注册新的，
     * 避免滚动条继续挂在已被换掉的旧 adapter 上（新列表增减数据时不再刷新）。
     */
    private fun syncAdapterObserver() {
        val rv = recyclerView ?: return
        val current = rv.adapter
        if (current === observedAdapter) return
        observedAdapter?.unregisterAdapterDataObserver(adapterDataObserver)
        observedAdapter = null
        if (current != null) {
            current.registerAdapterDataObserver(adapterDataObserver)
            observedAdapter = current
        }
    }

    fun detachFromRecyclerView() {
        removeCallbacks(hideRunnable)
        dragging = false
        observedAdapter?.let {
            it.unregisterAdapterDataObserver(adapterDataObserver)
        }
        observedAdapter = null
        recyclerView?.let {
            it.removeOnScrollListener(scrollListener)
            it.removeOnLayoutChangeListener(layoutChangeListener)
        }
        recyclerView = null
        hideImmediately()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncAdapterObserver()
        applyThemeColors()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideRunnable)
        animate().cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 首次布局时 RecyclerView 的布局回调早于本控件拿到高度，这里补一次计算，
        // 保证进入页面、列表数据到齐后滚动条位置正确（不用先滑一下才出现）
        updateThumb()
    }

    /** 颜色口径对齐 Compose 版 VerticalScrollbar（跟随当前主题，不写死颜色） */
    private fun applyThemeColors() {
        val accent = context.accentColor
        val isDark = AppConfig.isNightTheme
        val isEInk = AppConfig.isEInkMode
        val bg = context.backgroundColor
        val textPrimary = context.primaryTextColor
        // 深色主题：surfaceVariant = lerp(background, onBackground, 0.14)；浅色主题：白色
        val surfaceVariant = ColorUtils.blendColors(bg, textPrimary, 0.14f)
        val base = if (isDark) surfaceVariant else Color.WHITE
        val blend = if (isDark) {
            AppDimens.SCROLLBAR_HANDLE_BLEND_DARK
        } else {
            AppDimens.SCROLLBAR_HANDLE_BLEND_LIGHT
        }
        val container = ColorUtils.blendColors(base, accent, blend)
        val containerAlpha = when {
            isEInk -> 1f
            isDark -> AppDimens.SCROLLBAR_HANDLE_ALPHA_DARK
            else -> AppDimens.SCROLLBAR_HANDLE_ALPHA_LIGHT
        }
        handlePaint.color = ColorUtils.withAlpha(container, containerAlpha)
        val borderAlpha = if (isEInk) {
            AppDimens.SCROLLBAR_HANDLE_BORDER_ALPHA_EINK
        } else {
            AppDimens.SCROLLBAR_HANDLE_BORDER_ALPHA
        }
        borderPaint.color = ColorUtils.withAlpha(accent, borderAlpha)
        chevronPaint.color = ColorUtils.withAlpha(accent, AppDimens.SCROLLBAR_HANDLE_ICON_ALPHA)
        val shadowAlpha = if (isDark) {
            AppDimens.SCROLLBAR_HANDLE_SHADOW_ALPHA_DARK
        } else {
            AppDimens.SCROLLBAR_HANDLE_SHADOW_ALPHA_LIGHT
        }
        shadowPaint.color = ColorUtils.withAlpha(Color.BLACK, if (isEInk) 0f else shadowAlpha * 0.6f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE) return
        val railTop = paddingTop.toFloat()
        val railBottom = (height - paddingBottom).toFloat()
        val travel = railBottom - railTop - verticalPadding * 2 - handleHeight
        if (travel <= 0f) return

        val left = width - rightGap - handleWidth
        val right = width - rightGap
        val top = handleTop
        val bottom = top + handleHeight

        // 轻微投影（与 Compose 版 shadow(elevation = 2dp) 对应；墨水屏不画）
        if (!AppConfig.isEInkMode) {
            val spread = 1.5f * density
            shadowRect.set(left - spread, top - spread * 0.5f, right + spread, bottom + spread)
            canvas.drawRoundRect(shadowRect, handleRadius + spread, handleRadius + spread, shadowPaint)
        }

        handleRect.set(left, top, right, bottom)
        canvas.drawRoundRect(handleRect, handleRadius, handleRadius, handlePaint)
        canvas.drawRoundRect(handleRect, handleRadius, handleRadius, borderPaint)

        // 上下两个箭头
        val cx = (left + right) / 2f
        val blockHeight = chevronSize * 2 + chevronSpacing
        val blockTop = top + (handleHeight - blockHeight) / 2f
        drawChevron(canvas, cx, blockTop + chevronSize / 2f, up = true)
        drawChevron(canvas, cx, blockTop + chevronSize + chevronSpacing + chevronSize / 2f, up = false)
    }

    private fun drawChevron(canvas: Canvas, cx: Float, cy: Float, up: Boolean) {
        // 与 Material Icons KeyboardArrowUp/Down 在 16dp 图标里的折线比例一致
        val halfW = chevronSize * 0.25f
        val halfH = chevronSize * 0.133f
        val dy = if (up) halfH else -halfH
        chevronPath.reset()
        chevronPath.moveTo(cx - halfW, cy + dy)
        chevronPath.lineTo(cx, cy - dy)
        chevronPath.lineTo(cx + halfW, cy + dy)
        canvas.drawPath(chevronPath, chevronPaint)
    }

    private fun canScroll(rv: RecyclerView): Boolean {
        val range = rv.computeVerticalScrollRange()
        val extent = rv.computeVerticalScrollExtent()
        return extent > 0 && range > extent
    }

    private fun currentFraction(rv: RecyclerView): Float {
        val range = rv.computeVerticalScrollRange()
        val extent = rv.computeVerticalScrollExtent()
        val scrollRange = range - extent
        if (extent <= 0 || scrollRange <= 0) return 0f
        return (rv.computeVerticalScrollOffset().toFloat() / scrollRange).coerceIn(0f, 1f)
    }

    private fun travel(): Float {
        val railTop = paddingTop.toFloat()
        val railBottom = (height - paddingBottom).toFloat()
        return railBottom - railTop - verticalPadding * 2 - handleHeight
    }

    /** 手指的绝对纵坐标 → 滚动比例（胶囊中心对准手指） */
    private fun fractionForY(y: Float): Float {
        val travel = travel()
        if (travel <= 0f) return 0f
        return ((y - paddingTop - verticalPadding - handleHeight / 2f) / travel).coerceIn(0f, 1f)
    }

    /** 比例 → RecyclerView 位置：按像素增量滚，手指移动时位置连续跟随 */
    private fun scrollToFraction(fraction: Float) {
        val rv = recyclerView ?: return
        val range = rv.computeVerticalScrollRange()
        val extent = rv.computeVerticalScrollExtent()
        val scrollRange = range - extent
        if (extent <= 0 || scrollRange <= 0) return
        val target = (fraction * scrollRange).toInt().coerceIn(0, scrollRange)
        val current = rv.computeVerticalScrollOffset()
        val dy = target - current
        if (dy != 0) rv.scrollBy(0, dy)
    }

    private fun showScrollbar() {
        val rv = recyclerView ?: return
        if (!canScroll(rv) || travel() <= 0f) {
            hideImmediately()
            return
        }
        removeCallbacks(hideRunnable)
        if (!shown) applyThemeColors()
        shown = true
        animate().cancel()
        if (visibility != VISIBLE) {
            visibility = VISIBLE
            alpha = 0f
        }
        if (alpha < 1f) {
            animate().alpha(1f).setDuration(FADE_IN_MS).start()
        }
    }

    private fun scheduleHide() {
        removeCallbacks(hideRunnable)
        postDelayed(hideRunnable, HIDE_DELAY_MS)
    }

    private fun hideScrollbar() {
        shown = false
        animate().cancel()
        if (visibility != VISIBLE) return
        animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction {
            if (!shown) visibility = INVISIBLE
        }.start()
    }

    private fun hideImmediately() {
        shown = false
        removeCallbacks(hideRunnable)
        animate().cancel()
        alpha = 0f
        visibility = INVISIBLE
    }

    private fun updateThumb() {
        val rv = recyclerView ?: return
        syncAdapterObserver()
        val travel = travel()
        if (travel <= 0f) {
            hideImmediately()
            return
        }
        if (!canScroll(rv)) {
            hideImmediately()
            handleTop = paddingTop + verticalPadding
            invalidate()
            return
        }
        val fraction = if (dragging) draggingFraction else currentFraction(rv)
        handleTop = paddingTop + verticalPadding + travel * fraction
        invalidate()
    }

    private fun isInTouchZone(x: Float, y: Float): Boolean {
        // 触摸区宽 28dp，离右缘 4dp（避开系统侧边手势）
        val left = width - rightGap - railWidth
        val railBottom = height - paddingBottom
        return x >= left && y >= paddingTop && y <= railBottom
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val rv = recyclerView
                if (!shown || rv == null || !canScroll(rv)) return false
                if (!isInTouchZone(event.x, event.y)) return false
                dragging = true
                removeCallbacks(hideRunnable)
                parent?.requestDisallowInterceptTouchEvent(true)
                draggingFraction = fractionForY(event.y)
                scrollToFraction(draggingFraction)
                updateThumb()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    draggingFraction = fractionForY(event.y)
                    scrollToFraction(draggingFraction)
                    updateThumb()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    updateThumb()
                    scheduleHide()
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    companion object {
        private const val HIDE_DELAY_MS = 1_000L
        private const val FADE_IN_MS = 150L
        private const val FADE_OUT_MS = 220L

        /** 胶囊离屏幕右缘的距离，避开系统侧边返回手势 */
        private const val RIGHT_GAP_DP = 4f

        /** 底部最小避让距离（约蓝线位置；系统导航条更高时取导航条高度） */
        private const val MIN_BOTTOM_INSET_DP = 52f
    }
}
