package io.legado.app.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.R as AppCompatR
import androidx.core.graphics.ColorUtils
import io.legado.app.lib.theme.ThemeStore

/**
 * 滑块确认控件（类似阅读pp）：必须拖动滑块到最右端才会触发确认，
 * 避免清理缓存等不可撤销操作被误触。
 * 样式：全宽圆角胶囊滑轨 + 圆形滑块（带“>”箭头）+ 居中白色提示文字。
 */
class SlideConfirmView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var hintText: String = "滑动确认"
        set(value) {
            field = value
            invalidate()
        }

    var confirmedText: String = "已确认"
        set(value) {
            field = value
            invalidate()
        }

    /** 滑动到最右端触发确认 */
    var onConfirmed: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val accent = accentColor()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.blendARGB(backgroundColor(), accent, 0.16f)
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(accent, 0x55)
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
    }
    private val thumbShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33000000
    }
    private val thumbIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 19 * density
        isFakeBoldText = true
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 16 * density
        isFakeBoldText = true
        setShadowLayer(2 * density, 0f, 1 * density, 0x33000000)
    }

    private val trackRect = RectF()
    private val progressRect = RectF()

    private var thumbSize = 0f
    private var trackHeight = 0f
    private var offsetX = 0f
    private var dragging = false
    private var triggered = false
    private var downX = 0f

    private fun accentColor(): Int =
        resolveAttrColor(AppCompatR.attr.colorAccent, 0xFF3F51B5.toInt())

    private fun backgroundColor(): Int = runCatching {
        ThemeStore.backgroundColor(context)
    }.getOrDefault(resolveAttrColor(android.R.attr.colorBackground, 0xFFFFFFFF.toInt()))

    private fun resolveAttrColor(attr: Int, default: Int): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(attr, tv, true)) {
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                tv.data
            } else default
        } else default
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (52 * density).toInt()
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        trackHeight = h.toFloat()
        thumbSize = trackHeight
        offsetX = 0f
        triggered = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = trackHeight / 2
        val w = width.toFloat()
        val maxOffset = (w - thumbSize).coerceAtLeast(0f)
        trackRect.set(0f, 0f, w, trackHeight)
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint)
        if (offsetX > 0f) {
            progressRect.set(0f, 0f, offsetX + thumbSize, trackHeight)
            canvas.drawRoundRect(progressRect, radius, radius, progressPaint)
        }
        // 提示文字（整条滑轨居中）
        val text = if (triggered) confirmedText else hintText
        val fadeStart = maxOffset * 0.45f
        val textAlpha = when {
            triggered -> 255
            maxOffset <= 0f || offsetX <= fadeStart -> 255
            else -> (255 * (1f - (offsetX - fadeStart) / (maxOffset - fadeStart)).coerceIn(0f, 1f)).toInt()
        }
        if (textAlpha > 0) {
            hintPaint.alpha = if (dragging) (textAlpha * 0.85f).toInt() else textAlpha
            val textBaseY = trackHeight / 2 - (hintPaint.descent() + hintPaint.ascent()) / 2
            canvas.drawText(text, w / 2, textBaseY, hintPaint)
            hintPaint.alpha = 255
        }
        // 滑块（圆形，外圈留出滑轨色环 + 轻微阴影）
        val cx = offsetX + thumbSize / 2
        val cy = trackHeight / 2
        val outerR = thumbSize / 2
        canvas.drawCircle(cx, cy + 1.5f * density, outerR - 1f * density, thumbShadowPaint)
        canvas.drawCircle(cx, cy, outerR - 2 * density, thumbPaint)
        val icon = if (triggered) "✓" else ">"
        val iconBaseY = cy - (thumbIconPaint.descent() + thumbIconPaint.ascent()) / 2
        canvas.drawText(icon, cx, iconBaseY, thumbIconPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || triggered) return super.onTouchEvent(event)
        val maxOffset = (width - thumbSize).coerceAtLeast(0f)
        val thumbLeft = offsetX
        val thumbRight = offsetX + thumbSize
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.x >= thumbLeft - 8 * density && event.x <= thumbRight + 8 * density) {
                    dragging = true
                    downX = event.x - offsetX
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    offsetX = (event.x - downX).coerceIn(0f, maxOffset)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (offsetX >= maxOffset * 0.92f) {
                        offsetX = maxOffset
                        triggered = true
                        isEnabled = false
                        invalidate()
                        performClick()
                        onConfirmed?.invoke()
                    } else {
                        offsetX = 0f
                        invalidate()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    /** 重置为初始未确认状态 */
    fun reset() {
        offsetX = 0f
        triggered = false
        dragging = false
        isEnabled = true
        invalidate()
    }
}
